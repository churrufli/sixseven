package com.sixseven.charge

import android.content.Context
import android.content.SharedPreferences

/** Ajustes del usuario, guardados en SharedPreferences. */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("sixseven", Context.MODE_PRIVATE)

    /** Potencia nominal del cargador (solo para el texto "Cargando a 67 W"). */
    var chargerWatts: Int
        get() = sp.getInt(KEY_CHARGER_W, 67)
        set(v) = sp.edit().putInt(KEY_CHARGER_W, v).apply()

    /** A partir de cuántos vatios medidos consideramos que va "a tope". */
    var thresholdWatts: Int
        get() = sp.getInt(KEY_THRESHOLD_W, 50)
        set(v) = sp.edit().putInt(KEY_THRESHOLD_W, v).apply()

    /** Segundos seguidos por encima del umbral para mostrar "a tope". */
    var holdSeconds: Int
        get() = sp.getInt(KEY_HOLD_S, 3)
        set(v) = sp.edit().putInt(KEY_HOLD_S, v).apply()

    /** Cada cuántos segundos se refresca la lectura mientras carga. */
    var pollSeconds: Int
        get() = sp.getInt(KEY_POLL_S, 1)
        set(v) = sp.edit().putInt(KEY_POLL_S, v).apply()

    /** Intentar leer los nodos /sys/class/power_supply (experimental). */
    var useSysfs: Boolean
        get() = sp.getBoolean(KEY_SYSFS, true)
        set(v) = sp.edit().putBoolean(KEY_SYSFS, v).apply()

    /** El usuario quiere el servicio en segundo plano activo. */
    var serviceEnabled: Boolean
        get() = sp.getBoolean(KEY_SERVICE, true)
        set(v) = sp.edit().putBoolean(KEY_SERVICE, v).apply()

    /** Pico máximo visto en la última carga (para calibrar el umbral). */
    var lastPeakWatts: Float
        get() = sp.getFloat(KEY_PEAK, 0f)
        set(v) = sp.edit().putFloat(KEY_PEAK, v).apply()

    private companion object {
        const val KEY_CHARGER_W = "charger_w"
        const val KEY_THRESHOLD_W = "threshold_w"
        const val KEY_HOLD_S = "hold_s"
        const val KEY_POLL_S = "poll_s"
        const val KEY_SYSFS = "use_sysfs"
        const val KEY_SERVICE = "service_enabled"
        const val KEY_PEAK = "last_peak_w"
    }
}
