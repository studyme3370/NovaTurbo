package com.novaturbo

import android.content.Context
import android.net.wifi.WifiManager
import java.security.SecureRandom

object SessionReset {
    fun randomMac(): String {
        val r = SecureRandom(); val b = ByteArray(6); r.nextBytes(b)
        b[0] = ((b[0].toInt() and 0xFE) or 0x02).toByte()
        return b.joinToString(":") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    fun refresh(context: Context): String {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val mac = randomMac()
        try {
            wm.isWifiEnabled = false
            Thread.sleep(1500)
            wm.isWifiEnabled = true
        } catch (_: Exception) { }
        return mac
    }
}
