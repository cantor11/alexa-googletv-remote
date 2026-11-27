package com.panasonictv.remote.config

data class MqttConfig(
    val host: String,
    val port: Int,
    val username: String,
    val password: String,
    val topicPrefix: String
) {
    val normalizedPrefix: String
        get() = topicPrefix.trim().trim('/').ifEmpty { DEFAULT_PREFIX }

    val commandTopic: String
        get() = "$normalizedPrefix/command"

    val statusTopic: String
        get() = "$normalizedPrefix/status"

    val ackTopic: String
        get() = "$normalizedPrefix/ack"

    val brokerUri: String
        get() = "ssl://${host.trim()}:$port"

    fun isConfigured(): Boolean {
        val cleanHost = host.trim()
        val cleanUser = username.trim()
        if (cleanHost.isEmpty() || cleanHost.contains("TU_CLUSTER", ignoreCase = true)) {
            return false
        }
        if (cleanUser.isEmpty() || password.isEmpty() || password == "TU_PASSWORD") {
            return false
        }
        return port in 1..65535
    }

    companion object {
        const val DEFAULT_PORT = 8883
        const val DEFAULT_PREFIX = "panasonic/tv"
    }
}
