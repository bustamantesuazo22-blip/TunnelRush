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
import com.testing.gdautojump.automation.AutoJumpEngine
import com.testing.gdautojump.automation.TapController
import com.testing.gdautojump.detection.ScreenCaptureService

/**
 * Servicio en primer plano que muestra el panel flotante de control.
 *
 * El panel usa WindowManager con TYPE_APPLICATION_OVERLAY y flags
 * NOT_FOCUSABLE para no robar el foco del juego. Es arrastrable desde
 * su asa superior y colapsable a un botón mínimo para ser discreto.
 *
 * Controles:
 *  - AUTO : activa/desactiva el motor de auto-jump
 *  - Vehículo : cicla entre cube/ship/ball/ufo/wave/robot/spider
 *  - DET : muestra el estado de la detección por color (captura activa)
 *  - "–" : colapsa el panel a un punto discreto
 *  - "✕" : cierra el overlay por completo
 */
class FloatingOverlayService : Service() {

    companion object {
        private const val CHANNEL_ID = "overlay_channel"
        private const val NOTIFICATION_ID = 1001

        @Volatile
        var isRunning = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, FloatingOverlayService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingOverlayService::class.java))
        }
    }

    private lateinit var windowManager: WindowManager
    private var panelView: View? = null
    private var collapsedView: View? = null
    private val engine = AutoJumpEngine()

    // Vistas del panel
    private var btnAuto: TextView? = null
    private var btnMode: TextView? = null
    private var txtDetection: TextView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        TapController.init(this)
        startForegroundWithType()
        addPanel()
        isRunning = true
    }

    override fun onDestroy() {
        engine.stop()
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
        engine.onStateChanged = { running ->
            btnAuto?.post { updateAutoButton(running) }
        }
        btnAuto?.setOnClickListener {
            if (engine.isRunning) {
                engine.stop()
            } else {
                if (!TapController.isReady) {
                    Toast.makeText(
                        this,
                        getString(R.string.toast_accessibility_needed),
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    engine.start()
                }
            }
        }

        // --- Ciclo de vehículo ---
        btnMode?.text = engine.mode.label
        btnMode?.setOnClickListener {
            btnMode?.text = engine.cycleMode().label
        }

        // --- Estado de la detección ---
        updateDetectionLabel()
        txtDetection?.setOnClickListener {
            if (ScreenCaptureService.isRunning) {
                ScreenCaptureService.stop(this)
                txtDetection?.postDelayed({ updateDetectionLabel() }, 300)
            } else {
                Toast.makeText(
                    this,
                    getString(R.string.toast_enable_capture_from_app),
                    Toast.LENGTH_LONG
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
    }

    /** Versión colapsada: un pequeño punto translúcido, arrastrable. */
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
                    // Si apenas se movió, tratarlo como click (para el punto colapsado)
                    if (!moved) v.performClick()
                    true
                }
                else -> false
            }
        }
    }

    // ---------------- Actualización de la UI ----------------

    private fun updateAutoButton(running: Boolean) {
        btnAuto?.text = getString(if (running) R.string.auto_on else R.string.auto_off)
        btnAuto?.setBackgroundResource(
            if (running) R.drawable.bg_button_active else R.drawable.bg_button_inactive
        )
    }

    private fun updateDetectionLabel() {
        val active = ScreenCaptureService.isRunning
        txtDetection?.text = getString(if (active) R.string.det_on else R.string.det_off)
        txtDetection?.setBackgroundResource(
            if (active) R.drawable.bg_button_active else R.drawable.bg_button_inactive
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
