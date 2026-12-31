package com.sinan.ffgodmode

object Constants {
    val AES_KEY = "Yg&tc%DEuh6%Zc^8".toByteArray(Charsets.UTF_8)
    val AES_IV = "6oyZDr22E3ychjM%".toByteArray(Charsets.UTF_8)
    val AES_OFFSETS = intArrayOf(0, 1, 2, 3, 4, 5, 6, 8, 12, 16)
    const val MAJOR_LOGIN_OFFSET = 64
    const val TCP_ONLINE_PORT = 7090
    const val TCP_CHAT_PORT = 7080
    const val UDP_MATCH_PORT = 5080
    val SKIP_PACKET_TYPES = setOf("0214", "0215")
}
