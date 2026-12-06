package com.sixseven.charge

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Pantalla mínima: lectura en directo, ajustes del umbral, permisos y diagnóstico. */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var reader: PowerReader
    private val localEvaluator = ChargeEvaluator()
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var liveTitle: TextView
    private lateinit var liveBig: TextView
    private lateinit var liveDetail: TextView
    private lateinit var peakText: TextView
    private lateinit var diagText: TextView

    private val refresh = object : Runnable {
        override fun run() {
            updateLive()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        reader = PowerReader(this)
        setContentView(buildUi())
        if (prefs.serviceEnabled) ChargeMonitorService.start(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    private fun updateLive() {
        val fromService = ChargeMonitorService.lastState
        val state = if (ChargeMonitorService.running && fromService != null &&
            System.currentTimeMillis() - fromService.sample.timeMs < 6000
        ) {
            fromService
        } else {
            localEvaluator.update(reader.read(prefs.useSysfs), prefs.thresholdWatts, prefs.holdSeconds)
        }
        val lines = ChargeText.of(state, prefs.chargerWatts)
        liveTitle.text = lines.title
        liveBig.text = lines.big
        liveDetail.text = buildString {
            append(lines.detail)
            val s = state.sample
            if (s.volts != null && s.amps != null) {
                append(String.format(java.util.Locale.US, "\n%.2f V × %.2f A", s.volts, s.amps).replace('.', ','))
            }
            if (s.pluggedIn) append(" · ").append(s.plugLabel)
        }
        val peak = maxOf(state.peakWatts, prefs.lastPeakWatts.toDouble())
        peakText.text = if (peak > 0) {
            "Pico de la última carga: ${ChargeText.watts(peak)}"
        } else {
            "Pico de la última carga: todavía sin datos (enchufa el cargador)"
        }
    }

    // ---------- Interfaz ----------

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(40))
        }

        // Lectura en directo
        liveTitle = text("", 20f, bold = true)
        liveBig = text("", 40f, bold = true)
        liveDetail = text("", 14f)
        root.addView(liveTitle)
        root.addView(liveBig)
        root.addView(liveDetail)

        root.addView(header("Cómo leer el dato"))
        root.addView(
            text(
                "• La cifra es la potencia que entra en la BATERÍA (voltaje × corriente). " +
                    "Siempre sale menos que los 67 W del cargador, porque parte se pierde en calor " +
                    "dentro del móvil. Si tu móvil deja leer la entrada USB, se indica \"entrada USB\" " +
                    "y entonces sí es la potencia que entrega el cargador.\n\n" +
                    "• Los 67 W solo se alcanzan unos minutos: el móvil baja la potencia a medida que " +
                    "la batería se llena (sobre todo pasado el 50-60 %) o si se calienta. Que baje no " +
                    "significa que el cargador vaya mal.\n\n" +
                    "• \"⚡ Cargando a 67 W\" aparece cuando la medida se mantiene por encima del umbral " +
                    "durante unos segundos seguidos, es decir, cuando la carga va a tope. " +
                    "Truco: carga con la batería baja (<30 %) y pulsa \"Usar el pico como umbral\".",
                14f,
            ),
        )

        root.addView(header("Ajustes"))
        root.addView(Switch(this).apply {
            text = "Vigilar la carga en segundo plano (notificación fija)"
            isChecked = prefs.serviceEnabled
            setOnCheckedChangeListener { _, on ->
                prefs.serviceEnabled = on
                if (on) ChargeMonitorService.start(this@SettingsActivity) else ChargeMonitorService.stop(this@SettingsActivity)
            }
        })

        root.addView(slider("Umbral de \"a tope\"", 20, 80, prefs.thresholdWatts, " W") { prefs.thresholdWatts = it }
            .also { thresholdRow = it })
        root.addView(slider("Segundos seguidos por encima", 1, 10, prefs.holdSeconds, " s") { prefs.holdSeconds = it })
        root.addView(slider("Refrescar cada", 1, 5, prefs.pollSeconds, " s") { prefs.pollSeconds = it })
        root.addView(slider("Potencia del cargador (texto)", 10, 120, prefs.chargerWatts, " W") { prefs.chargerWatts = it })

        peakText = text("", 14f)
        root.addView(peakText)
        root.addView(button("Usar el pico como umbral (95 %)") {
            val peak = prefs.lastPeakWatts
            if (peak <= 0f) {
                toast("Primero enchufa el cargador un rato")
            } else {
                val v = (peak * 0.95f).toInt().coerceIn(20, 80)
                prefs.thresholdWatts = v
                thresholdRow?.setValue(v)
                toast("Umbral: $v W")
            }
        })

        root.addView(CheckBox(this).apply {
            text = "Intentar leer sensores avanzados del sistema (experimental)"
            isChecked = prefs.useSysfs
            setOnCheckedChangeListener { _, on -> prefs.useSysfs = on }
        })

        root.addView(header("Para que no se pare en segundo plano (MIUI / HyperOS)"))
        root.addView(
            text(
                "Xiaomi cierra apps en segundo plano con mucha facilidad. Activa: " +
                    "Ahorro de batería → \"Sin restricciones\" y \"Inicio automático\".",
                14f,
            ),
        )
        root.addView(button("Batería: sin restricciones") { requestIgnoreBatteryOptimizations() })
        root.addView(button("Inicio automático (Xiaomi)") { openAutostart() })
        root.addView(button("Ajustes de la app") { openAppDetails() })

        root.addView(header("Diagnóstico"))
        diagText = text("", 12f).apply { typeface = Typeface.MONOSPACE }
        root.addView(button("Ver qué sensores puede leer este móvil") {
            diagText.text = PowerReader.diagnostics()
        })
        root.addView(diagText)

        return ScrollView(this).apply { addView(root) }
    }

    private var thresholdRow: SliderRow? = null

    private inner class SliderRow(
        private val label: String,
        private val min: Int,
        private val suffix: String,
        val labelView: TextView,
        val bar: SeekBar,
    ) : LinearLayout(this@SettingsActivity) {
        fun setValue(v: Int) {
            bar.progress = v - min
            labelView.text = "$label: $v$suffix"
        }
    }

    private fun slider(label: String, min: Int, max: Int, value: Int, suffix: String, onChange: (Int) -> Unit): SliderRow {
        val tv = text("$label: $value$suffix", 15f)
        val bar = SeekBar(this).apply {
            this.max = max - min
            progress = (value - min).coerceIn(0, max - min)
        }
        val row = SliderRow(label, min, suffix, tv, bar).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
            addView(tv)
            addView(bar)
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                tv.text = "$label: ${p + min}$suffix"
                if (fromUser) onChange(p + min)
            }

            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        return row
    }

    private fun text(s: String, sizeSp: Float, bold: Boolean = false) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(2), 0, dp(2))
    }

    private fun header(s: String) = text(s, 17f, bold = true).apply { setPadding(0, dp(20), 0, dp(6)) }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ---------- Permisos y ajustes del sistema ----------

    private fun requestIgnoreBatteryOptimizations() {
        val pm = getSystemService(PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            toast("Ya está sin restricciones de batería")
            return
        }
        tryStart(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        )
    }

    private fun openAutostart() {
        tryStart(
            Intent().setComponent(
                ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
        )
    }

    private fun openAppDetails() {
        tryStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun tryStart(vararg intents: Intent) {
        for (i in intents) {
            try {
                startActivity(i)
                return
            } catch (_: Throwable) {
            }
        }
        toast("No se pudo abrir esa pantalla en este móvil")
    }
}
