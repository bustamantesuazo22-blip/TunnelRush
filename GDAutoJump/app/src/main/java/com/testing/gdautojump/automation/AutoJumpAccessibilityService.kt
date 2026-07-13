package com.testing.gdautojump.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * Servicio de accesibilidad: canal de gestos Y anfitrión del motor.
 *
 * - No inspecciona contenido de otras apps (canRetrieveWindowContent="false").
 * - Aloja la instancia de [AutoJumpEngine] y la arranca/detiene según
 *   [AutoJumpConfig.enabled], de modo que el auto-jump funciona con solo
 *   activar el interruptor en la MainActivity (el overlay es opcional).
 */
class AutoJumpAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "AutoJumpA11y"

        /** Instancia viva del servicio; null si el usuario no lo ha activado. */
        @Volatile
        var instance: AutoJumpAccessibilityService? = null
            private set

        val isEnabled: Boolean get() = instance != null
    }

    private var engine: AutoJumpEngine? = null
    private val configListener: () -> Unit = { syncEngineWithConfig() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        TapController.init(this)
        AutoJumpConfig.init(this)
        engine = AutoJumpEngine()
        AutoJumpConfig.addListener(configListener)
        syncEngineWithConfig()
        Log.i(TAG, "Servicio de accesibilidad conectado")
    }

    override fun onDestroy() {
        AutoJumpConfig.removeListener(configListener)
        engine?.stop()
        engine = null
        instance = null
        super.onDestroy()
    }

    /** Arranca o detiene el motor según el interruptor global. */
    private fun syncEngineWithConfig() {
        val e = engine ?: return
        if (AutoJumpConfig.enabled) e.start() else e.stop()
    }

    override fun onInterrupt() { /* Sin feedback que interrumpir */ }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // No se procesan eventos: el servicio solo inyecta gestos.
    }

    /**
     * Inyecta una pulsación en ([x], [y]) con la duración indicada.
     *
     * @param durationMs duración del contacto: ~60 ms simula un tap,
     *                   valores mayores simulan un hold (ship/wave).
     * @param onFinished callback opcional al completarse el gesto.
     */
    fun dispatchTap(x: Float, y: Float, durationMs: Long, onFinished: (() -> Unit)? = null) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs.coerceAtLeast(1))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        val ok = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) {
                onFinished?.invoke()
            }

            override fun onCancelled(g: GestureDescription?) {
                Log.w(TAG, "Gesto cancelado por el sistema")
                onFinished?.invoke()
            }
        }, null)

        if (!ok) Log.w(TAG, "dispatchGesture rechazado")
    }
}
