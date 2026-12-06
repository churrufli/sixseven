package com.sixseven.charge

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews

class ChargeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        // Pintado inmediato con una lectura puntual y arranque del servicio (si el sistema lo permite).
        val sample = PowerReader(context).read(true)
        val xiaomi = if (sample.pluggedIn) XiaomiCharge.read(context) else null
        push(context, ChargeText.of(ChargeEvaluator().update(sample, xiaomi)))
        ChargeMonitorService.startIfEnabled(context)
    }

    override fun onEnabled(context: Context) {
        ChargeMonitorService.startIfEnabled(context)
    }

    companion object {
        fun hasWidgets(context: Context): Boolean = ids(context).isNotEmpty()

        private fun ids(context: Context): IntArray = AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, ChargeWidgetProvider::class.java))

        /** Actualiza todos los widgets con estos textos. */
        fun push(context: Context, lines: ChargeText.Lines) {
            val ids = ids(context)
            if (ids.isEmpty()) return
            val views = RemoteViews(context.packageName, R.layout.widget_charge).apply {
                setTextViewText(R.id.widget_title, lines.title)
                setTextViewText(R.id.widget_big, lines.big)
                setTextViewText(R.id.widget_detail, lines.detail)
                setTextColor(R.id.widget_big, colorFor(lines.level))
                setInt(R.id.widget_root, "setBackgroundResource", bgFor(lines.level))
                val open = PendingIntent.getActivity(
                    context, 0,
                    Intent(context, SettingsActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                setOnClickPendingIntent(R.id.widget_root, open)
            }
            AppWidgetManager.getInstance(context).updateAppWidget(ids, views)
        }

        private fun colorFor(level: ChargeText.Level): Int = when (level) {
            ChargeText.Level.FAST -> Color.parseColor("#7CFF6B")
            ChargeText.Level.MEDIUM -> Color.parseColor("#FFD54F")
            ChargeText.Level.SLOW -> Color.parseColor("#FF8A65")
            ChargeText.Level.UNKNOWN -> Color.parseColor("#FFFFFF")
            ChargeText.Level.OFF -> Color.parseColor("#B0BEC5")
        }

        private fun bgFor(level: ChargeText.Level): Int = when (level) {
            ChargeText.Level.FAST -> R.drawable.widget_bg_full
            else -> R.drawable.widget_bg
        }
    }
}
