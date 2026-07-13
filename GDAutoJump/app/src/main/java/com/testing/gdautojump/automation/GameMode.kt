package com.testing.gdautojump.automation

/**
 * Perfiles de timing por vehículo de Geometry Dash.
 *
 * Cada modo define cómo debe pulsarse la pantalla:
 *  - [tapDurationMs]: duración de la pulsación (tap corto vs. hold).
 *  - [baseIntervalMs]: intervalo base entre pulsaciones en modo rítmico
 *    (aprox. sincronizado con el tempo típico de ~130-160 BPM del juego).
 *  - [holdBased]: true para vehículos que se controlan manteniendo pulsado
 *    (ship, wave) en lugar de taps discretos.
 *  - [detectionCooldownMs]: tiempo mínimo entre saltos disparados por la
 *    detección de color, para evitar dobles saltos por el mismo obstáculo.
 */
enum class GameMode(
    val label: String,
    val tapDurationMs: Long,
    val baseIntervalMs: Long,
    val holdBased: Boolean,
    val detectionCooldownMs: Long
) {
    CUBE("Cube", 60, 440, false, 300),
    SHIP("Ship", 240, 520, true, 250),
    BALL("Ball", 60, 380, false, 280),
    UFO("UFO", 60, 350, false, 250),
    WAVE("Wave", 190, 380, true, 200),
    ROBOT("Robot", 160, 460, false, 300),
    SPIDER("Spider", 60, 410, false, 300);

    /** Siguiente modo en la lista (para el botón que cicla vehículos). */
    fun next(): GameMode = entries[(ordinal + 1) % entries.size]
}
