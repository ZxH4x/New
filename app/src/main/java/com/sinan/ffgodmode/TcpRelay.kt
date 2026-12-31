package com.sinan.ffgodmode

import android.net.VpnService
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.random.Random

object TcpRelay {
    private class Conn(
        val socket: Socket,
        var serverSeq: Int,
        var clientSeq: Int,
        val clientIp: ByteArray,
        val remoteIp: ByteArray,
        val clientPort: Int,
        val remotePort: Int
    )

    private val conns = ConcurrentHashMap<String, Conn>()

    fun handleOutbound(vpn: VpnService, pkt: ByteArray, len: Int, ihl: Int, out: OutputStream?) {
        if (out == null || len < ihl + 20) return
        val srcIp = pkt.copyOfRange(12, 16)
        val dstIp = pkt.copyOfRange(16, 20)
        val srcPort = ((pkt[ihl].toInt() and 0xFF) shl 8) or (pkt[ihl + 1].toInt() and 0xFF)
        val dstPort = ((pkt[ihl + 2].toInt() and 0xFF) shl 8) or (pkt[ihl + 3].toInt() and 0xFF)
        val seq = readInt(pkt, ihl + 4)
        val dataOff = ((pkt[ihl + 12].toInt() and 0xFF) shr 4) * 4
        val flags = pkt[ihl + 13].toInt() and 0xFF
        val payload = if (len > ihl + dataOff) pkt.copyOfRange(ihl + dataOff, len) else ByteArray(0)
        val key = "${InetAddress.getByAddress(dstIp).hostAddress}:$dstPort:$srcPort"

        if ((flags and 0x02) != 0 && (flags and 0x10) == 0) {
            var c = conns[key]
            if (c == null) {
                val sock = Socket()
                try {
                    vpn.protect(sock)
                    sock.tcpNoDelay = true
                    sock.connect(InetSocketAddress(InetAddress.getByAddress(dstIp), dstPort), 4000)
                } catch (_: Exception) {
                    try { sock.close() } catch (_: Exception) {}
                    return
                }
                c = Conn(sock, Random.nextInt(), seq + 1, srcIp, dstIp, srcPort, dstPort)
                conns[key] = c
                val current = c
                thread(name = "tcp-up-$dstPort") {
                    try {
                        val buf = ByteArray(8192)
                        val ins = sock.getInputStream()
                        while (!sock.isClosed) {
                            val n = ins.read(buf)
                            if (n <= 0) break
                            val data = buf.copyOfRange(0, n)
                            synchronized(current) {
                                sendTcp(out, current, current.serverSeq, current.clientSeq, 0x18, data)
                                current.serverSeq += n
                            }
                        }
                    } catch (_: Exception) {
                    } finally {
                        try { sock.close() } catch (_: Exception) {}
                        conns.remove(key)
                    }
                }
            }
            synchronized(c!!) {
                sendTcp(out, c, c.serverSeq, c.clientSeq, 0x12, ByteArray(0))
            }
            return
        }

        val c = conns[key] ?: return
        if (payload.isNotEmpty()) {
            synchronized(c) {
                try {
                    c.socket.getOutputStream().write(payload)
                    c.socket.getOutputStream().flush()
                } catch (_: Exception) {}
                c.clientSeq += payload.size
                sendTcp(out, c, c.serverSeq, c.clientSeq, 0x10, ByteArray(0))
            }
        }
        if ((flags and 0x01) != 0 || (flags and 0x04) != 0) {
            try { c.socket.close() } catch (_: Exception) {}
            conns.remove(key)
        }
    }

    private fun sendTcp(out: OutputStream, c: Conn, seq: Int, ack: Int, flags: Int, payload: ByteArray) {
        val total = 20 + 20 + payload.size
        val b = ByteArray(total)
        b[0] = 0x45
        b[2] = ((total shr 8) and 0xFF).toByte()
        b[3] = (total and 0xFF).toByte()
        b[8] = 64
        b[9] = 6
        System.arraycopy(c.remoteIp, 0, b, 12, 4)
        System.arraycopy(c.clientIp, 0, b, 16, 4)
        val csum = ipChecksum(b, 0, 20)
        b[10] = ((csum shr 8) and 0xFF).toByte()
        b[11] = (csum and 0xFF).toByte()

        val t = 20
        b[t] = ((c.remotePort shr 8) and 0xFF).toByte()
        b[t + 1] = (c.remotePort and 0xFF).toByte()
        b[t + 2] = ((c.clientPort shr 8) and 0xFF).toByte()
        b[t + 3] = (c.clientPort and 0xFF).toByte()
        writeInt(b, t + 4, seq)
        writeInt(b, t + 8, ack)
        b[t + 12] = 0x50
        b[t + 13] = flags.toByte()
        b[t + 14] = 0xFF
        b[t + 15] = 0xFF
        if (payload.isNotEmpty()) System.arraycopy(payload, 0, b, t + 20, payload.size)

        val tcpLen = 20 + payload.size
        val pseudo = ByteArray(12 + tcpLen)
        System.arraycopy(c.remoteIp, 0, pseudo, 0, 4)
        System.arraycopy(c.clientIp, 0, pseudo, 4, 4)
        pseudo[9] = 6
        pseudo[10] = ((tcpLen shr 8) and 0xFF).toByte()
        pseudo[11] = (tcpLen and 0xFF).toByte()
        System.arraycopy(b, t, pseudo, 12, tcpLen)
        val tcsum = ipChecksum(pseudo, 0, pseudo.size)
        b[t + 16] = ((tcsum shr 8) and 0xFF).toByte()
        b[t + 17] = (tcsum and 0xFF).toByte()

        synchronized(out) {
            try { out.write(b); out.flush() } catch (_: Exception) {}
        }
    }

    fun closeAll() {
        conns.values.forEach { try { it.socket.close() } catch (_: Exception) {} }
        conns.clear()
    }

    private fun readInt(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)

    private fun writeInt(b: ByteArray, off: Int, v: Int) {
        b[off] = ((v ushr 24) and 0xFF).toByte()
        b[off + 1] = ((v ushr 16) and 0xFF).toByte()
        b[off + 2] = ((v ushr 8) and 0xFF).toByte()
        b[off + 3] = (v and 0xFF).toByte()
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
}
