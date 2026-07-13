package com.testing.gdautojump.automation

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import com.testing.gdautojump.detection.ColorDetectionEngine
import com.testing.gdautojump.detection.ScreenCaptureService

/**
 * Motor central del auto-jump.
 *
 * Funciona en dos modos que se combinan automáticamente:
 *
 *  1. MODO DETECCIÓN (preferido): si el servicio de captura de pantalla
 *     está activo, el motor sondea [ColorDetectionEngine] a ~30 Hz y
 *     dispara una pulsación cuando se detecta un obstáculo en la zona
 *     de análisis, respetando el cooldown del vehículo actual.
 *
 *  2. MODO RÍTMICO (fallback): sin captura de pantalla, el motor pulsa
 *     a intervalos regulares definidos por el perfil del vehículo
 *     ([GameMode.baseIntervalMs]), útil para secciones con ritmo constante.
 *
 * Para vehículos holdBased (ship/wave) la pulsación es un hold largo que
 * produce un vuelo oscilante; para el resto es un tap corto.
 */
class AutoJumpEngine {

    companion object {
        private const val TAG = "AutoJumpEngine"
        private const val DETECTION_POLL_MS = 33L // ~30 fps de sondeo
    }

    @Volatile var mode: GameMode = GameMode.CUBE
    @Volatile var isRunning = false
        private set

    /** Callback para que la UI del overlay refleje el estado. */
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
                // Salto reactivo: obstáculo detectado + cooldown cumplido
                ColorDetectionEngine.obstacleAhead &&
                        now - lastActionAt >= mode.detectionCooldownMs
            } else {
                // Salto rítmico: intervalo fijo del perfil
                now - lastActionAt >= mode.baseIntervalMs
            }

            if (shouldTap && !tapInFlight) {
                tapInFlight = true
                lastActionAt = now
                val ok = TapController.tap(mode.tapDurationMs) { tapInFlight = false }
                if (!ok) {
                    tapInFlight = false
                    Log.w(TAG, "Tap fallido: ¿servicio de accesibilidad activo?")
                }
            }

            // El sondeo fino solo es necesario en modo detección
            h.postDelayed(this, if (detectionActive) DETECTION_POLL_MS else 15L)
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
        Log.i(TAG, "Motor iniciado (modo=${mode.label})")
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

    /** Cambia al siguiente vehículo y devuelve el nuevo modo. */
    fun cycleMode(): GameMode {
        mode = mode.next()
        Log.i(TAG, "Modo cambiado a ${mode.label}")
        return mode
    }
}
