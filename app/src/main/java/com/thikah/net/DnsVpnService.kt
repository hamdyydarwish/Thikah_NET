package com.thikah.net

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import kotlin.concurrent.thread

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
        builder.addDnsServer("1.1.1.1")
        builder.addRoute("1.1.1.1", 32)
        builder.setMtu(1500)

        vpnInterface = builder.establish()
        if (vpnInterface != null) {
            isRunning = true
            startDnsForwarder()
        }
    }

    private fun startDnsForwarder() {
        val fd = vpnInterface?.fileDescriptor ?: return
        thread {
            val inputStream = FileInputStream(fd)
            val outputStream = FileOutputStream(fd)
            val packet = ByteBuffer.allocate(32767)

            while (isRunning && vpnInterface != null) {
                try {
                    val length = inputStream.read(packet.array())
                    if (length > 0) {
                        forwardDnsPacket(packet.array(), length, outputStream)
                        packet.clear()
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

        thread {
            try {
                DatagramSocket().use { socket ->
                    protect(socket)
                    socket.soTimeout = 2000
                    val targetAddress = InetAddress.getByName("1.1.1.1")
                    val outPacket = DatagramPacket(dnsQuery, dnsQuery.size, targetAddress, 53)
                    socket.send(outPacket)

                    val responseBuffer = ByteArray(1024)
                    val inPacket = DatagramPacket(responseBuffer, responseBuffer.size)
                    socket.receive(inPacket)

                    val replyPacket = buildIpv4UdpReply(rawPacket, ipHeaderLen, responseBuffer, inPacket.length)
                    synchronized(outputStream) {
                        outputStream.write(replyPacket)
                    }
                }
            } catch (e: Exception) {
                // تجاهل المهلة المنتهية للحزم الفردية
            }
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
            vpnInterface?.close()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        vpnInterface = null
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }
}
