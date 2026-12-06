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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Pantalla única: qué tipo de carga hay ahora y cómo evitar que Xiaomi pare la app. */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var reader: PowerReader
    private val localEvaluator = ChargeEvaluator()
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var liveTitle: TextView
    private lateinit var liveBig: TextView
    private lateinit var liveDetail: TextView
    private lateinit var peakText: TextView
    private lateinit var xiaomiText: TextView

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
            val sample = reader.read(true)
            localEvaluator.update(sample, if (sample.pluggedIn) XiaomiCharge.read(this) else null)
        }
        val lines = ChargeText.of(state)
        liveTitle.text = lines.title
        liveBig.text = lines.big
        liveDetail.text = lines.detail
        xiaomiText.text = when {
            !state.sample.pluggedIn -> ""
            state.xiaomi?.powerMaxW != null || state.xiaomi?.quickType != null ->
                "Dato del sistema Xiaomi: ${state.xiaomi?.raw}"
            state.xiaomi != null -> "Aviso de Xiaomi sin potencia: ${state.xiaomi?.raw}"
            else -> "Tu móvil no da el dato de la conexión; se deduce por los vatios que entran."
        }
        val peak = maxOf(state.peakWatts, prefs.lastPeakWatts.toDouble())
        peakText.text = if (peak > 0) {
            "Máximo de la última carga: ${ChargeText.watts(peak)} (${modeName(ChargeEvaluator.classify(peak))})"
        } else {
            ""
        }
    }

    private fun modeName(m: ChargeMode) = when (m) {
        ChargeMode.W67 -> "67 W"
        ChargeMode.W33 -> "33 W"
        else -> "lenta"
    }

    // ---------- Interfaz ----------

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(40))
        }

        liveTitle = text("", 28f, bold = true)
        liveBig = text("", 44f, bold = true)
        liveDetail = text("", 15f)
        peakText = text("", 15f)
        root.addView(liveTitle)
        root.addView(liveBig)
        root.addView(liveDetail)
        root.addView(peakText)
        xiaomiText = text("", 13f)
        root.addView(xiaomiText)

        root.addView(header("Qué significa"))
        root.addView(
            text(
                "⚡ Conexión 67 W: SÍ: cargador y cable se han conectado en modo 67 W.\n" +
                    "❌ Conexión 67 W: NO: se han conectado a menos potencia (suele ser el cable o el conector).\n\n" +
                    "Si tu móvil no da ese dato, se deduce por los vatios que entran:\n" +
                    "⚡ Carga a 67 W: cargador y cable van bien.\n" +
                    "🔌 Carga a 33 W: va a media velocidad (suele ser el cable o el conector).\n" +
                    "🐢 Carga lenta: carga normal, sin carga rápida.\n\n" +
                    "Para comprobarlo, enchufa con la batería por debajo del 50 %. " +
                    "Con la batería casi llena (o el móvil caliente) siempre carga lento, " +
                    "aunque el cargador vaya perfecto.",
                15f,
            ),
        )

        root.addView(header("Para que el widget no se pare (Xiaomi)"))
        root.addView(
            text("Pulsa los dos botones y deja la app en \"Sin restricciones\" y con \"Inicio automático\".", 15f),
        )
        root.addView(button("Batería: sin restricciones") { requestIgnoreBatteryOptimizations() })
        root.addView(button("Inicio automático") { openAutostart() })

        return ScrollView(this).apply { addView(root) }
    }

    private fun text(s: String, sizeSp: Float, bold: Boolean = false) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(2), 0, dp(2))
    }

    private fun header(s: String) = text(s, 17f, bold = true).apply { setPadding(0, dp(24), 0, dp(6)) }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ---------- Ajustes del sistema ----------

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
