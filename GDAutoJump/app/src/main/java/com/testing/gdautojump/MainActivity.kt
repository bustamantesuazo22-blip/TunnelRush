package com.testing.gdautojump

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.testing.gdautojump.automation.AutoJumpAccessibilityService
import com.testing.gdautojump.detection.ProjectionHolder
import com.testing.gdautojump.detection.ScreenCaptureService
import com.testing.gdautojump.overlay.FloatingOverlayService

/**
 * Pantalla principal: guía al usuario por los tres permisos necesarios
 * y arranca/detiene el overlay flotante.
 *
 * Pasos:
 *  1. Permiso de superposición (SYSTEM_ALERT_WINDOW).
 *  2. Activar el servicio de accesibilidad (inyección de gestos).
 *  3. (Opcional) Conceder captura de pantalla para la detección por color.
 *  4. Iniciar el overlay y abrir el juego.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var statusOverlay: TextView
    private lateinit var statusAccessibility: TextView
    private lateinit var statusCapture: TextView

    /** Diálogo del sistema para conceder MediaProjection. */
    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                ProjectionHolder.resultCode = result.resultCode
                ProjectionHolder.data = result.data
                startForegroundService(Intent(this, ScreenCaptureService::class.java))
                Toast.makeText(this, R.string.toast_capture_started, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, R.string.toast_capture_denied, Toast.LENGTH_SHORT).show()
            }
            refreshStatus()
        }

    /** Pedir POST_NOTIFICATIONS en API 33+ para las notificaciones de los servicios. */
    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* opcional */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusOverlay = findViewById(R.id.status_overlay)
        statusAccessibility = findViewById(R.id.status_accessibility)
        statusCapture = findViewById(R.id.status_capture)

        // Paso 1: permiso de superposición
        findViewById<Button>(R.id.btn_overlay_permission).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            } else {
                Toast.makeText(this, R.string.toast_already_granted, Toast.LENGTH_SHORT).show()
            }
        }

        // Paso 2: servicio de accesibilidad
        findViewById<Button>(R.id.btn_accessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        // Paso 3 (opcional): captura de pantalla para detección por color
        findViewById<Button>(R.id.btn_capture).setOnClickListener {
            if (ScreenCaptureService.isRunning) {
                ScreenCaptureService.stop(this)
                statusCapture.postDelayed({ refreshStatus() }, 300)
            } else {
                val mpm =
                    getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projectionLauncher.launch(mpm.createScreenCaptureIntent())
            }
        }

        // Paso 4: iniciar / detener overlay
        findViewById<Button>(R.id.btn_start_overlay).setOnClickListener {
            when {
                !Settings.canDrawOverlays(this) ->
                    Toast.makeText(this, R.string.toast_need_overlay, Toast.LENGTH_LONG).show()
                !AutoJumpAccessibilityService.isEnabled ->
                    Toast.makeText(this, R.string.toast_need_accessibility, Toast.LENGTH_LONG)
                        .show()
                else -> {
                    FloatingOverlayService.start(this)
                    Toast.makeText(this, R.string.toast_overlay_started, Toast.LENGTH_SHORT).show()
                }
            }
        }
        findViewById<Button>(R.id.btn_stop_overlay).setOnClickListener {
            FloatingOverlayService.stop(this)
            ScreenCaptureService.stop(this)
            refreshStatus()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    /** Refresca los indicadores de estado de cada permiso/servicio. */
    private fun refreshStatus() {
        statusOverlay.text = getString(
            R.string.status_overlay_fmt,
            check(Settings.canDrawOverlays(this))
        )
        statusAccessibility.text = getString(
            R.string.status_accessibility_fmt,
            check(AutoJumpAccessibilityService.isEnabled)
        )
        statusCapture.text = getString(
            R.string.status_capture_fmt,
            check(ScreenCaptureService.isRunning)
        )
    }

    private fun check(ok: Boolean) = getString(if (ok) R.string.status_ok else R.string.status_pending)
}
