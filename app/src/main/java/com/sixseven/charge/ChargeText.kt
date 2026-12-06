package com.sixseven.charge

import java.util.Locale

/** Textos en español que comparten el widget, la notificación y la pantalla principal. */
object ChargeText {
    data class Lines(val title: String, val big: String, val detail: String, val level: Level)

    enum class Level { OFF, SLOW, MEDIUM, FAST, UNKNOWN }

    /** Por encima de este % el móvil siempre carga despacio, sea cual sea el cargador. */
    const val HIGH_BATTERY_PCT = 80

    fun watts(w: Double): String = String.format(Locale.US, "%.0f W", w)

    fun of(state: ChargeState): Lines {
        val s = state.sample
        val pct = if (s.batteryPct >= 0) "${s.batteryPct} %" else "—"

        if (!s.pluggedIn) return Lines("Desconectado", pct, "Enchufa el cargador", Level.OFF)

        xiaomiLines(state, pct)?.let { return it }

        val w = state.smoothWatts
            ?: return Lines("🔌 Cargando", pct, "Este móvil no dice cuántos vatios entran", Level.UNKNOWN)

        val entering = "Entran ${watts(w)} · batería $pct"
        if (state.mode != ChargeMode.W67 && s.batteryPct >= HIGH_BATTERY_PCT) {
            return Lines(
                "🔋 Batería casi llena",
                watts(w),
                "Ya carga lento a propósito. Prueba con menos del 50 %",
                Level.SLOW,
            )
        }
        return when (state.mode) {
            ChargeMode.W67 -> Lines("⚡ Carga a 67 W", watts(w), entering, Level.FAST)
            ChargeMode.W33 -> Lines("🔌 Carga a 33 W", watts(w), entering, Level.MEDIUM)
            else -> Lines("🐢 Carga lenta", watts(w), entering, Level.SLOW)
        }
    }

    /** Si Xiaomi dice la potencia negociada, eso manda: es justo "¿la conexión es de 67 W?". */
    private fun xiaomiLines(state: ChargeState, pct: String): Lines? {
        val xi = state.xiaomi ?: return null
        val w = state.smoothWatts
        val big = w?.let { watts(it) } ?: pct
        val detail = if (w != null) "Entran ${watts(w)} ahora · batería $pct" else "Batería $pct"
        xi.powerMaxW?.let { p ->
            return if (p >= 67) {
                Lines("⚡ Conexión 67 W: SÍ", big, detail, Level.FAST)
            } else {
                Lines("❌ Conexión 67 W: NO ($p W)", big, detail, if (p >= 30) Level.MEDIUM else Level.SLOW)
            }
        }
        val t = xi.quickType ?: return null
        return when {
            t >= 2 -> Lines("⚡ Carga turbo", big, detail, Level.FAST)
            t == 1 -> Lines("❌ Conexión 67 W: NO (rápida normal)", big, detail, Level.MEDIUM)
            else -> Lines("❌ Conexión 67 W: NO (carga normal)", big, detail, Level.SLOW)
        }
    }
}
