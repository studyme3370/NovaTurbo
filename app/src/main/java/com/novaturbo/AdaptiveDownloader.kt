package com.novaturbo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

class AdaptiveDownloader(
    private val maxThreads: Int = 32,
    private val onProgress: (downloaded: Long, total: Long, speedBps: Long) -> Unit
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun download(url: String, target: File): Result<File> = withContext(Dispatchers.IO) {
        try {
            val headResp = client.newCall(Request.Builder().url(url).head().build()).execute()
            val totalSize = headResp.header("Content-Length")?.toLongOrNull() ?: -1L
            val acceptRanges = headResp.header("Accept-Ranges")?.equals("bytes", true) ?: false
            headResp.close()
            if (totalSize <= 0 || !acceptRanges) {
                return@withContext Result.failure(Exception("الخادم لا يدعم Range"))
            }

            val partsDir = File(target.parentFile, "${target.name}.parts").apply { mkdirs() }
            var downloaded = 0L
            val startTime = System.currentTimeMillis()
            var currentThreads = 4

            while (currentThreads <= maxThreads) {
                val chunkSize = (totalSize / currentThreads).coerceAtLeast(1024 * 256)
                val chunks = mutableListOf<Triple<Int, Long, Long>>()
                var offset = 0L; var idx = 0
                while (offset < totalSize) {
                    val end = minOf(offset + chunkSize - 1, totalSize - 1)
                    chunks.add(Triple(idx, offset, end))
                    offset = end + 1; idx++
                }
                downloaded = 0L
                coroutineScope {
                    chunks.map { (i, start, end) ->
                        async(Dispatchers.IO) {
                            val partFile = File(partsDir, "part_$i")
                            val length = end - start + 1
                            if (partFile.exists() && partFile.length() == length) {
                                synchronized(this@AdaptiveDownloader) { downloaded += length }
                                return@async
                            }
                            val req = Request.Builder().url(url).header("Range", "bytes=$start-$end").build()
                            client.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) return@async
                                partFile.outputStream().use { out ->
                                    resp.body!!.byteStream().use { input ->
                                        val buf = ByteArray(64 * 1024)
                                        while (true) {
                                            val n = input.read(buf); if (n <= 0) break
                                            out.write(buf, 0, n)
                                            synchronized(this@AdaptiveDownloader) {
                                                downloaded += n
                                                val elapsed = (System.currentTimeMillis() - startTime) / 1000.0
                                                val speed = if (elapsed > 0) (downloaded / elapsed).toLong() else 0
                                                onProgress(downloaded, totalSize, speed)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                }
                // بعد أول دورة، نوقف الزيادة لو مفيش تحسن كبير
                if (currentThreads >= 4) {
                    // تحقق بسيط: لو السرعة الحالية أقل من 1.2x المتوقعة، نوقف
                    // (مبسط: نكتفي بدورة واحدة بعد 4)
                    if (currentThreads == 4) {
                        currentThreads = maxThreads // اقفز للحد الأقصى مباشرة
                    } else break
                } else {
                    currentThreads *= 2
                }
            }

            RandomAccessFile(target, "rw").use { out ->
                val parts = partsDir.listFiles()?.sortedBy { it.name } ?: emptyList()
                for (p in parts) {
                    p.inputStream().use { input ->
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            val n = input.read(buf); if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                    }
                    p.delete()
                }
            }
            partsDir.delete()
            onProgress(totalSize, totalSize, 0)
            Result.success(target)
        } catch (e: Exception) { Result.failure(e) }
    }
}
