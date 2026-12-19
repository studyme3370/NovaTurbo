package com.novaturbo

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : AppCompatActivity() {
    private lateinit var profileText: TextView
    private lateinit var logText: TextView
    private val uiScope = CoroutineScope(Dispatchers.Main + Job())
    private var threads = 16

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        profileText = findViewById(R.id.profileText)
        logText = findViewById(R.id.logText)
        val urlInput = findViewById<EditText>(R.id.urlInput)
        val analyzeBtn = findViewById<Button>(R.id.analyzeButton)
        val turboBtn = findViewById<Button>(R.id.turboButton)
        val downloadBtn = findViewById<Button>(R.id.downloadButton)

        analyzeBtn.setOnClickListener {
            if (!isWifi()) {
                log("❌ Wi-Fi غير متصل")
                return@setOnClickListener
            }
            profileText.text = "🔍 جارٍ التحليل..."
            uiScope.launch(Dispatchers.IO) {
                val profile = ThrottleDetector().detect { msg ->
                    log(msg)
                }
                threads = profile.recommendedThreads
                runOnUiThread {
                    profileText.text = "نوع القيد: ${profile.type}\nعدد الاتصالات: ${profile.recommendedThreads}"
                }
            }
        }

        turboBtn.setOnClickListener {
            val mac = SessionReset.refresh(this)
            log("🔄 MAC جديد: $mac")
        }

        downloadBtn.setOnClickListener {
            val url = urlInput.text.toString().trim()
            if (url.isEmpty()) {
                log("⚠ الصق رابط أولاً")
                return@setOnClickListener
            }
            if (!isWifi()) {
                log("❌ Wi-Fi غير متصل")
                return@setOnClickListener
            }
            val outFile = File(getExternalFilesDir(null), "download_${System.currentTimeMillis()}.bin")
            log("🚀 بدء التحميل بـ $threads اتصال...")
            uiScope.launch(Dispatchers.IO) {
                val result = AdaptiveDownloader(threads) { dl, total, sp ->
                    val pct = if (total > 0) (dl * 100 / total).toInt() else 0
                    val mbps = sp / 1024.0 / 1024.0
                    log("⚡ ${"%.2f".format(mbps)} Mbps | $pct%")
                }.download(url, outFile)
                result.onSuccess { log("✅ اكتمل: ${it.name}") }
                    .onFailure { log("❌ فشل: ${it.message}") }
            }
        }
    }

    private fun isWifi(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun log(msg: String) {
        runOnUiThread { logText.append("$msg\n") }
    }

    override fun onDestroy() {
        uiScope.cancel()
        super.onDestroy()
    }
}
