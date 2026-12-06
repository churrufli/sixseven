package com.sixseven.charge

/** Tipo de carga detectado a partir de los vatios medidos. */
enum class ChargeMode { OFF, UNKNOWN, SLOW, W33, W67 }

/** Lo que se pinta en el widget y la notificación. */
data class ChargeState(
    val sample: PowerSample,
    /** Media de las últimas lecturas, para que la cifra no baile tanto. */
    val smoothWatts: Double?,
    /** Tipo de carga, ya estabilizado (no cambia hasta que se mantiene unos segundos). */
    val mode: ChargeMode,
    /** Máximo de esta carga. */
    val peakWatts: Double,
    /** Lo que dice el sistema de Xiaomi sobre la conexión (null si no lo da). */
    val xiaomi: XiaomiInfo? = null,
)

/**
 * Clasifica la carga en lenta / 33 W / 67 W.
 *
 * Android mide la potencia que entra en la BATERÍA, que es menor que la del cargador
 * (se pierde algo en calor), así que los cortes están por debajo de 33 y 67:
 *  - 38 W o más  -> carga de 67 W  (un cargador de 33 W no llega ahí)
 *  - 18 a 38 W   -> carga de 33 W
 *  - menos de 18 -> carga lenta
 * El tipo mostrado solo cambia cuando el nuevo se mantiene [HOLD_MS] seguidos (sin parpadeos).
 */
class ChargeEvaluator {
    private val recent = ArrayDeque<Double>()
    private var shown = ChargeMode.UNKNOWN
    private var candidate: ChargeMode? = null
    private var candidateSince = 0L
    private var peak = 0.0

    fun reset() {
        recent.clear()
        shown = ChargeMode.UNKNOWN
        candidate = null
        peak = 0.0
    }

    fun update(s: PowerSample, xiaomi: XiaomiInfo? = null): ChargeState {
        if (!s.pluggedIn) {
            reset()
            return ChargeState(s, null, ChargeMode.OFF, 0.0)
        }
        val w = s.watts ?: return ChargeState(s, null, ChargeMode.UNKNOWN, peak, xiaomi)

        recent.addLast(w)
        while (recent.size > SMOOTH_SAMPLES) recent.removeFirst()
        val smooth = recent.average()
        if (smooth > peak) peak = smooth

        val now = classify(smooth)
        when {
            shown == ChargeMode.UNKNOWN -> shown = now // primera lectura: mostrar ya
            now == shown -> candidate = null
            now != candidate -> {
                candidate = now
                candidateSince = s.timeMs
            }
            s.timeMs - candidateSince >= HOLD_MS -> {
                shown = now
                candidate = null
            }
        }
        return ChargeState(s, smooth, shown, peak, xiaomi)
    }

    companion object {
        const val W67_MIN = 38.0
        const val W33_MIN = 18.0
        private const val SMOOTH_SAMPLES = 3
        private const val HOLD_MS = 3000L

        fun classify(w: Double): ChargeMode = when {
            w >= W67_MIN -> ChargeMode.W67
            w >= W33_MIN -> ChargeMode.W33
            else -> ChargeMode.SLOW
        }
    }
}
