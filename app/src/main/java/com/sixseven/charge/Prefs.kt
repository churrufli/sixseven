package com.sixseven.charge

import android.content.Context
import android.content.SharedPreferences

/** Lo poco que se guarda. */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("sixseven", Context.MODE_PRIVATE)

    /** Servicio en segundo plano activo (siempre sí; se deja por si se quiere apagar). */
    var serviceEnabled: Boolean
        get() = sp.getBoolean("service_enabled", true)
        set(v) = sp.edit().putBoolean("service_enabled", v).apply()

    /** Máximo de la última carga. */
    var lastPeakWatts: Float
        get() = sp.getFloat("last_peak_w", 0f)
        set(v) = sp.edit().putFloat("last_peak_w", v).apply()
}
