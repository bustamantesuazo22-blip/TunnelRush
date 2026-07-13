package com.testing.gdautojump.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * Servicio de accesibilidad que actúa como "canal de gestos".
 *
 * No inspecciona el contenido de otras aplicaciones
 * (canRetrieveWindowContent="false" en la configuración XML); su única
 * función es exponer [dispatchTap] para que el motor de automatización
 * pueda inyectar pulsaciones sobre la zona de juego.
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

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "Servicio de accesibilidad conectado")
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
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
