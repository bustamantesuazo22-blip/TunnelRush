package com.testing.gdautojump.automation

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Configuración global del auto-jump, compartida entre la MainActivity
 * (panel de control), el servicio de accesibilidad (motor) y el overlay
 * flotante opcional.
 *
 * - Los cambios se notifican a los [listeners] registrados (el servicio
 *   de accesibilidad arranca/detiene el motor al vuelo).
 * - Vehículo y timings se persisten en SharedPreferences; el estado
 *   [enabled] NO se persiste: la app siempre arranca con el auto-jump
 *   apagado por seguridad.
 */
object AutoJumpConfig {

    private const val PREFS_NAME = "autojump_config"
    private const val KEY_MODE = "mode"
    private const val KEY_INTERVAL = "interval_ms"
    private const val KEY_TAP = "tap_ms"

    // Rangos permitidos para los ajustes manuales
    const val INTERVAL_MIN_MS = 150L
    const val INTERVAL_MAX_MS = 1000L
    const val TAP_MIN_MS = 30L
    const val TAP_MAX_MS = 400L

    private var prefs: SharedPreferences? = null
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /** Auto-jump activo (no persistido). */
    @Volatile
    var enabled: Boolean = false
        private set

    /** Vehículo actual. */
    @Volatile
    var mode: GameMode = GameMode.CUBE
        private set

    /** Intervalo entre pulsaciones en modo rítmico (ms). */
    @Volatile
    var intervalMs: Long = GameMode.CUBE.baseIntervalMs
        private set

    /** Duración de cada pulsación (ms): corto = tap, largo = hold. */
    @Volatile
    var tapMs: Long = GameMode.CUBE.tapDurationMs
        private set

    /** Idempotente: carga la configuración persistida la primera vez. */
    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = p
        mode = runCatching { GameMode.valueOf(p.getString(KEY_MODE, null) ?: "") }
            .getOrDefault(GameMode.CUBE)
        intervalMs = p.getLong(KEY_INTERVAL, mode.baseIntervalMs)
            .coerceIn(INTERVAL_MIN_MS, INTERVAL_MAX_MS)
        tapMs = p.getLong(KEY_TAP, mode.tapDurationMs)
            .coerceIn(TAP_MIN_MS, TAP_MAX_MS)
    }

    fun setEnabled(value: Boolean) {
        if (enabled == value) return
        enabled = value
        notifyListeners()
    }

    /**
     * Cambia el vehículo. Con [resetTimings] los ajustes vuelven a los
     * valores por defecto del vehículo (comportamiento del selector).
     */
    fun setMode(value: GameMode, resetTimings: Boolean = true) {
        mode = value
        if (resetTimings) {
            intervalMs = value.baseIntervalMs
            tapMs = value.tapDurationMs
        }
        persist()
        notifyListeners()
    }

    /** Ajuste manual de timings desde los sliders del panel. */
    fun setTimings(interval: Long, tap: Long) {
        intervalMs = interval.coerceIn(INTERVAL_MIN_MS, INTERVAL_MAX_MS)
        tapMs = tap.coerceIn(TAP_MIN_MS, TAP_MAX_MS)
        persist()
        notifyListeners()
    }

    fun addListener(listener: () -> Unit) = listeners.add(listener)
    fun removeListener(listener: () -> Unit) = listeners.remove(listener)

    private fun persist() {
        prefs?.edit()
            ?.putString(KEY_MODE, mode.name)
            ?.putLong(KEY_INTERVAL, intervalMs)
            ?.putLong(KEY_TAP, tapMs)
            ?.apply()
    }

    private fun notifyListeners() = listeners.forEach { it.invoke() }
}
