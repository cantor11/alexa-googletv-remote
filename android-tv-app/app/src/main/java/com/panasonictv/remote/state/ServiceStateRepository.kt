package com.panasonictv.remote.state

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ConnectionStatus(val label: String) {
    DISCONNECTED("Desconectado"),
    CONNECTING("Conectando..."),
    CONNECTED("Conectado (TLS)"),
    RECONNECTING("Reconectando..."),
    UNCONFIGURED("Sin configurar"),
    ERROR("Error de conexion")
}

data class CommandLogEntry(
    val timestamp: String,
    val action: String,
    val ok: Boolean,
    val detail: String
)

data class RemoteUiState(
    val status: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val brokerSummary: String = "",
    val lastError: String? = null,
    val recentLogs: List<CommandLogEntry> = emptyList()
)

object ServiceStateRepository {

    private const val MAX_LOG_ENTRIES = 10

    private val _state = MutableStateFlow(RemoteUiState())
    val state: StateFlow<RemoteUiState> = _state.asStateFlow()

    fun updateConnection(
        status: ConnectionStatus,
        brokerSummary: String? = null,
        lastError: String? = null
    ) {
        _state.update { current ->
            current.copy(
                status = status,
                brokerSummary = brokerSummary ?: current.brokerSummary,
                lastError = lastError
            )
        }
    }

    fun recordCommand(action: String, ok: Boolean, detail: String) {
        val formattedTime = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val entry = CommandLogEntry(
            timestamp = formattedTime,
            action = action,
            ok = ok,
            detail = detail
        )
        _state.update { current ->
            val updated = (listOf(entry) + current.recentLogs).take(MAX_LOG_ENTRIES)
            current.copy(recentLogs = updated)
        }
    }
}
