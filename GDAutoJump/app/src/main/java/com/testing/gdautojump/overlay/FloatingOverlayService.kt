package com.testing.gdautojump.overlay

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.testing.gdautojump.R
import com.testing.gdautojump.automation.AutoJumpAccessibilityService
import com.testing.gdautojump.automation.AutoJumpConfig
import com.testing.gdautojump.detection.ScreenCaptureService

/**
 * Overlay flotante OPCIONAL de acceso rápido.
 *
 * El panel de control principal vive en la MainActivity (más discreto);
 * este overlay solo replica los controles esenciales para no salir del
 * juego: AUTO on/off, ciclo de vehículo y estado de la detección.
 * Todo el estado vive en [AutoJumpConfig]; el motor corre dentro del
 * servicio de accesibilidad, así que este overlay puede cerrarse sin
 * detener el auto-jump.
 */
class FloatingOverlayService : Service() {

    companion object {
        private const val CHANNEL_ID = "overlay_channel"
        private const val NOTIFICATION_ID = 1001

        @Volatile
        var isRunning = false
            private set

        fun start(context: Context) {
            context.startForegroundService(Intent(context, FloatingOverlayService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingOverlayService::class.java))
        }
    }

    private lateinit var windowManager: WindowManager
    private var panelView: View? = null
    private var collapsedView: View? = null

    private var btnAuto: TextView? = null
    private var btnMode: TextView? = null
    private var txtDetection: TextView? = null

    /** Refresca la UI del panel cuando la config cambia desde cualquier sitio. */
    private val configListener: () -> Unit = {
        panelView?.post { refreshPanel() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        AutoJumpConfig.init(this)
        AutoJumpConfig.addListener(configListener)
        startForegroundWithType()
        addPanel()
        isRunning = true
    }

    override fun onDestroy() {
        AutoJumpConfig.removeListener(configListener)
        removeViews()
        isRunning = false
        super.onDestroy()
    }

    // ---------------- Construcción del overlay ----------------

    /** LayoutParams base para ventanas de overlay que no roban el foco. */
    private fun overlayParams(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 12
            y = 200
        }

    @SuppressLint("InflateParams")
    private fun addPanel() {
        val view = LayoutInflater.from(this).inflate(R.layout.overlay_panel, null)
        val params = overlayParams()

        btnAuto = view.findViewById(R.id.btn_auto)
        btnMode = view.findViewById(R.id.btn_mode)
        txtDetection = view.findViewById(R.id.txt_detection)

        // --- AUTO ON/OFF ---
        btnAuto?.setOnClickListener {
            if (!AutoJumpConfig.enabled && !AutoJumpAccessibilityService.isEnabled) {
                Toast.makeText(
                    this, getString(R.string.toast_accessibility_needed), Toast.LENGTH_LONG
                ).show()
            } else {
                AutoJumpConfig.setEnabled(!AutoJumpConfig.enabled)
            }
        }

        // --- Ciclo de vehículo ---
        btnMode?.setOnClickListener {
            AutoJumpConfig.setMode(AutoJumpConfig.mode.next())
        }

        // --- Estado / apagado de la detección por color ---
        txtDetection?.setOnClickListener {
            if (ScreenCaptureService.isRunning) {
                ScreenCaptureService.stop(this)
                txtDetection?.postDelayed({ refreshPanel() }, 300)
            } else {
                Toast.makeText(
                    this, getString(R.string.toast_enable_capture_from_app), Toast.LENGTH_LONG
                ).show()
            }
        }

        // --- Colapsar / cerrar ---
        view.findViewById<View>(R.id.btn_collapse).setOnClickListener { collapse() }
        view.findViewById<View>(R.id.btn_close).setOnClickListener { stopSelf() }

        // --- Arrastre desde el asa ---
        makeDraggable(view.findViewById(R.id.drag_handle), view, params)

        windowManager.addView(view, params)
        panelView = view
        refreshPanel()
    }

    /** Versión colapsada: un punto discreto y translúcido, arrastrable. */
    @SuppressLint("InflateParams")
    private fun collapse() {
        panelView?.let { windowManager.removeView(it) }
        panelView = null

        val dot = LayoutInflater.from(this).inflate(R.layout.overlay_collapsed, null)
        val params = overlayParams()
        dot.findViewById<View>(R.id.btn_expand).setOnClickListener {
            windowManager.removeView(dot)
            collapsedView = null
            addPanel()
        }
        makeDraggable(dot, dot, params)
        windowManager.addView(dot, params)
        collapsedView = dot
    }

    private fun removeViews() {
        panelView?.let { runCatching { windowManager.removeView(it) } }
        collapsedView?.let { runCatching { windowManager.removeView(it) } }
        panelView = null
        collapsedView = null
    }

    /** Permite mover la ventana arrastrando [handle]. */
    @SuppressLint("ClickableViewAccessibility")
    private fun makeDraggable(handle: View, window: View, params: WindowManager.LayoutParams) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        handle.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (dx * dx + dy * dy > 25) moved = true
                    params.x = startX + dx
                    params.y = startY + dy
                    windowManager.updateViewLayout(window, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    // Si apenas se movió, tratarlo como click (punto colapsado)
                    if (!moved) v.performClick()
                    true
                }
                else -> false
            }
        }
    }

    // ---------------- Actualización de la UI ----------------

    private fun refreshPanel() {
        val running = AutoJumpConfig.enabled
        btnAuto?.text = getString(if (running) R.string.auto_on else R.string.auto_off)
        btnAuto?.setBackgroundResource(
            if (running) R.drawable.bg_button_active else R.drawable.bg_button_inactive
        )
        btnMode?.text = AutoJumpConfig.mode.label

        val det = ScreenCaptureService.isRunning
        txtDetection?.text = getString(if (det) R.string.det_on else R.string.det_off)
        txtDetection?.setBackgroundResource(
            if (det) R.drawable.bg_button_active else R.drawable.bg_button_inactive
        )
    }

    // ---------------- Notificación de primer plano ----------------

    private fun startForegroundWithType() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.overlay_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText(getString(R.string.overlay_notification_text))
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }
}
