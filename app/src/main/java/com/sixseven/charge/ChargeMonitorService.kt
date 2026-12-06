package com.sixseven.charge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log

/**
 * Servicio en primer plano:
 *  - Escucha enchufar/desenchufar con un receptor registrado en código (desde Android 8 los
 *    receptores del manifest ya no reciben ACTION_POWER_CONNECTED/DISCONNECTED).
 *  - Mientras carga, lee la potencia cada 1-2 s y actualiza widget y notificación.
 *  - Sin cargador no hace lecturas periódicas: solo espera al siguiente enchufe (gasto casi nulo).
 */
class ChargeMonitorService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private lateinit var reader: PowerReader
    private val evaluator = ChargeEvaluator()
    private var wasPlugged: Boolean? = null
    private var looping = false
    private var lastNotifText: String? = null

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            onPowerMaybeChanged()
        }
    }

    /** Al llegar el aviso de Xiaomi, repintar enseguida sin esperar al siguiente segundo. */
    private val xiaomiReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (wasPlugged == true) sampleAndPublish()
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            val plugged = sampleAndPublish()
            if (plugged) {
                handler.postDelayed(this, POLL_MS)
            } else {
                looping = false
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        reader = PowerReader(this)
        createChannel()
        goForeground(buildNotification("Vigilando el cargador", "Enchufa el móvil para ver la potencia"))
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        // El aviso de Xiaomi lo manda el sistema: hace falta EXPORTED para recibirlo.
        val xiaomiFilter = IntentFilter(XiaomiCharge.ACTION)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(xiaomiReceiver, xiaomiFilter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(xiaomiReceiver, xiaomiFilter)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(powerReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(powerReceiver, filter)
        }
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Al arrancar (o al cambiar ajustes) recalculamos desde cero.
        wasPlugged = null
        onPowerMaybeChanged()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(powerReceiver)
            unregisterReceiver(xiaomiReceiver)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    private fun onPowerMaybeChanged() {
        val plugged = reader.read(false).pluggedIn
        if (plugged == wasPlugged) return
        wasPlugged = plugged
        if (plugged) {
            reader.resetProbe()
            evaluator.reset()
            if (!looping) {
                looping = true
                handler.post(tick)
            }
        } else {
            handler.removeCallbacks(tick)
            looping = false
            sampleAndPublish()
        }
    }

    /** Lee, evalúa y pinta. Devuelve si sigue enchufado. */
    private fun sampleAndPublish(): Boolean {
        val sample = try {
            reader.read(true)
        } catch (t: Throwable) {
            Log.w(TAG, "Error leyendo potencia", t)
            return wasPlugged == true
        }
        val xiaomi = if (sample.pluggedIn) XiaomiCharge.read(this) else null
        val state = evaluator.update(sample, xiaomi)
        lastState = state
        if (state.peakWatts > 0) prefs.lastPeakWatts = state.peakWatts.toFloat()

        val lines = ChargeText.of(state)
        ChargeWidgetProvider.push(this, lines)

        val notifTitle: String
        val notifText: String
        if (sample.pluggedIn) {
            notifTitle = "${lines.title} · ${lines.big}"
            notifText = lines.detail
        } else {
            notifTitle = "Vigilando el cargador"
            notifText = "Enchufa el móvil para ver la potencia"
        }
        val key = notifTitle + notifText
        if (key != lastNotifText) {
            lastNotifText = key
            getSystemService(NotificationManager::class.java)
                .notify(NOTIF_ID, buildNotification(notifTitle, notifText))
        }
        return sample.pluggedIn
    }

    private fun goForeground(n: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun createChannel() {
        val ch = NotificationChannel(CHANNEL_ID, "Potencia de carga", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Notificación fija necesaria para refrescar el widget en segundo plano"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun buildNotification(title: String, text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, SettingsActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_STATUS)
            .build()
    }

    companion object {
        private const val TAG = "SixSeven"
        private const val CHANNEL_ID = "charge_power"
        private const val NOTIF_ID = 67
        private const val POLL_MS = 1000L

        @Volatile
        var running = false
            private set

        /** Último estado medido por el servicio (para la pantalla de ajustes). */
        @Volatile
        var lastState: ChargeState? = null
            private set

        fun startIfEnabled(context: Context) {
            if (Prefs(context).serviceEnabled) start(context)
        }

        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, ChargeMonitorService::class.java))
            } catch (t: Throwable) {
                // Android 12+ puede impedir arrancarlo desde segundo plano
                // (ForegroundServiceStartNotAllowedException). Se reintentará al abrir la app.
                Log.w(TAG, "No se pudo arrancar el servicio", t)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ChargeMonitorService::class.java))
        }
    }
}
