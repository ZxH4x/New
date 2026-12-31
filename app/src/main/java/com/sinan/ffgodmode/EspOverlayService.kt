package com.sinan.ffgodmode

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.WindowManager

class EspOverlayService : Service() {
    private lateinit var wm: WindowManager
    private var view: EspView? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(2, notification())
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val v = EspView(this)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        try {
            wm.addView(v, lp)
            view = v
        } catch (_: Exception) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        try { view?.let { wm.removeView(it) } } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(): Notification {
        val ch = if (Build.VERSION.SDK_INT >= 26) {
            val c = NotificationChannel("esp", "ESP", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(c)
            c.id
        } else null
        return Notification.Builder(this, ch)
            .setContentTitle("ESP running")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()
    }
}

class EspView(context: Context) : android.view.View(context) {
    private val paint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.RED
    }
    private val text = Paint().apply { color = Color.WHITE; textSize = 28f }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val entities = PacketEngine.entities.values
        if (entities.isEmpty()) return
        val cx = width / 2f
        val cy = height / 2f
        for (e in entities) {
            if (e.hp <= 0) continue
            val sx = cx + e.x * 50f
            val sy = cy - e.z * 50f
            val boxH = 120f
            val boxW = 60f
            canvas.drawRect(sx - boxW / 2, sy - boxH, sx + boxW / 2, sy, paint)
            canvas.drawText("HP ${e.hp}", sx, sy - boxH - 8, text)
            canvas.drawLine(cx, cy, sx, sy, paint)
        }
        invalidate()
    }
}
