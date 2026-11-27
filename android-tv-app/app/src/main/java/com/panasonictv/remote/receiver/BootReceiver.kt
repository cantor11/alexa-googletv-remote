package com.panasonictv.remote.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.panasonictv.remote.service.MqttForegroundService

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Log.i(TAG, "Evento $action recibido; iniciando MqttForegroundService")
            try {
                MqttForegroundService.start(context, MqttForegroundService.ACTION_START)
            } catch (ex: Exception) {
                Log.e(TAG, "Error iniciando servicio tras $action", ex)
            }
        }
    }

    companion object {
        private const val TAG = "BootReceiver"
    }
}
