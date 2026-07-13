package com.testing.gdautojump

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.testing.gdautojump.automation.AutoJumpAccessibilityService
import com.testing.gdautojump.automation.AutoJumpConfig
import com.testing.gdautojump.automation.GameMode
import com.testing.gdautojump.detection.ProjectionHolder
import com.testing.gdautojump.detection.ScreenCaptureService
import com.testing.gdautojump.overlay.FloatingOverlayService

/**
 * Pantalla principal con el PANEL DE CONTROL integrado (discreto: todo
 * se maneja desde la app, sin necesidad del overlay):
 *
 *  - Permisos guiados: superposición (opcional), accesibilidad
 *    (obligatorio) y captura de pantalla (opcional, para detección).
 *  - Interruptor de Auto Jump: al activarlo, el motor dentro del
 *    servicio de accesibilidad empieza a pulsar en el juego.
 *  - Selector de vehículo (cube/ship/ball/ufo/wave/robot/spider).
 *  - Sliders de timing: intervalo entre saltos y duración de pulsación.
 *  - Botón opcional para mostrar el mini-overlay flotante en juego.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var statusAccessibility: TextView
    private lateinit var statusCapture: TextView
    private lateinit var swAuto: SwitchCompat
    private lateinit var spinnerMode: Spinner
    private lateinit var seekInterval: SeekBar
    private lateinit var seekTap: SeekBar
    private lateinit var txtInterval: TextView
    private lateinit var txtTap: TextView

    /** Evita bucles cuando la UI se actualiza desde la config. */
    private var updatingUi = false

    private val configListener: () -> Unit = {
        runOnUiThread { syncUiFromConfig() }
    }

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

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* opcional */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        AutoJumpConfig.init(this)

        statusAccessibility = findViewById(R.id.status_accessibility)
        statusCapture = findViewById(R.id.status_capture)
        swAuto = findViewById(R.id.sw_auto)
        spinnerMode = findViewById(R.id.spinner_mode)
        seekInterval = findViewById(R.id.seek_interval)
        seekTap = findViewById(R.id.seek_tap)
        txtInterval = findViewById(R.id.txt_interval)
        txtTap = findViewById(R.id.txt_tap)

        setupPermissionButtons()
        setupControlPanel()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        AutoJumpConfig.addListener(configListener)
        syncUiFromConfig()
        refreshStatus()
    }

    override fun onPause() {
        AutoJumpConfig.removeListener(configListener)
        super.onPause()
    }

    // ---------------- Permisos ----------------

    private fun setupPermissionButtons() {
        findViewById<Button>(R.id.btn_accessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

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

        // Overlay flotante: opcional, requiere permiso de superposición
        findViewById<Button>(R.id.btn_show_overlay).setOnClickListener {
            when {
                FloatingOverlayService.isRunning -> FloatingOverlayService.stop(this)
                !Settings.canDrawOverlays(this) -> startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
                else -> {
                    FloatingOverlayService.start(this)
                    Toast.makeText(this, R.string.toast_overlay_started, Toast.LENGTH_SHORT)
                        .show()
                }
            }
        }
    }

    // ---------------- Panel de control ----------------

    private fun setupControlPanel() {
        // Interruptor principal de Auto Jump
        swAuto.setOnCheckedChangeListener { _, checked ->
            if (updatingUi) return@setOnCheckedChangeListener
            if (checked && !AutoJumpAccessibilityService.isEnabled) {
                Toast.makeText(this, R.string.toast_need_accessibility, Toast.LENGTH_LONG).show()
                swAuto.isChecked = false
                return@setOnCheckedChangeListener
            }
            AutoJumpConfig.setEnabled(checked)
        }

        // Selector de vehículo
        spinnerMode.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            GameMode.entries.map { it.label }
        )
        spinnerMode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (updatingUi) return
                // Cambiar de vehículo restaura sus timings por defecto
                AutoJumpConfig.setMode(GameMode.entries[pos], resetTimings = true)
            }

            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        // Slider: intervalo entre saltos (modo rítmico)
        seekInterval.max = (AutoJumpConfig.INTERVAL_MAX_MS - AutoJumpConfig.INTERVAL_MIN_MS).toInt()
        seekInterval.setOnSeekBarChangeListener(onSeek { progress ->
            val interval = AutoJumpConfig.INTERVAL_MIN_MS + progress
            AutoJumpConfig.setTimings(interval, AutoJumpConfig.tapMs)
        })

        // Slider: duración de la pulsación (tap corto vs. hold)
        seekTap.max = (AutoJumpConfig.TAP_MAX_MS - AutoJumpConfig.TAP_MIN_MS).toInt()
        seekTap.setOnSeekBarChangeListener(onSeek { progress ->
            val tap = AutoJumpConfig.TAP_MIN_MS + progress
            AutoJumpConfig.setTimings(AutoJumpConfig.intervalMs, tap)
        })
    }

    /** Helper: listener de SeekBar que solo reacciona a cambios del usuario. */
    private fun onSeek(onUserChange: (Int) -> Unit) =
        object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && !updatingUi) onUserChange(progress)
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        }

    /** Vuelca el estado de [AutoJumpConfig] a los controles. */
    private fun syncUiFromConfig() {
        updatingUi = true
        swAuto.isChecked = AutoJumpConfig.enabled
        spinnerMode.setSelection(AutoJumpConfig.mode.ordinal)
        seekInterval.progress =
            (AutoJumpConfig.intervalMs - AutoJumpConfig.INTERVAL_MIN_MS).toInt()
        seekTap.progress = (AutoJumpConfig.tapMs - AutoJumpConfig.TAP_MIN_MS).toInt()
        txtInterval.text = getString(R.string.interval_fmt, AutoJumpConfig.intervalMs)
        txtTap.text = getString(R.string.tap_fmt, AutoJumpConfig.tapMs)
        updatingUi = false
    }

    private fun refreshStatus() {
        statusAccessibility.text = getString(
            R.string.status_accessibility_fmt,
            check(AutoJumpAccessibilityService.isEnabled)
        )
        statusCapture.text = getString(
            R.string.status_capture_fmt,
            check(ScreenCaptureService.isRunning)
        )
    }

    private fun check(ok: Boolean) =
        getString(if (ok) R.string.status_ok else R.string.status_pending)
}
