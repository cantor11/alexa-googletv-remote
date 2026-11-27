package com.panasonictv.remote.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.panasonictv.remote.R
import com.panasonictv.remote.config.MqttConfig
import com.panasonictv.remote.config.MqttConfigStore
import com.panasonictv.remote.executor.CommandExecutor
import com.panasonictv.remote.model.CommandAck
import com.panasonictv.remote.model.CommandParser
import com.panasonictv.remote.model.ParseOutcome
import com.panasonictv.remote.model.TvStatus
import com.panasonictv.remote.mqtt.ReconnectBackoff
import com.panasonictv.remote.state.ConnectionStatus
import com.panasonictv.remote.state.ServiceStateRepository
import com.panasonictv.remote.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.eclipse.paho.client.mqttv3.IMqttActionListener
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.IMqttToken
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.nio.charset.StandardCharsets
import java.util.UUID
import javax.net.ssl.SSLContext

class MqttForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gson = Gson()
    private val commandParser = CommandParser(gson)
    private val backoff = ReconnectBackoff()

    private lateinit var configStore: MqttConfigStore
    private lateinit var commandExecutor: CommandExecutor
    private lateinit var connectivityManager: ConnectivityManager
    private lateinit var powerManager: PowerManager
    private lateinit var notificationManager: NotificationManager

    @Volatile
    private var mqttClient: MqttAsyncClient? = null

    @Volatile
    private var currentConfig: MqttConfig? = null

    @Volatile
    private var isStopping = false

    private var reconnectJob: Job? = null
    private var networkCallbackRegistered = false
    private var screenReceiverRegistered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            Log.i(TAG, "Red disponible; verificando conexion MQTT")
            if (!isStopping && !isConnected()) {
                backoff.reset()
                scheduleReconnect(immediate = true)
            }
        }

        override fun onLost(network: Network) {
            Log.w(TAG, "Red perdida")
            if (!isStopping) {
                ServiceStateRepository.updateConnection(
                    status = ConnectionStatus.RECONNECTING,
                    lastError = "Sin conexion de red"
                )
                updateNotification("Esperando conexion Wi-Fi/Ethernet...")
            }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_SCREEN_ON || action == Intent.ACTION_USER_PRESENT) {
                Log.i(TAG, "TV activo ($action); validando socket MQTT")
                if (!isStopping && !isConnected()) {
                    backoff.reset()
                    scheduleReconnect(immediate = true)
                } else if (!isStopping && isConnected()) {
                    serviceScope.launch { publishStatus(online = true, reason = "screen_on") }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        configStore = MqttConfigStore(this)
        commandExecutor = CommandExecutor(this)
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        createNotificationChannel()
        startForegroundInternal("Iniciando puente MQTT TLS...")
        registerNetworkAndScreenWatchers()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                isStopping = true
                reconnectJob?.cancel()
                serviceScope.launch {
                    disconnectSafely(publishOffline = true)
                    ServiceStateRepository.updateConnection(
                        status = ConnectionStatus.DISCONNECTED,
                        lastError = null
                    )
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }

            ACTION_RECONNECT -> {
                isStopping = false
                backoff.reset()
                serviceScope.launch {
                    disconnectSafely(publishOffline = false)
                    connectNow()
                }
            }

            else -> {
                isStopping = false
                if (!isConnected()) {
                    backoff.reset()
                    scheduleReconnect(immediate = true)
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isStopping = true
        reconnectJob?.cancel()
        unregisterWatchers()
        try {
            val client = mqttClient
            mqttClient = null
            if (client != null) {
                if (client.isConnected) {
                    client.disconnectForcibly(500L, 500L)
                }
                client.close()
            }
        } catch (ex: Exception) {
            Log.w(TAG, "Error cerrando cliente MQTT en onDestroy", ex)
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundInternal(contentText: String) {
        val notification = buildNotification(contentText)
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(contentText: String): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun updateNotification(contentText: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        notificationManager.notify(NOTIFICATION_ID, buildNotification(contentText))
    }

    private fun registerNetworkAndScreenWatchers() {
        try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, networkCallback)
            networkCallbackRegistered = true
        } catch (ex: Exception) {
            Log.w(TAG, "No se pudo registrar NetworkCallback", ex)
        }

        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            ContextCompat.registerReceiver(
                this,
                screenReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            screenReceiverRegistered = true
        } catch (ex: Exception) {
            Log.w(TAG, "No se pudo registrar screenReceiver", ex)
        }
    }

    private fun unregisterWatchers() {
        if (networkCallbackRegistered) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback)
            } catch (_: Exception) {
            }
            networkCallbackRegistered = false
        }
        if (screenReceiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (_: Exception) {
            }
            screenReceiverRegistered = false
        }
    }

    private fun isConnected(): Boolean = try {
        mqttClient?.isConnected == true
    } catch (_: Exception) {
        false
    }

    private fun scheduleReconnect(immediate: Boolean = false) {
        if (isStopping) return
        reconnectJob?.cancel()
        reconnectJob = serviceScope.launch {
            if (!immediate) {
                val waitMs = backoff.nextDelayMs()
                Log.i(TAG, "Reintentando conexion MQTT en ${waitMs}ms")
                ServiceStateRepository.updateConnection(
                    status = ConnectionStatus.RECONNECTING,
                    lastError = "Reintentando en ${waitMs / 1000}s..."
                )
                updateNotification("Reconectando en ${waitMs / 1000}s...")
                delay(waitMs)
            }
            if (isActive && !isStopping) {
                connectNow()
            }
        }
    }

    private suspend fun connectNow() {
        val cfg = configStore.load()
        currentConfig = cfg
        val summary = "${cfg.host}:${cfg.port} (${cfg.commandTopic})"

        if (!cfg.isConfigured()) {
            ServiceStateRepository.updateConnection(
                status = ConnectionStatus.UNCONFIGURED,
                brokerSummary = summary,
                lastError = "Configura credenciales reales del broker MQTT."
            )
            updateNotification("Falta configurar credenciales MQTT")
            return
        }

        if (!hasInternetConnection()) {
            ServiceStateRepository.updateConnection(
                status = ConnectionStatus.RECONNECTING,
                brokerSummary = summary,
                lastError = "Sin acceso a internet"
            )
            updateNotification("Sin internet; esperando red...")
            scheduleReconnect(immediate = false)
            return
        }

        withTemporaryWakeLock {
            disconnectSafely(publishOffline = false)
            ServiceStateRepository.updateConnection(
                status = ConnectionStatus.CONNECTING,
                brokerSummary = summary,
                lastError = null
            )
            updateNotification("Conectando a ${cfg.host}...")

            try {
                val clientId = "panasonic-tv-${UUID.randomUUID().toString().take(8)}"
                val client = MqttAsyncClient(cfg.brokerUri, clientId, MemoryPersistence())
                mqttClient = client

                client.setCallback(object : MqttCallback {
                    override fun connectionLost(cause: Throwable?) {
                        if (isStopping) return
                        val reason = cause?.message ?: "Conexion cerrada"
                        Log.w(TAG, "Conexion MQTT perdida: $reason")
                        ServiceStateRepository.updateConnection(
                            status = ConnectionStatus.RECONNECTING,
                            lastError = reason
                        )
                        scheduleReconnect(immediate = false)
                    }

                    override fun messageArrived(topic: String?, message: MqttMessage?) {
                        val payload = message?.payload?.toString(StandardCharsets.UTF_8) ?: return
                        serviceScope.launch {
                            handleIncomingMessage(payload)
                        }
                    }

                    override fun deliveryComplete(token: IMqttDeliveryToken?) {
                        // No-op
                    }
                })

                val lwtPayload = gson.toJson(
                    TvStatus(
                        online = false,
                        model = Build.MODEL,
                        accessibilityEnabled = false,
                        reason = "lwt"
                    )
                ).toByteArray(StandardCharsets.UTF_8)

                val options = MqttConnectOptions().apply {
                    isCleanSession = true
                    isAutomaticReconnect = false
                    connectionTimeout = 10
                    keepAliveInterval = 30
                    userName = cfg.username
                    password = cfg.password.toCharArray()
                    socketFactory = SSLContext.getDefault().socketFactory
                    setWill(cfg.statusTopic, lwtPayload, 1, true)
                }

                client.connect(options, null, object : IMqttActionListener {
                    override fun onSuccess(asyncActionToken: IMqttToken?) {
                        backoff.reset()
                        Log.i(TAG, "Conectado a ${cfg.brokerUri}; suscribiendo a ${cfg.commandTopic}")
                        subscribeToCommands(client, cfg, summary)
                    }

                    override fun onFailure(asyncActionToken: IMqttToken?, exception: Throwable?) {
                        val msg = exception?.message ?: "Error conectando al broker"
                        Log.e(TAG, "Fallo conexion MQTT: $msg", exception)
                        ServiceStateRepository.updateConnection(
                            status = ConnectionStatus.ERROR,
                            brokerSummary = summary,
                            lastError = msg
                        )
                        updateNotification("Error MQTT: $msg")
                        scheduleReconnect(immediate = false)
                    }
                })
            } catch (ex: Exception) {
                val msg = ex.message ?: ex.javaClass.simpleName
                Log.e(TAG, "Excepcion iniciando cliente MQTT", ex)
                ServiceStateRepository.updateConnection(
                    status = ConnectionStatus.ERROR,
                    brokerSummary = summary,
                    lastError = msg
                )
                scheduleReconnect(immediate = false)
            }
        }
    }

    private fun subscribeToCommands(client: MqttAsyncClient, cfg: MqttConfig, summary: String) {
        try {
            client.subscribe(cfg.commandTopic, 1, null, object : IMqttActionListener {
                override fun onSuccess(asyncActionToken: IMqttToken?) {
                    ServiceStateRepository.updateConnection(
                        status = ConnectionStatus.CONNECTED,
                        brokerSummary = summary,
                        lastError = null
                    )
                    updateNotification("Conectado a ${cfg.host}")
                    serviceScope.launch { publishStatus(online = true, reason = "connected") }
                }

                override fun onFailure(asyncActionToken: IMqttToken?, exception: Throwable?) {
                    val msg = exception?.message ?: "Fallo al suscribir topico"
                    Log.e(TAG, msg, exception)
                    ServiceStateRepository.updateConnection(
                        status = ConnectionStatus.ERROR,
                        brokerSummary = summary,
                        lastError = msg
                    )
                    scheduleReconnect(immediate = false)
                }
            })
        } catch (ex: Exception) {
            Log.e(TAG, "Excepcion suscribiendo topico", ex)
            scheduleReconnect(immediate = false)
        }
    }

    private fun handleIncomingMessage(rawJson: String) {
        withTemporaryWakeLock {
            when (val outcome = commandParser.parse(rawJson)) {
                is ParseOutcome.Invalid -> {
                    Log.w(TAG, "Comando invalido: ${outcome.reason}")
                    ServiceStateRepository.recordCommand("invalid", false, outcome.reason)
                }

                is ParseOutcome.Ignored -> {
                    Log.i(TAG, "Comando ignorado: ${outcome.reason}")
                    ServiceStateRepository.recordCommand("ignored", true, outcome.reason)
                }

                is ParseOutcome.Valid -> {
                    val cmd = outcome.command
                    val result = commandExecutor.execute(cmd)
                    Log.i(TAG, "Ejecutado ${cmd.action}: ok=${result.ok} (${result.detail})")
                    ServiceStateRepository.recordCommand(cmd.action, result.ok, result.detail)
                    publishAck(cmd.cmdId, cmd.action, result.ok, result.detail)
                    if (cmd.action in VOLUME_ACTIONS) {
                        publishStatus(online = true, reason = cmd.action)
                    }
                }
            }
        }
    }

    private fun publishStatus(online: Boolean, reason: String) {
        val client = mqttClient ?: return
        val cfg = currentConfig ?: return
        if (!client.isConnected) return

        try {
            val snap = if (online) commandExecutor.readAudioSnapshot() else null
            val status = TvStatus(
                online = online,
                model = Build.MODEL,
                accessibilityEnabled = TvControlAccessibilityService.instance != null,
                volume = snap?.volume,
                maxVolume = snap?.maxVolume,
                volumePercent = snap?.volumePercent,
                muted = snap?.muted,
                reason = reason
            )
            val bytes = gson.toJson(status).toByteArray(StandardCharsets.UTF_8)
            val msg = MqttMessage(bytes).apply {
                qos = 1
                isRetained = true
            }
            client.publish(cfg.statusTopic, msg)
        } catch (ex: Exception) {
            Log.w(TAG, "No se pudo publicar estado", ex)
        }
    }

    private fun publishAck(cmdId: String?, action: String, ok: Boolean, detail: String) {
        val client = mqttClient ?: return
        val cfg = currentConfig ?: return
        if (!client.isConnected) return

        try {
            val ack = CommandAck(cmdId = cmdId, action = action, ok = ok, detail = detail)
            val bytes = gson.toJson(ack).toByteArray(StandardCharsets.UTF_8)
            val msg = MqttMessage(bytes).apply {
                qos = 0
                isRetained = false
            }
            client.publish(cfg.ackTopic, msg)
        } catch (ex: Exception) {
            Log.w(TAG, "No se pudo publicar ACK", ex)
        }
    }

    private fun disconnectSafely(publishOffline: Boolean) {
        val client = mqttClient ?: return
        mqttClient = null
        try {
            if (client.isConnected) {
                if (publishOffline) {
                    val cfg = currentConfig
                    if (cfg != null) {
                        val offline = gson.toJson(
                            TvStatus(online = false, model = Build.MODEL, reason = "stopped")
                        ).toByteArray(StandardCharsets.UTF_8)
                        val msg = MqttMessage(offline).apply {
                            qos = 1
                            isRetained = true
                        }
                        client.publish(cfg.statusTopic, msg).waitForCompletion(1_000L)
                    }
                }
                client.disconnect(1_000L).waitForCompletion(1_500L)
            }
        } catch (_: Exception) {
            try {
                client.disconnectForcibly(500L, 500L)
            } catch (_: Exception) {
            }
        } finally {
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun hasInternetConnection(): Boolean {
        val network = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private inline fun withTemporaryWakeLock(block: () -> Unit) {
        val lock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "$packageName:MqttWorkLock"
        )
        try {
            lock.acquire(WAKE_LOCK_TIMEOUT_MS)
            block()
        } finally {
            if (lock.isHeld) {
                try {
                    lock.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    companion object {
        private const val TAG = "MqttForegroundService"
        private const val CHANNEL_ID = "panasonic_tv_mqtt_channel"
        private const val NOTIFICATION_ID = 1001
        private const val WAKE_LOCK_TIMEOUT_MS = 5_000L

        const val ACTION_START = "com.panasonictv.remote.ACTION_START"
        const val ACTION_RECONNECT = "com.panasonictv.remote.ACTION_RECONNECT"
        const val ACTION_STOP = "com.panasonictv.remote.ACTION_STOP"

        private val VOLUME_ACTIONS = setOf("volume_up", "volume_down", "volume_set", "mute", "unmute")

        fun start(context: Context, action: String = ACTION_START) {
            val intent = Intent(context, MqttForegroundService::class.java).setAction(action)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, MqttForegroundService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
