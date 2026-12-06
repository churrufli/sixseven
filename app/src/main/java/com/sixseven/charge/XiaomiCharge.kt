package com.sixseven.charge

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build

/**
 * Lo que el sistema de Xiaomi (MIUI / HyperOS) dice de la conexión del cargador.
 * Es el mismo dato que usa la animación de "67 W" al enchufar.
 */
data class XiaomiInfo(
    /** Potencia negociada entre cargador y móvil (p. ej. 33, 67), o null si no viene. */
    val powerMaxW: Int?,
    /** 0 normal, 1 rápida, 2 turbo, 3 súper (HyperCharge), 4+ ultra. */
    val quickType: Int?,
    /** Todos los datos del aviso, para diagnóstico. */
    val raw: String,
)

/**
 * Lee el aviso "pegajoso" (sticky broadcast) ACTION_QUICK_CHARGE_TYPE de Xiaomi.
 * No es una API oficial de Android: en móviles que no son Xiaomi no existe y devuelve null.
 */
object XiaomiCharge {
    const val ACTION = "miui.intent.action.ACTION_QUICK_CHARGE_TYPE"
    private const val EXTRA_POWER_MAX = "miui.intent.extra.POWER_MAX"
    private const val EXTRA_TYPE = "miui.intent.extra.quick_charge_type"

    fun read(context: Context): XiaomiInfo? {
        val intent = try {
            val f = IntentFilter(ACTION)
            if (Build.VERSION.SDK_INT >= 33) {
                context.applicationContext.registerReceiver(null, f, Context.RECEIVER_EXPORTED)
            } else {
                context.applicationContext.registerReceiver(null, f)
            }
        } catch (_: Throwable) {
            null
        } ?: return null
        return parse(intent)
    }

    fun parse(intent: Intent): XiaomiInfo? {
        val extras = intent.extras ?: return null
        val raw = extras.keySet().sorted().joinToString(", ") { k ->
            @Suppress("DEPRECATION")
            "${k.substringAfterLast('.')}=${extras.get(k)}"
        }
        @Suppress("DEPRECATION")
        val power = toInt(extras.get(EXTRA_POWER_MAX))
        @Suppress("DEPRECATION")
        val type = toInt(extras.get(EXTRA_TYPE))
        if (power == null && type == null) return XiaomiInfo(null, null, raw)
        return XiaomiInfo(power?.takeIf { it > 0 }, type, raw)
    }

    /** Acepta 67, 67L, "67", "67W", "67.0"... */
    private fun toInt(v: Any?): Int? = when (v) {
        null -> null
        is Number -> v.toInt()
        else -> Regex("""\d+""").find(v.toString())?.value?.toIntOrNull()
    }
}
