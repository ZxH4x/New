package com.sinan.ffgodmode

object AimController {
    var enabled: Boolean = false
    var target: Entity? = null

    fun onOutgoingAim(payload: ByteArray): ByteArray {
        if (!enabled) return payload
        val t = target ?: return payload
        // Placeholder: patch yaw/pitch bytes after PCAP confirmation.
        return payload
    }
}
