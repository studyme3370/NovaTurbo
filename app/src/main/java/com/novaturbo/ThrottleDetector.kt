package com.novaturbo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class ThrottleDetector {
    enum class ThrottleType { PER_CONNECTION, PER_DEVICE, PARTIAL, UNKNOWN }
    data class Profile(
        val singleMbps: Double,
        val parallel4Mbps: Double,
        val parallel8Mbps: Double,
        val type: ThrottleType,
        val recommendedThreads: Int
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun detect(onLog: (String) -> Unit): Profile = withContext(Dispatchers.IO) {
        onLog("🔍 قياس اتصال واحد...")
        val single = measureSpeed(1)
        onLog("⚡ واحد: ${"%.2f".format(single)} Mbps")

        onLog("🔍 قياس 4 اتصالات...")
        val parallel4 = measureSpeed(4)
        onLog("⚡ 4: ${"%.2f".format(parallel4)} Mbps")

        onLog("🔍 قياس 8 اتصالات...")
        val parallel8 = measureSpeed(8)
        onLog("⚡ 8: ${"%.2f".format(parallel8)} Mbps")

        val ratio8 = if (single > 0) parallel8 / single else 0.0
        val type = when {
            ratio8 >= 3.0 -> ThrottleType.PER_CONNECTION
            ratio8 <= 1.3 -> ThrottleType.PER_DEVICE
            ratio8 > 1.3 -> ThrottleType.PARTIAL
            else -> ThrottleType.UNKNOWN
        }
        val recommended = when (type) {
            ThrottleType.PER_CONNECTION -> 32
            ThrottleType.PARTIAL -> 16
            ThrottleType.PER_DEVICE -> 1
            ThrottleType.UNKNOWN -> 8
        }
        onLog("📊 النتيجة: ${type.name} → $recommended اتصال")
        Profile(single, parallel4, parallel8, type, recommended)
    }

    private suspend fun measureSpeed(n: Int): Double = coroutineScope {
        val start = System.currentTimeMillis()
        val tasks = (1..n).map {
            async(Dispatchers.IO) {
                try {
                    val req = Request.Builder()
                        .url("https://speed.cloudflare.com/__down?bytes=204800")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        resp.body?.bytes()?.size ?: 0
                    }
                } catch (_: Exception) { 0 }
            }
        }
        val total = tasks.awaitAll().sum()
        val elapsed = (System.currentTimeMillis() - start) / 1000.0
        if (elapsed <= 0) 0.0 else (total * 8.0) / (elapsed * 1_000_000.0)
    }
}
