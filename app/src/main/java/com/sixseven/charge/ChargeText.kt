package com.sixseven.charge

import java.util.Locale

/** Textos en español que comparten el widget, la notificación y la pantalla de ajustes. */
object ChargeText {
    data class Lines(val title: String, val big: String, val detail: String, val level: Level)

    enum class Level { OFF, CHARGING, FULL_POWER, UNKNOWN }

    fun watts(w: Double): String = String.format(Locale.US, "%.1f W", w).replace('.', ',')

    fun of(state: ChargeState, chargerWatts: Int): Lines {
        val s = state.sample
        val pct = if (s.batteryPct >= 0) "${s.batteryPct} %" else "—"
        val temp = s.tempC?.let { String.format(Locale.US, " · %.0f °C", it) } ?: ""

        if (!s.pluggedIn) {
            return Lines("Desconectado", pct, "Batería$temp", Level.OFF)
        }
        val w = state.smoothWatts
        if (w == null) {
            return Lines(
                "🔌 Cargando ($pct)",
                "— W",
                "Este móvil no informa de la corriente",
                Level.UNKNOWN,
            )
        }
        val detail = "Medido en ${s.source.label} · $pct$temp"
        return if (state.atFullPower) {
            Lines("⚡ Cargando a $chargerWatts W", watts(w), detail, Level.FULL_POWER)
        } else {
            Lines("🔌 Cargando (${w.toInt()} W)", watts(w), detail, Level.CHARGING)
        }
    }
}
