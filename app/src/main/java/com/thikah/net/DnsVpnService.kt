package com.thikah.net

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor

class DnsVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null

    companion object {
        const val ACTION_CONNECT = "com.thikah.net.START"
        const val ACTION_DISCONNECT = "com.thikah.net.STOP"
        var isRunning = false
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) {
            stopVpn()
            return START_NOT_STICKY
        }

        startVpn()
        return START_STICKY
    }

    private fun startVpn() {
        if (vpnInterface != null) return

        val builder = Builder()
        builder.setSession("Thikah Net Turbo")
        builder.addAddress("10.0.0.2", 32)
        // خوادم DNS فائقة السرعة لتقليل البينغ واستقرار الاتصال
        builder.addDnsServer("1.1.1.1")
        builder.addDnsServer("1.0.0.1")
        builder.addDnsServer("8.8.8.8")
        // توجيه استعلامات DNS فقط للحفاظ على السرعة القصوى للبيانات
        builder.addRoute("1.1.1.1", 32)
        builder.addRoute("1.0.0.1", 32)
        builder.addRoute("8.8.8.8", 32)

        vpnInterface = builder.establish()
        isRunning = vpnInterface != null
    }

    private fun stopVpn() {
        try {
            vpnInterface?.close()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        vpnInterface = null
        isRunning = false
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }
}
