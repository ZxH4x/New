package com.sinan.ffgodmode

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.FileInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.concurrent.thread

class PacketVpnService : VpnService() {
    private var tun: ParcelFileDescriptor? = null
    private var running = false
    private var upstream: DatagramSocket? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running) return START_STICKY
        startForeground(1, notification())
        running = true
        tun = establish()
        upstream = DatagramSocket().also { protect(it) }
        thread(name = "vpn-read") { readLoop() }
        return START_STICKY
    }

    private fun establish(): ParcelFileDescriptor? {
        val builder = Builder()
            .addAddress("10.0.0.2", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("1.1.1.1")
            .setMtu(1500)
            .setSession("FFGodMode")

        try { builder.addAllowedApplication("com.dts.freefireth") } catch (_: Exception) {}
        try { builder.addAllowedApplication("com.dts.freefiremax") } catch (_: Exception) {}

        return builder.establish()
    }

    private fun readLoop() {
        val fd = tun?.fileDescriptor ?: return
        val input = FileInputStream(fd)
        val buffer = ByteArray(32767)
        while (running) {
            val len = try { input.read(buffer) } catch (_: Exception) { break }
            if (len <= 0) continue

            val ihl = (buffer[0].toInt() and 0x0F) * 4
            val protocol = buffer[9].toInt() and 0xFF

            if (protocol == 17) { // UDP
                val dstPort = ((buffer[ihl + 2].toInt() and 0xFF) shl 8) or (buffer[ihl + 3].toInt() and 0xFF)
                val udpLen = ((buffer[ihl + 4].toInt() and 0xFF) shl 8) or (buffer[ihl + 5].toInt() and 0xFF)
                val payloadLen = udpLen - 8
                if (payloadLen <= 0) continue
                val payload = buffer.copyOfRange(ihl + 8, ihl + 8 + payloadLen)
                val dec = PacketDecoder.decode(payload)
                if (dec.protobufTree != null) {
                    EntityExtractor.extract(dec.protobufTree)
                }
                try {
                    val dstIp = InetAddress.getByAddress(buffer.copyOfRange(16, 20))
                    val pkt = DatagramPacket(payload, payload.size, InetSocketAddress(dstIp, dstPort))
                    upstream?.send(pkt)
                } catch (_: Exception) {}
            }
        }
    }

    override fun onDestroy() {
        running = false
        tun?.close()
        upstream?.close()
        EntityExtractor.clear()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val ch = if (Build.VERSION.SDK_INT >= 26) {
            val c = NotificationChannel("vpn", "VPN", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(c)
            c.id
        } else null
        return Notification.Builder(this, ch)
            .setContentTitle("FF GodMode active")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .build()
    }
}
