package com.sinan.ffgodmode

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class PacketVpnService : VpnService() {

    companion object {
        const val ACTION_STOP = "com.sinan.ffgodmode.ACTION_STOP"
    }

    @Volatile private var running = false
    private var tun: ParcelFileDescriptor? = null
    private var upstream: DatagramSocket? = null
    private var tunIn: FileInputStream? = null
    private var tunOut: FileOutputStream? = null
    private var readThread: Thread? = null
    private var upThread: Thread? = null

    private val clientIp = byteArrayOf(10, 0, 0, 2)
    private val portMap = ConcurrentHashMap<String, Int>()
    private val decoderBusy = AtomicBoolean(false)
    private val decoderExec = Executors.newSingleThreadExecutor()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY
        startForeground(1, notification())
        running = true
        tun = establish()
        val fd = tun?.fileDescriptor
        if (fd == null) {
            stopVpn()
            return START_NOT_STICKY
        }
        tunIn = FileInputStream(fd)
        tunOut = FileOutputStream(fd)
        upstream = DatagramSocket().also { protect(it) }
        readThread = thread(name = "tun-read") { readTunLoop() }
        upThread = thread(name = "udp-up") { readUpstreamLoop() }
        return START_NOT_STICKY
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

    private fun readTunLoop() {
        val input = tunIn ?: return
        val buffer = ByteArray(32767)
        while (running) {
            val len = try { input.read(buffer) } catch (_: Exception) { break }
            if (len <= 20) continue
            val ihl = (buffer[0].toInt() and 0x0F) * 4
            val protocol = buffer[9].toInt() and 0xFF
            if (protocol == 17) forwardUdp(buffer, len, ihl)
            else if (protocol == 6) TcpRelay.handleOutbound(this, buffer, len, ihl, tunOut)
        }
    }

    private fun forwardUdp(buffer: ByteArray, len: Int, ihl: Int) {
        if (len < ihl + 8) return
        val srcPort = ((buffer[ihl].toInt() and 0xFF) shl 8) or (buffer[ihl + 1].toInt() and 0xFF)
        val dstPort = ((buffer[ihl + 2].toInt() and 0xFF) shl 8) or (buffer[ihl + 3].toInt() and 0xFF)
        val udpLen = ((buffer[ihl + 4].toInt() and 0xFF) shl 8) or (buffer[ihl + 5].toInt() and 0xFF)
        val payloadLen = udpLen - 8
        if (payloadLen <= 0 || ihl + 8 + payloadLen > len) return
        val dstIpBytes = buffer.copyOfRange(16, 20)
        val dstIp = InetAddress.getByAddress(dstIpBytes)
        val payload = buffer.copyOfRange(ihl + 8, ihl + 8 + payloadLen)
        portMap["${dstIp.hostAddress}:$dstPort"] = srcPort
        try {
            upstream?.send(DatagramPacket(payload, payload.size, InetSocketAddress(dstIp, dstPort)))
        } catch (_: Exception) {}
    }

    private fun readUpstreamLoop() {
        val sock = upstream ?: return
        val buf = ByteArray(32767)
        while (running) {
            val dp = DatagramPacket(buf, buf.size)
            try {
                sock.receive(dp)
            } catch (_: Exception) {
                if (!running) break else continue
            }
            val remoteIp = dp.address
            val remotePort = dp.port
            val key = "${remoteIp.hostAddress}:$remotePort"
            val clientPort = portMap[key] ?: continue
            val payload = dp.data.copyOfRange(0, dp.length)

            if (decoderBusy.compareAndSet(false, true)) {
                decoderExec.execute {
                    try {
                        val dec = PacketDecoder.decode(payload)
                        if (dec.protobufTree != null) EntityExtractor.extract(dec.protobufTree)
                    } catch (_: Exception) {
                    } finally {
                        decoderBusy.set(false)
                    }
                }
            }
            writeUdpToTun(remoteIp.address, remotePort, clientIp, clientPort, payload)
        }
    }

    private fun writeUdpToTun(srcIp: ByteArray, srcPort: Int, dstIp: ByteArray, dstPort: Int, payload: ByteArray) {
        val out: OutputStream = tunOut ?: return
        val total = 20 + 8 + payload.size
        val b = ByteArray(total)
        b[0] = 0x45
        b[2] = ((total shr 8) and 0xFF).toByte()
        b[3] = (total and 0xFF).toByte()
        b[8] = 64
        b[9] = 17
        System.arraycopy(srcIp, 0, b, 12, 4)
        System.arraycopy(dstIp, 0, b, 16, 4)
        val ipSum = ipChecksum(b, 0, 20)
        b[10] = ((ipSum shr 8) and 0xFF).toByte()
        b[11] = (ipSum and 0xFF).toByte()

        val u = 20
        b[u] = ((srcPort shr 8) and 0xFF).toByte()
        b[u + 1] = (srcPort and 0xFF).toByte()
        b[u + 2] = ((dstPort shr 8) and 0xFF).toByte()
        b[u + 3] = (dstPort and 0xFF).toByte()
        val udpLen = 8 + payload.size
        b[u + 4] = ((udpLen shr 8) and 0xFF).toByte()
        b[u + 5] = (udpLen and 0xFF).toByte()
        if (payload.isNotEmpty()) System.arraycopy(payload, 0, b, 28, payload.size)

        synchronized(out) {
            try { out.write(b); out.flush() } catch (_: Exception) {}
        }
    }

    private fun ipChecksum(data: ByteArray, off: Int, len: Int): Int {
        var sum = 0
        var i = off
        val end = off + len
        while (i + 1 < end) {
            sum += ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) sum += (data[i].toInt() and 0xFF) shl 8
        while ((sum shr 16) != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        return sum.inv() and 0xFFFF
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    private fun stopVpn() {
        if (!running && tun == null && upstream == null) {
            stopSelf()
            return
        }
        running = false
        try { tun?.close() } catch (_: Exception) {}
        try { upstream?.close() } catch (_: Exception) {}
        try { tunIn?.close() } catch (_: Exception) {}
        try { tunOut?.close() } catch (_: Exception) {}
        tun = null
        upstream = null
        tunIn = null
        tunOut = null
        portMap.clear()
        TcpRelay.closeAll()
        decoderExec.shutdownNow()
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        try { tun?.close() } catch (_: Exception) {}
        try { upstream?.close() } catch (_: Exception) {}
        TcpRelay.closeAll()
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
