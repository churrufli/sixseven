package com.sixseven.charge

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.io.File
import kotlin.math.abs

/** De dónde sale la cifra de vatios. */
enum class PowerSource(val label: String) {
    /** Voltaje y corriente del puerto USB (lado cargador). Solo algunos móviles lo permiten. */
    USB_INPUT("entrada USB"),
    /** Voltaje y corriente de la batería leídos de /sys. */
    BATTERY_SYSFS("batería (sysfs)"),
    /** Voltaje y corriente de la batería con la API estándar de Android. */
    BATTERY_API("batería"),
    /** El móvil no informa de la corriente. */
    NONE("sin datos"),
}

data class PowerSample(
    val pluggedIn: Boolean,
    val plugLabel: String,
    val batteryPct: Int,
    val tempC: Double?,
    val volts: Double?,
    val amps: Double?,
    val watts: Double?,
    val source: PowerSource,
    val timeMs: Long,
)

/**
 * Lee la potencia de carga.
 *
 * 1. Si está activado, intenta los nodos sysfs de la entrada USB (potencia que entrega el cargador).
 * 2. Si no, calcula V × I de la batería: es la potencia que ENTRA en la batería, que siempre es
 *    menor que la que da el cargador (pérdidas en el convertidor y calor).
 */
class PowerReader(context: Context) {
    private val ctx = context.applicationContext
    private val bm = ctx.getSystemService(BatteryManager::class.java)

    /** Par de nodos USB (voltaje, corriente) que funcionó en esta sesión de carga. */
    private var usbNodes: Pair<File, File>? = null
    private var usbProbed = false

    /** Olvidar los nodos detectados (al enchufar de nuevo). */
    fun resetProbe() {
        usbNodes = null
        usbProbed = false
    }

    fun read(useSysfs: Boolean): PowerSample {
        val now = System.currentTimeMillis()
        val bat: Intent? = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = bat?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val level = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bat?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val tempRaw = bat?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val tempC = if (tempRaw == Int.MIN_VALUE) null else tempRaw / 10.0
        val apiMv = bat?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0

        val plugLabel = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "cargador"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB de ordenador"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "inalámbrica"
            0 -> "desconectado"
            else -> "conectado"
        }

        if (plugged == 0) {
            return PowerSample(false, plugLabel, pct, tempC, null, null, null, PowerSource.NONE, now)
        }

        // 1) Entrada USB por sysfs (experimental, depende del fabricante y de SELinux).
        if (useSysfs) {
            readUsbInput()?.let { (v, a) ->
                return PowerSample(true, plugLabel, pct, tempC, v, a, v * a, PowerSource.USB_INPUT, now)
            }
        }

        // 2) Batería: corriente.
        var source = PowerSource.BATTERY_API
        var currentUa: Long? = null
        val apiUa = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        if (apiUa != null && apiUa != Int.MIN_VALUE && apiUa != 0) {
            currentUa = apiUa.toLong()
        } else if (useSysfs) {
            currentUa = readLong(BATTERY_CURRENT)
            if (currentUa != null) source = PowerSource.BATTERY_SYSFS
        }

        // Voltaje de batería: sysfs (µV, más preciso) o el del intent (mV).
        val volts = (if (useSysfs) readLong(BATTERY_VOLTAGE)?.let { normVolts(it) } else null)
            ?: if (apiMv > 0) normVolts(apiMv.toLong()) else null

        val amps = currentUa?.let { normAmps(it) }
        if (volts == null || amps == null || amps < 0.01) {
            return PowerSample(true, plugLabel, pct, tempC, volts, amps, null, PowerSource.NONE, now)
        }
        return PowerSample(true, plugLabel, pct, tempC, volts, amps, volts * amps, source, now)
    }

    /** Devuelve (voltios, amperios) de la entrada USB o null si no hay nodos legibles y plausibles. */
    private fun readUsbInput(): Pair<Double, Double>? {
        if (!usbProbed) {
            usbProbed = true
            usbNodes = probeUsbNodes()
        }
        val (vf, af) = usbNodes ?: return null
        val v = readLong(vf)?.let { normVolts(it) } ?: return null
        val a = readLong(af)?.let { normAmps(it) } ?: return null
        if (v !in 3.0..25.0 || a !in 0.02..12.0) return null
        return v to a
    }

    private fun probeUsbNodes(): Pair<File, File>? {
        for (dir in USB_DIRS) {
            val d = File(POWER_SUPPLY, dir)
            val v = VOLTAGE_FILES.map { File(d, it) }.firstOrNull { f ->
                readLong(f)?.let { normVolts(it) in 3.0..25.0 } == true
            } ?: continue
            val a = CURRENT_FILES.map { File(d, it) }.firstOrNull { f ->
                readLong(f)?.let { normAmps(it) in 0.02..12.0 } == true
            } ?: continue
            return v to a
        }
        return null
    }

    companion object {
        const val POWER_SUPPLY = "/sys/class/power_supply"
        private val BATTERY_CURRENT = File("$POWER_SUPPLY/battery/current_now")
        private val BATTERY_VOLTAGE = File("$POWER_SUPPLY/battery/voltage_now")

        /** Carpetas típicas de la entrada de carga (Qualcomm, MediaTek, Xiaomi). */
        private val USB_DIRS = listOf("usb", "charger", "mtk-master-charger", "mtk_charger_type", "ac", "main", "pc_port")
        private val VOLTAGE_FILES = listOf("input_voltage_now", "voltage_now")
        private val CURRENT_FILES = listOf("input_current_now", "current_now")

        /** Ficheros que se muestran en el diagnóstico. */
        val DIAG_FILES = listOf(
            "voltage_now", "current_now", "input_voltage_now", "input_current_now",
            "power_now", "current_max", "input_current_limit", "constant_charge_current", "type",
        )

        fun readLong(f: File): Long? = try {
            f.readText().trim().toLongOrNull()
        } catch (_: Throwable) {
            null // sin permiso (SELinux) o no existe
        }

        /** Acepta µV, mV o V y devuelve voltios. */
        fun normVolts(raw: Long): Double {
            val x = abs(raw).toDouble()
            return when {
                x >= 100_000 -> x / 1_000_000.0 // µV
                x >= 100 -> x / 1_000.0         // mV
                else -> x                       // V
            }
        }

        /**
         * Acepta µA o mA y devuelve amperios (valor absoluto: según el fabricante,
         * la corriente de carga sale positiva o negativa).
         */
        fun normAmps(raw: Long): Double {
            val x = abs(raw).toDouble()
            return if (x >= 25_000) x / 1_000_000.0 else x / 1_000.0
        }

        /** Texto con todos los nodos power_supply que la app puede leer. */
        fun diagnostics(): String {
            val sb = StringBuilder()
            val dirs = try {
                File(POWER_SUPPLY).listFiles()?.sortedBy { it.name }
            } catch (_: Throwable) {
                null
            }
            if (dirs.isNullOrEmpty()) {
                return "No se puede listar $POWER_SUPPLY (el sistema lo bloquea).\n" +
                    "Se usará la API estándar de Android (batería)."
            }
            for (d in dirs) {
                sb.append("▸ ").append(d.name).append('\n')
                for (name in DIAG_FILES) {
                    val f = File(d, name)
                    if (!f.exists()) continue
                    val txt = try {
                        f.readText().trim()
                    } catch (_: Throwable) {
                        "sin permiso"
                    }
                    sb.append("   ").append(name).append(" = ").append(txt).append('\n')
                }
            }
            return sb.toString()
        }
    }
}
