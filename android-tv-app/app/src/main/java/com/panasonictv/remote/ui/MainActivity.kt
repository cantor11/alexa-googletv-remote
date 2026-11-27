package com.panasonictv.remote.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.panasonictv.remote.R
import com.panasonictv.remote.config.MqttConfig
import com.panasonictv.remote.config.MqttConfigStore
import com.panasonictv.remote.databinding.ActivityMainBinding
import com.panasonictv.remote.executor.CommandExecutor
import com.panasonictv.remote.model.TvCommand
import com.panasonictv.remote.service.MqttForegroundService
import com.panasonictv.remote.service.TvControlAccessibilityService
import com.panasonictv.remote.state.ConnectionStatus
import com.panasonictv.remote.state.RemoteUiState
import com.panasonictv.remote.state.ServiceStateRepository
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var configStore: MqttConfigStore
    private lateinit var commandExecutor: CommandExecutor

    private val requestNotifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshPermissionIndicators()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        configStore = MqttConfigStore(this)
        commandExecutor = CommandExecutor(this)

        setupButtons()
        observeServiceState()

        binding.btnStartService.requestFocus()

        if (configStore.load().isConfigured()) {
            MqttForegroundService.start(this, MqttForegroundService.ACTION_START)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionIndicators()
        renderBrokerFallback()
    }

    private fun setupButtons() {
        binding.btnStartService.setOnClickListener {
            val cfg = configStore.load()
            if (!cfg.isConfigured()) {
                toast("Primero configura tus credenciales del broker MQTT")
                showMqttConfigDialog()
            } else {
                MqttForegroundService.start(this, MqttForegroundService.ACTION_RECONNECT)
                toast("Iniciando / reconectando servicio MQTT")
            }
        }

        binding.btnStopService.setOnClickListener {
            MqttForegroundService.stop(this)
            toast("Deteniendo servicio MQTT")
        }

        binding.btnConfigureMqtt.setOnClickListener {
            showMqttConfigDialog()
        }

        binding.btnAccessibility.setOnClickListener {
            openSettingsSafely(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                "No se pudo abrir Accesibilidad; revisa Ajustes del TV"
            )
        }

        binding.btnBattery.setOnClickListener {
            requestBatteryOptimizationExemption()
        }

        binding.btnOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            openSettingsSafely(
                intent,
                "Abre Ajustes > Aplicaciones > Acceso especial para activar superposicion"
            )
        }

        binding.btnNotifications.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                toast("Notificaciones habilitadas automaticamente en esta version de Android")
            }
        }

        binding.btnTestVolUp.setOnClickListener {
            runLocalTest(TvCommand(action = "volume_up", step = 2))
        }
        binding.btnTestVolDown.setOnClickListener {
            runLocalTest(TvCommand(action = "volume_down", step = 2))
        }
        binding.btnTestMute.setOnClickListener {
            runLocalTest(TvCommand(action = "mute"))
        }
        binding.btnTestUnmute.setOnClickListener {
            runLocalTest(TvCommand(action = "unmute"))
        }
        binding.btnTestPlayPause.setOnClickListener {
            runLocalTest(TvCommand(action = "media_play_pause"))
        }
        binding.btnTestYoutube.setOnClickListener {
            runLocalTest(TvCommand(action = "open_app", app = "youtube"))
        }
        binding.btnTestHome.setOnClickListener {
            runLocalTest(TvCommand(action = "go_home"))
        }
        binding.btnTestPowerOff.setOnClickListener {
            runLocalTest(TvCommand(action = "power_off"))
        }
        binding.btnTestPowerDialog.setOnClickListener {
            runLocalTest(TvCommand(action = "power_dialog"))
        }
    }

    private fun observeServiceState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ServiceStateRepository.state.collect { state ->
                    renderUiState(state)
                }
            }
        }
    }

    private fun renderUiState(state: RemoteUiState) {
        binding.tvMqttStatus.text = "MQTT: ${state.status.label}"
        val colorRes = when (state.status) {
            ConnectionStatus.CONNECTED -> R.color.tv_status_ok
            ConnectionStatus.CONNECTING, ConnectionStatus.RECONNECTING -> R.color.tv_status_warn
            ConnectionStatus.ERROR, ConnectionStatus.UNCONFIGURED, ConnectionStatus.DISCONNECTED -> R.color.tv_status_error
        }
        binding.tvMqttStatus.setTextColor(ContextCompat.getColor(this, colorRes))

        if (state.brokerSummary.isNotBlank()) {
            binding.tvBrokerInfo.text = "Broker: ${state.brokerSummary}"
        } else {
            renderBrokerFallback()
        }

        if (!state.lastError.isNullOrBlank()) {
            binding.tvLastError.visibility = View.VISIBLE
            binding.tvLastError.text = "Detalle: ${state.lastError}"
        } else {
            binding.tvLastError.visibility = View.GONE
        }

        if (state.recentLogs.isEmpty()) {
            binding.tvCommandLog.text = "Sin comandos recibidos todavia."
        } else {
            binding.tvCommandLog.text = state.recentLogs.joinToString("\n") { entry ->
                val tag = if (entry.ok) "OK" else "ERR"
                "[${entry.timestamp}] $tag ${entry.action}: ${entry.detail}"
            }
        }
    }

    private fun renderBrokerFallback() {
        val cfg = configStore.load()
        binding.tvBrokerInfo.text = "Broker: ${cfg.host}:${cfg.port} (${cfg.commandTopic})"
    }

    private fun refreshPermissionIndicators() {
        val accOk = isAccessibilityEnabled()
        val batOk = isBatteryOptimizationIgnored()
        val overlayOk = Settings.canDrawOverlays(this)
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        setIndicator(binding.tvPermAccessibility, "Accesibilidad (apagar/navegar)", accOk)
        setIndicator(binding.tvPermBattery, "Exclusion de bateria", batOk)
        setIndicator(binding.tvPermOverlay, "Superposicion / abrir apps (BAL)", overlayOk)
        setIndicator(binding.tvPermNotifications, "Notificaciones servicio", notifOk)
    }

    private fun setIndicator(target: android.widget.TextView, label: String, granted: Boolean) {
        val stateText = if (granted) "ACTIVO" else "PENDIENTE"
        val colorRes = if (granted) R.color.tv_status_ok else R.color.tv_status_warn
        target.text = "$label: $stateText"
        target.setTextColor(ContextCompat.getColor(this, colorRes))
    }

    private fun isAccessibilityEnabled(): Boolean {
        if (TvControlAccessibilityService.instance != null) return true
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val comp = ComponentName(this, TvControlAccessibilityService::class.java)
        return enabled.split(':').any {
            it.equals(comp.flattenToString(), ignoreCase = true) ||
                it.equals(comp.flattenToShortString(), ignoreCase = true)
        }
    }

    private fun isBatteryOptimizationIgnored(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    @SuppressLint("BatteryLife")
    private fun requestBatteryOptimizationExemption() {
        if (isBatteryOptimizationIgnored()) {
            toast("La exclusion de bateria ya esta activa")
            return
        }
        val directIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        try {
            startActivity(directIntent)
        } catch (_: ActivityNotFoundException) {
            openSettingsSafely(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                "Usa tools/install_tv.ps1 o Ajustes > Apps > Optimizacion de bateria"
            )
        }
    }

    private fun openSettingsSafely(intent: Intent, fallbackMessage: String) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (_: Exception) {
                toast(fallbackMessage)
            }
        }
    }

    private fun showMqttConfigDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_mqtt_config, null)
        val etHost = dialogView.findViewById<EditText>(R.id.etHost)
        val etPort = dialogView.findViewById<EditText>(R.id.etPort)
        val etUser = dialogView.findViewById<EditText>(R.id.etUser)
        val etPass = dialogView.findViewById<EditText>(R.id.etPass)
        val etPrefix = dialogView.findViewById<EditText>(R.id.etPrefix)

        val current = configStore.load()
        etHost.setText(current.host)
        etPort.setText(current.port.toString())
        etUser.setText(current.username)
        etPass.setText(current.password)
        etPrefix.setText(current.normalizedPrefix)

        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_mqtt_title)
            .setView(dialogView)
            .setPositiveButton(R.string.dialog_save) { _, _ ->
                val updated = MqttConfig(
                    host = etHost.text.toString().trim(),
                    port = etPort.text.toString().trim().toIntOrNull() ?: MqttConfig.DEFAULT_PORT,
                    username = etUser.text.toString().trim(),
                    password = etPass.text.toString(),
                    topicPrefix = etPrefix.text.toString().trim()
                )
                configStore.save(updated)
                renderBrokerFallback()
                MqttForegroundService.start(this, MqttForegroundService.ACTION_RECONNECT)
                toast("Configuracion guardada; reconectando...")
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun runLocalTest(command: TvCommand) {
        val result = commandExecutor.execute(command)
        ServiceStateRepository.recordCommand("local:${command.action}", result.ok, result.detail)
        toast(result.detail)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
