package com.testing.gdautojump.automation

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import com.testing.gdautojump.detection.ColorDetectionEngine
import com.testing.gdautojump.detection.ScreenCaptureService

/**
 * Motor central del auto-jump. Lee toda su configuración (vehículo,
 * intervalo, duración de pulsación) de [AutoJumpConfig] en cada tick,
 * por lo que los cambios hechos desde la MainActivity o el overlay se
 * aplican al instante sin reiniciar.
 *
 * Estrategias combinadas automáticamente:
 *
 *  1. MODO DETECCIÓN (preferido): si la captura de pantalla está activa,
 *     sondea [ColorDetectionEngine] a ~30 Hz y pulsa cuando hay obstáculo,
 *     respetando el cooldown del vehículo.
 *
 *  2. MODO RÍTMICO (fallback): sin captura, pulsa a intervalos regulares
 *     según [AutoJumpConfig.intervalMs].
 */
class AutoJumpEngine {

    companion object {
        private const val TAG = "AutoJumpEngine"
        private const val DETECTION_POLL_MS = 33L // ~30 fps de sondeo
        private const val RHYTHM_POLL_MS = 15L
    }

    @Volatile
    var isRunning = false
        private set

    /** Callback para que la UI refleje el estado (overlay). */
    var onStateChanged: ((running: Boolean) -> Unit)? = null

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var lastActionAt = 0L
    private var tapInFlight = false

    /** Bucle principal: decide en cada tick si hay que pulsar. */
    private val tick = object : Runnable {
        override fun run() {
            val h = handler ?: return
            if (!isRunning) return

            val now = SystemClock.elapsedRealtime()
            val detectionActive = ScreenCaptureService.isRunning

            val shouldTap = if (detectionActive) {
                ColorDetectionEngine.obstacleAhead &&
                        now - lastActionAt >= AutoJumpConfig.mode.detectionCooldownMs
            } else {
                now - lastActionAt >= AutoJumpConfig.intervalMs
            }

            if (shouldTap && !tapInFlight) {
                tapInFlight = true
                lastActionAt = now
                val ok = TapController.tap(AutoJumpConfig.tapMs) { tapInFlight = false }
                if (!ok) {
                    tapInFlight = false
                    Log.w(TAG, "Tap fallido: ¿servicio de accesibilidad activo?")
                }
            }

            h.postDelayed(this, if (detectionActive) DETECTION_POLL_MS else RHYTHM_POLL_MS)
        }
    }

    /** Arranca el bucle de automatización en su propio hilo. */
    @Synchronized
    fun start() {
        if (isRunning) return
        if (!TapController.isReady) {
            Log.w(TAG, "No se puede iniciar: TapController no está listo")
            return
        }
        val t = HandlerThread("AutoJumpEngine").also { it.start() }
        thread = t
        handler = Handler(t.looper)
        lastActionAt = 0L
        tapInFlight = false
        isRunning = true
        handler?.post(tick)
        onStateChanged?.invoke(true)
        Log.i(TAG, "Motor iniciado (modo=${AutoJumpConfig.mode.label})")
    }

    /** Detiene el bucle y libera el hilo. */
    @Synchronized
    fun stop() {
        if (!isRunning) return
        isRunning = false
        handler?.removeCallbacksAndMessages(null)
        thread?.quitSafely()
        thread = null
        handler = null
        onStateChanged?.invoke(false)
        Log.i(TAG, "Motor detenido")
    }
}
