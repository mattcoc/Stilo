package com.matteo.stilo.editor

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Righello appoggiato sullo schermo: attraversa tutta la vista e resta fermo mentre si scorre. Il centro
 * ([x], [y]) e [half], metà della larghezza, sono in pixel; [degrees] cresce in senso orario.
 */
class Ruler(var x: Float, var y: Float, val half: Float, degrees: Float = 0f) {
    var degrees = degrees
        private set

    /** Direzione presa come zero, per leggere l'angolo tra due rette. */
    var zero = 0f
        private set

    private val ca get() = cos(Math.toRadians(degrees.toDouble())).toFloat()
    private val sa get() = sin(Math.toRadians(degrees.toDouble())).toFloat()

    /** Posizione di un punto lungo il righello, a partire dal centro. */
    fun along(px: Float, py: Float) = (px - x) * ca + (py - y) * sa

    /** Distanza con segno dalla mezzeria. */
    fun across(px: Float, py: Float) = (py - y) * ca - (px - x) * sa

    fun point(along: Float, across: Float) = floatArrayOf(x + along * ca - across * sa, y + along * sa + across * ca)

    fun contains(px: Float, py: Float) = abs(across(px, py)) <= half

    fun onDial(px: Float, py: Float) = hypot(px - x, py - y) <= half * DIAL

    /** Il bordo (-[half] o [half]) a cui la penna è abbastanza vicina da seguirlo, o null. */
    fun edge(px: Float, py: Float, reach: Float): Float? {
        val d = across(px, py)
        return if (abs(abs(d) - half) > reach) null else if (d < 0) -half else half
    }

    /** Ruota a gradi interi, con uno scatto sui multipli di 15. Restituisce true quando scatta. */
    fun turnTo(value: Float): Boolean {
        val before = degrees
        val near = (value / 15f).roundToInt() * 15f
        degrees = (if (abs(value - near) < 1.6f) near else value.roundToInt().toFloat()).mod(360f)
        return degrees != before && degrees % 15f == 0f
    }

    /** L'angolo da mostrare, da 0 a 179 e in senso antiorario come su un goniometro. */
    val angle: Int get() = (zero - degrees).roundToInt().mod(180)

    /** Prende la direzione attuale come zero; se lo è già torna all'orizzontale. */
    fun resetZero() {
        zero = if (zero != 0f && angle == 0) 0f else degrees
    }

    companion object {
        /** Raggio del quadrante con l'angolo, in frazioni di [half]. */
        const val DIAL = 0.56f
    }
}
