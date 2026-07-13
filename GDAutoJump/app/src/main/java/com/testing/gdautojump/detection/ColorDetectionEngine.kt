package com.testing.gdautojump.detection

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs

/**
 * Análisis de color de la zona de juego.
 *
 * Estrategia (ligera, sin ML): en Geometry Dash el jugador avanza a X
 * fija (~28 % del ancho) mientras el nivel se desplaza. Se muestrea una
 * columna vertical de píxeles "por delante" del jugador (~38 % del
 * ancho) a la altura de la franja de suelo/obstáculos.
 *
 * El fondo del juego es un degradado suave; los obstáculos (pinchos,
 * bloques) son notablemente más oscuros o de color plano distinto.
 * Se mantiene una media móvil del color de fondo y se marca "obstáculo"
 * cuando suficientes píxeles de la columna se alejan de esa media.
 *
 * Los bitmaps llegan a escala reducida desde [ScreenCaptureService],
 * por lo que el coste por frame es de unos cientos de comparaciones.
 */
object ColorDetectionEngine {

    // ------- Zona de análisis (fracciones de la pantalla reducida) -------
    /** Columna de muestreo: por delante de la X del jugador. */
    private const val SAMPLE_X_FRACTION = 0.38f
    /** Franja vertical donde suelen aparecer los obstáculos a ras de suelo. */
    private const val BAND_TOP_FRACTION = 0.55f
    private const val BAND_BOTTOM_FRACTION = 0.80f

    // ------- Umbrales de decisión -------
    /** Distancia RGB (0-765) a partir de la cual un píxel se considera "raro". */
    private const val COLOR_DISTANCE_THRESHOLD = 150
    /** Fracción de píxeles raros en la columna para declarar obstáculo. */
    private const val OBSTACLE_PIXEL_RATIO = 0.22f
    /** Peso de la media móvil del fondo (más alto = se adapta más lento). */
    private const val BACKGROUND_SMOOTHING = 0.92f

    /** Resultado publicado para el motor: ¿hay obstáculo delante? */
    @Volatile
    var obstacleAhead: Boolean = false
        private set

    // Media móvil del color de fondo (RGB por separado)
    private var bgR = -1f
    private var bgG = -1f
    private var bgB = -1f

    /** Reinicia la referencia de fondo (al empezar/parar la captura). */
    fun reset() {
        bgR = -1f; bgG = -1f; bgB = -1f
        obstacleAhead = false
    }

    /**
     * Analiza un frame reducido de la pantalla.
     * Llamado desde el hilo de captura; debe ser rápido y sin asignaciones
     * grandes por frame.
     */
    fun analyze(frame: Bitmap) {
        val w = frame.width
        val h = frame.height
        if (w < 8 || h < 8) return

        val x = (w * SAMPLE_X_FRACTION).toInt().coerceIn(0, w - 1)
        val yTop = (h * BAND_TOP_FRACTION).toInt().coerceIn(0, h - 2)
        val yBottom = (h * BAND_BOTTOM_FRACTION).toInt().coerceIn(yTop + 1, h - 1)

        var sumR = 0; var sumG = 0; var sumB = 0
        var outliers = 0
        val count = yBottom - yTop

        // Primera pasada barata: acumular y contar píxeles alejados del fondo
        for (y in yTop until yBottom) {
            val c = frame.getPixel(x, y)
            val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
            sumR += r; sumG += g; sumB += b

            if (bgR >= 0) {
                val dist = abs(r - bgR) + abs(g - bgG) + abs(b - bgB)
                if (dist > COLOR_DISTANCE_THRESHOLD) outliers++
            }
        }

        val avgR = sumR.toFloat() / count
        val avgG = sumG.toFloat() / count
        val avgB = sumB.toFloat() / count

        if (bgR < 0) {
            // Primer frame: inicializar la referencia de fondo
            bgR = avgR; bgG = avgG; bgB = avgB
            obstacleAhead = false
            return
        }

        val ratio = outliers.toFloat() / count
        obstacleAhead = ratio >= OBSTACLE_PIXEL_RATIO

        // Solo actualizar la referencia cuando la columna parece "limpia";
        // así los obstáculos no contaminan la media del fondo.
        if (!obstacleAhead) {
            bgR = bgR * BACKGROUND_SMOOTHING + avgR * (1 - BACKGROUND_SMOOTHING)
            bgG = bgG * BACKGROUND_SMOOTHING + avgG * (1 - BACKGROUND_SMOOTHING)
            bgB = bgB * BACKGROUND_SMOOTHING + avgB * (1 - BACKGROUND_SMOOTHING)
        }
    }
}
