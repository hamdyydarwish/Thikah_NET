package com.thikah.net

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.Executors

class DnsVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var wakeLock: PowerManager.WakeLock? = null
    // استخدام مجمع خيوط ثابت وسريع لمنع اختناق المعالج وتذبذب البينج
    private val executor = Executors.newFixedThreadPool(8)

    companion object {
        const val ACTION_CONNECT = "com.thikah.net.START"
        const val ACTION_DISCONNECT = "com.thikah.net.STOP"
        private const val CHANNEL_ID = "ThikahNetVpnChannel"
        private const val NOTIFICATION_ID = 101
        var isRunning = false
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) {
            stopVpn()
            return START_NOT_STICKY
        }

        startForegroundServiceNotification()
        acquireWakeLock()
        startVpn()
        return START_STICKY
    }

    private fun startForegroundServiceNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Thikah Net Turbo Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val notification = builder
            .setContentTitle("Thikah Net Turbo")
            .setContentText("تثبيت الاتصال وتسريع استجابة الألعاب نشط")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()

        startForeground(NOTIFICATION_ID, notification)
    }

    private fun acquireWakeLock() {
        if (wakeLock == null) {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "ThikahNET::TurboWakeLock"
            )
            wakeLock?.acquire(10 * 60 * 60 * 1000L) // 10 ساعات كحد أقصى
        }
    }

    private fun startVpn() {
        if (vpnInterface != null) return

        val builder = Builder()
        builder.setSession("Thikah Net Turbo")
        builder.addAddress("10.0.0.2", 32)
        
        // إضافة DNS أساسي واحتياطي لضمان عدم انقطاع الاستجابة
        builder.addDnsServer("1.1.1.1")
        builder.addDnsServer("8.8.8.8")
        builder.addRoute("1.1.1.1", 32)
        builder.addRoute("8.8.8.8", 32)
        
        // ضبط MTU مناسب لشبكات LTE لمنع تقطيع الحزم
        builder.setMtu(1280)

        vpnInterface = builder.establish()
        if (vpnInterface != null) {
            isRunning = true
            startDnsForwarder()
        }
    }

    private fun startDnsForwarder() {
        val fd = vpnInterface?.fileDescriptor ?: return
        executor.execute {
            val inputStream = FileInputStream(fd)
            val outputStream = FileOutputStream(fd)
            val packet = ByteBuffer.allocate(32767)

            while (isRunning && vpnInterface != null) {
                try {
                    val length = inputStream.read(packet.array())
                    if (length > 0) {
                        // نسخ الحزمة فوراً لمنع تلف البيانات عند قراءة الحزمة التالية
                        val packetCopy = ByteArray(length)
                        System.arraycopy(packet.array(), 0, packetCopy, 0, length)
                        packet.clear()

                        executor.execute {
                            forwardDnsPacket(packetCopy, length, outputStream)
                        }
                    }
                } catch (e: Exception) {
                    if (isRunning) e.printStackTrace()
                    break
                }
            }
        }
    }

    private fun forwardDnsPacket(rawPacket: ByteArray, length: Int, outputStream: FileOutputStream) {
        if (length < 28) return
        val ipHeaderLen = (rawPacket[0].toInt() and 0x0F) * 4
        val protocol = rawPacket[9].toInt() and 0xFF
        if (protocol != 17 || length < ipHeaderLen + 8) return

        val dnsPayloadOffset = ipHeaderLen + 8
        val dnsPayloadLength = length - dnsPayloadOffset
        if (dnsPayloadLength <= 0) return

        val dnsQuery = ByteArray(dnsPayloadLength)
        System.arraycopy(rawPacket, dnsPayloadOffset, dnsQuery, 0, dnsPayloadLength)

        // استخراج عنوان خادم DNS الوجهة من الحزمة (1.1.1.1 أو 8.8.8.8)
        val destIpBytes = ByteArray(4)
        System.arraycopy(rawPacket, 16, destIpBytes, 0, 4)

        try {
            DatagramSocket().use { socket ->
                protect(socket)
                
socket.soTimeout = 800
val servers = listOf(InetAddress.getByAddress(destIpBytes), InetAddress.getByName("8.8.8.8"))
val responseBuffer = ByteArray(1024)
val inPacket = DatagramPacket(responseBuffer, responseBuffer.size)
for (server in servers) {
    try { socket.send(DatagramPacket(dnsQuery, dnsQuery.size, server, 53)); socket.receive(inPacket); break } catch (_: Exception) {}
}
if (inPacket.length <= 0) return
                
                val replyPacket = buildIpv4UdpReply(rawPacket, ipHeaderLen, responseBuffer, inPacket.length)
                synchronized(outputStream) {
                    if (isRunning && vpnInterface != null) {
                        outputStream.write(replyPacket)
                    }
                }
            }
        } catch (e: Exception) {
            // تجاهل المهلة المنتهية للحزم الفردية
        }
    }

    private fun buildIpv4UdpReply(req: ByteArray, ipHeaderLen: Int, dnsResp: ByteArray, dnsRespLen: Int): ByteArray {
        val totalLen = ipHeaderLen + 8 + dnsRespLen
        val reply = ByteArray(totalLen)

        System.arraycopy(req, 0, reply, 0, ipHeaderLen)
        reply[2] = ((totalLen shr 8) and 0xFF).toByte()
        reply[3] = (totalLen and 0xFF).toByte()

        // عكس عنوان IP المصدر والوجهة
        System.arraycopy(req, 16, reply, 12, 4)
        System.arraycopy(req, 12, reply, 16, 4)

        // حساب IP Checksum
        reply[10] = 0
        reply[11] = 0
        var sum = 0
        for (i in 0 until ipHeaderLen step 2) {
            sum += ((reply[i].toInt() and 0xFF) shl 8) or (reply[i + 1].toInt() and 0xFF)
        }
        while ((sum shr 16) > 0) {
            sum = (sum and 0xFFFF) + (sum shr 16)
        }
        val checksum = sum.inv() and 0xFFFF
        reply[10] = ((checksum shr 8) and 0xFF).toByte()
        reply[11] = (checksum and 0xFF).toByte()

        // عكس منافذ UDP
        reply[ipHeaderLen] = req[ipHeaderLen + 2]
        reply[ipHeaderLen + 1] = req[ipHeaderLen + 3]
        reply[ipHeaderLen + 2] = req[ipHeaderLen]
        reply[ipHeaderLen + 3] = req[ipHeaderLen + 1]

        val udpLen = 8 + dnsRespLen
        reply[ipHeaderLen + 4] = ((udpLen shr 8) and 0xFF).toByte()
        reply[ipHeaderLen + 5] = (udpLen and 0xFF).toByte()
        reply[ipHeaderLen + 6] = 0
        reply[ipHeaderLen + 7] = 0

        System.arraycopy(dnsResp, 0, reply, ipHeaderLen + 8, dnsRespLen)
        return reply
    }

    private fun stopVpn() {
        isRunning = false
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
            wakeLock = null
        } catch (e: Exception) {
            e.printStackTrace()
        }

        try {
            vpnInterface?.close()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        vpnInterface = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        executor.shutdownNow()
        super.onDestroy()
    }
}
