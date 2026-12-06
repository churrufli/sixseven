package com.sixseven.charge

/** Lo que se pinta en el widget y la notificación. */
data class ChargeState(
    val sample: PowerSample,
    /** Media de las últimas lecturas, para que la cifra no baile tanto. */
    val smoothWatts: Double?,
    /** true = lleva [holdSeconds] seguidos por encima del umbral. */
    val atFullPower: Boolean,
    /** Pico de esta carga. */
    val peakWatts: Double,
)

/**
 * Decide si la carga va "a tope" sin parpadeos:
 *  - Entra en "a tope" cuando la potencia se mantiene >= umbral durante N segundos seguidos.
 *  - Sale cuando se mantiene por debajo de (umbral - margen) durante N segundos seguidos.
 *  - Entre medias (zona de margen) conserva el estado anterior.
 */
class ChargeEvaluator {
    private val recent = ArrayDeque<Double>()
    private var aboveSince: Long? = null
    private var belowSince: Long? = null
    private var high = false
    private var peak = 0.0

    fun reset() {
        recent.clear()
        aboveSince = null
        belowSince = null
        high = false
        peak = 0.0
    }

    fun update(s: PowerSample, thresholdW: Int, holdSeconds: Int): ChargeState {
        if (!s.pluggedIn) {
            reset()
            return ChargeState(s, null, false, 0.0)
        }
        val w = s.watts ?: return ChargeState(s, null, false, peak)

        recent.addLast(w)
        while (recent.size > SMOOTH_SAMPLES) recent.removeFirst()
        val smooth = recent.average()
        if (smooth > peak) peak = smooth

        val now = s.timeMs
        val holdMs = holdSeconds * 1000L
        val thr = thresholdW.toDouble()
        when {
            w >= thr -> {
                belowSince = null
                val since = aboveSince ?: now.also { aboveSince = it }
                if (!high && now - since >= holdMs) high = true
            }
            w < thr - HYSTERESIS_W -> {
                aboveSince = null
                val since = belowSince ?: now.also { belowSince = it }
                if (high && now - since >= holdMs) high = false
            }
            else -> {
                // Zona de margen: se mantiene el estado y se reinicia el contador contrario.
                if (high) belowSince = null else aboveSince = null
            }
        }
        return ChargeState(s, smooth, high, peak)
    }

    private companion object {
        const val SMOOTH_SAMPLES = 3
        const val HYSTERESIS_W = 2.0
    }
}
