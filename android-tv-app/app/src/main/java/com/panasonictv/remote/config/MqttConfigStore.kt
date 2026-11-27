package com.panasonictv.remote.config

import android.content.Context
import com.panasonictv.remote.BuildConfig

class MqttConfigStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): MqttConfig {
        return MqttConfig(
            host = prefs.getString(KEY_HOST, null)?.takeIf { it.isNotBlank() }
                ?: BuildConfig.DEFAULT_MQTT_HOST,
            port = prefs.getInt(KEY_PORT, BuildConfig.DEFAULT_MQTT_PORT),
            username = prefs.getString(KEY_USER, null)?.takeIf { it.isNotBlank() }
                ?: BuildConfig.DEFAULT_MQTT_USER,
            password = prefs.getString(KEY_PASS, null)?.takeIf { it.isNotEmpty() }
                ?: BuildConfig.DEFAULT_MQTT_PASS,
            topicPrefix = prefs.getString(KEY_PREFIX, null)?.takeIf { it.isNotBlank() }
                ?: BuildConfig.DEFAULT_TOPIC_PREFIX
        )
    }

    fun save(config: MqttConfig) {
        prefs.edit()
            .putString(KEY_HOST, config.host.trim())
            .putInt(KEY_PORT, config.port.coerceIn(1, 65535))
            .putString(KEY_USER, config.username.trim())
            .putString(KEY_PASS, config.password)
            .putString(KEY_PREFIX, config.normalizedPrefix)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "panasonic_tv_mqtt_prefs"
        private const val KEY_HOST = "mqtt_host"
        private const val KEY_PORT = "mqtt_port"
        private const val KEY_USER = "mqtt_user"
        private const val KEY_PASS = "mqtt_pass"
        private const val KEY_PREFIX = "mqtt_prefix"
    }
}
