package com.sinan.ffgodmode

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }

        root.addView(Button(this).apply {
            text = "1. Start VPN (FF + FF MAX)"
            setOnClickListener {
                val prep = VpnService.prepare(this@MainActivity)
                if (prep != null) startActivityForResult(prep, 100)
                else startVpn()
            }
        })

        root.addView(Button(this).apply {
            text = "2. Overlay Permission"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        })

        root.addView(Button(this).apply {
            text = "3. Start ESP"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Grant overlay first", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
                startForegroundService(Intent(this@MainActivity, EspOverlayService::class.java))
            }
        })

        root.addView(Button(this).apply {
            text = "Stop all"
            setOnClickListener {
                val stopIntent = Intent(this@MainActivity, PacketVpnService::class.java).setAction(PacketVpnService.ACTION_STOP)
                try { startService(stopIntent) } catch (_: Exception) {}
                try { stopService(Intent(this@MainActivity, PacketVpnService::class.java)) } catch (_: Exception) {}
                try { stopService(Intent(this@MainActivity, EspOverlayService::class.java)) } catch (_: Exception) {}
                EntityExtractor.clear()
                Toast.makeText(this@MainActivity, "Stopped", Toast.LENGTH_SHORT).show()
            }
        })

        setContentView(root)
    }

    private fun startVpn() {
        startForegroundService(Intent(this, PacketVpnService::class.java))
        Toast.makeText(this, "VPN started", Toast.LENGTH_SHORT).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 100 && resultCode == RESULT_OK) startVpn()
    }
}
