package com.sinan.ffgodmode

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object ShizukuBridge {
    fun isReady(): Boolean = try {
        Shizuku.pingBinder() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }

    fun requestPermission(code: Int = 1001) {
        try { Shizuku.requestPermission(code) } catch (_: Throwable) {}
    }

    fun grantInternet(pkg: String) {
        if (!isReady()) return
        try {
            val p = Shizuku.newProcess(arrayOf("sh", "-c", "pm grant $pkg android.permission.INTERNET"), null, null)
            p.waitFor(); p.destroy()
        } catch (_: Throwable) {}
    }

    fun packageExists(pkg: String): Boolean {
        if (!isReady()) return false
        return try {
            val p = Shizuku.newProcess(arrayOf("sh", "-c", "pm list packages $pkg"), null, null)
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor(); p.destroy()
            out.contains(pkg)
        } catch (_: Throwable) { false }
    }
}
