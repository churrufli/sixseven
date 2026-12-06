package com.sixseven.charge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Arranca el servicio al encender el móvil o al actualizar la app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED ->
                ChargeMonitorService.startIfEnabled(context)
        }
    }
}
