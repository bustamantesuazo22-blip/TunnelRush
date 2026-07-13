package com.testing.gdautojump.automation

import android.content.Context
import android.graphics.Point
import android.view.WindowManager

/**
 * Fachada sobre el servicio de accesibilidad: calcula el punto de
 * pulsación en pantalla y delega la inyección del gesto.
 *
 * El punto de tap se sitúa en la zona derecha-inferior de la pantalla
 * (lejos del panel flotante, que vive en el borde izquierdo) para que
 * el gesto inyectado llegue al juego y no al overlay.
 */
object TapController {

    /** Posición relativa del punto de pulsación (fracción del ancho/alto). */
    private const val TAP_X_FRACTION = 0.80f
    private const val TAP_Y_FRACTION = 0.72f

    @Volatile private var screenW = 0
    @Volatile private var screenH = 0

    /** Debe llamarse al iniciar el overlay para conocer el tamaño real. */
    fun init(context: Context) {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val size = Point()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealSize(size)
        screenW = size.x
        screenH = size.y
    }

    val isReady: Boolean
        get() = AutoJumpAccessibilityService.isEnabled && screenW > 0

    /**
     * Ejecuta una pulsación con la duración dada.
     * Devuelve false si el servicio de accesibilidad no está activo.
     */
    fun tap(durationMs: Long, onFinished: (() -> Unit)? = null): Boolean {
        val service = AutoJumpAccessibilityService.instance ?: return false
        if (screenW == 0) return false
        service.dispatchTap(
            x = screenW * TAP_X_FRACTION,
            y = screenH * TAP_Y_FRACTION,
            durationMs = durationMs,
            onFinished = onFinished
        )
        return true
    }
}
