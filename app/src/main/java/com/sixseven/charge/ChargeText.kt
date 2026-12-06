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
}
