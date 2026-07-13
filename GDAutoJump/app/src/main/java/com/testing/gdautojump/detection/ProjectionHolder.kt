package com.testing.gdautojump.detection

import android.content.Intent

/**
 * Almacén temporal del resultado del diálogo de MediaProjection.
 *
 * MainActivity guarda aquí el (resultCode, data) concedido por el usuario
 * y ScreenCaptureService lo consume al arrancar. En Android 14+ el token
 * es de un solo uso: tras consumirse hay que volver a solicitarlo.
 */
object ProjectionHolder {
    var resultCode: Int = 0
    var data: Intent? = null

    val isAvailable: Boolean get() = data != null

    fun consume(): Pair<Int, Intent>? {
        val d = data ?: return null
        val code = resultCode
        data = null
        return code to d
    }
}
