package com.panasonictv.remote.executor

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import com.panasonictv.remote.model.ExecutionResult
import com.panasonictv.remote.model.TvCommand
import com.panasonictv.remote.service.TvControlAccessibilityService
import kotlin.math.roundToInt

data class AudioSnapshot(
    val volume: Int,
    val maxVolume: Int,
    val volumePercent: Int,
    val muted: Boolean
)

class CommandExecutor(private val context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun readAudioSnapshot(): AudioSnapshot {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
        val pct = ((current.toDouble() / maxVol.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        val muted = audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
        return AudioSnapshot(
            volume = current,
            maxVolume = maxVol,
            volumePercent = pct,
            muted = muted
        )
    }

    fun execute(command: TvCommand): ExecutionResult {
        return try {
            when (command.action) {
                "volume_up" -> adjustVolume(AudioManager.ADJUST_RAISE, command.step ?: DEFAULT_STEP)
                "volume_down" -> adjustVolume(AudioManager.ADJUST_LOWER, command.step ?: DEFAULT_STEP)
                "volume_set" -> setVolumePercent(command.percent)
                "mute" -> setMute(true)
                "unmute" -> setMute(false)
                "power_off" -> executePowerOff()
                "power_dialog" -> executePowerDialog()
                "media_play_pause" -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "play/pause")
                "media_play" -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, "play")
                "media_pause" -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE, "pause")
                "media_next" -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, "next")
                "media_previous" -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "previous")
                "media_fast_forward" -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, "fast_forward")
                "media_rewind" -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_REWIND, "rewind")
                "go_home" -> executeGoHome()
                "go_back" -> executeAccessibilityGlobal("go_back") { it.goBack() }
                "open_recents" -> executeAccessibilityGlobal("open_recents") { it.openRecents() }
                "open_app" -> executeOpenApp(command.app)
                "search_youtube" -> executeSearchYouTube(command.query)
                else -> ExecutionResult(false, "Accion no soportada: ${command.action}")
            }
        } catch (ex: Exception) {
            Log.e(TAG, "Error ejecutando ${command.action}", ex)
            ExecutionResult(false, "Excepcion: ${ex.message ?: ex.javaClass.simpleName}")
        }
    }

    private fun adjustVolume(direction: Int, rawStep: Int): ExecutionResult {
        val steps = rawStep.coerceIn(1, 15)
        repeat(steps) {
            audioManager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                direction,
                AudioManager.FLAG_SHOW_UI
            )
        }
        val snap = readAudioSnapshot()
        val label = if (direction == AudioManager.ADJUST_RAISE) "+" else "-"
        return ExecutionResult(true, "Volumen ${label}${steps} -> ${snap.volumePercent}%")
    }

    private fun setVolumePercent(percent: Int?): ExecutionResult {
        if (percent == null) {
            return ExecutionResult(false, "Falta parametro 'percent'")
        }
        val clamped = percent.coerceIn(0, 100)
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val targetIndex = ((clamped / 100.0) * maxVol).roundToInt().coerceIn(0, maxVol)
        audioManager.setStreamVolume(
            AudioManager.STREAM_MUSIC,
            targetIndex,
            AudioManager.FLAG_SHOW_UI
        )
        return ExecutionResult(true, "Volumen fijado a $clamped% ($targetIndex/$maxVol)")
    }

    private fun setMute(mute: Boolean): ExecutionResult {
        val direction = if (mute) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
        audioManager.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            direction,
            AudioManager.FLAG_SHOW_UI
        )
        return ExecutionResult(true, if (mute) "Silenciado" else "Sonido activado")
    }

    private fun dispatchMediaKey(keyCode: Int, label: String): ExecutionResult {
        val downEvent = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
        val upEvent = KeyEvent(KeyEvent.ACTION_UP, keyCode)
        audioManager.dispatchMediaKeyEvent(downEvent)
        audioManager.dispatchMediaKeyEvent(upEvent)
        return ExecutionResult(true, "Tecla media enviada: $label")
    }

    private fun executePowerOff(): ExecutionResult {
        val service = TvControlAccessibilityService.instance
            ?: return ExecutionResult(false, "Servicio de Accesibilidad inactivo")

        if (service.lockScreen()) {
            return ExecutionResult(true, "Pantalla suspendida (GLOBAL_ACTION_LOCK_SCREEN)")
        }
        if (service.openPowerDialog()) {
            return ExecutionResult(true, "Lock screen no respondio; abierto menu de apagado")
        }
        return ExecutionResult(false, "El sistema rechazo lockScreen y powerDialog")
    }

    private fun executePowerDialog(): ExecutionResult {
        val service = TvControlAccessibilityService.instance
            ?: return ExecutionResult(false, "Servicio de Accesibilidad inactivo")
        val ok = service.openPowerDialog()
        return ExecutionResult(ok, if (ok) "Menu de apagado abierto" else "No se pudo abrir menu de apagado")
    }

    private fun executeGoHome(): ExecutionResult {
        val service = TvControlAccessibilityService.instance
        if (service != null && service.goHome()) {
            return ExecutionResult(true, "Inicio (Accessibility)")
        }
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (launchActivity(homeIntent)) {
            ExecutionResult(true, "Inicio (Intent HOME)")
        } else {
            ExecutionResult(false, "No se pudo ir al inicio")
        }
    }

    private fun executeAccessibilityGlobal(
        actionName: String,
        block: (TvControlAccessibilityService) -> Boolean
    ): ExecutionResult {
        val service = TvControlAccessibilityService.instance
            ?: return ExecutionResult(false, "Servicio de Accesibilidad inactivo")
        val ok = block(service)
        return ExecutionResult(ok, if (ok) "Ejecutado $actionName" else "Fallo $actionName")
    }

    private fun executeOpenApp(rawApp: String?): ExecutionResult {
        if (rawApp.isNullOrBlank()) {
            return ExecutionResult(false, "Falta parametro 'app'")
        }
        val canonical = AppCatalog.resolveCanonicalId(rawApp)
        if (canonical == "settings") {
            val settingsIntent = Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return if (launchActivity(settingsIntent)) {
                ExecutionResult(true, "Ajustes del TV abiertos")
            } else {
                ExecutionResult(false, "No se pudo abrir Ajustes")
            }
        }

        val resolved = AppCatalog.findLaunchIntent(appContext, rawApp)
            ?: return ExecutionResult(false, "App no encontrada o no instalada: $rawApp")

        val (intent, pkg) = resolved
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (launchActivity(intent)) {
            ExecutionResult(true, "Abierta $pkg")
        } else {
            ExecutionResult(false, "Sistema bloqueo apertura de $pkg (verifica permiso BAL/Accesibilidad)")
        }
    }

    private fun executeSearchYouTube(rawQuery: String?): ExecutionResult {
        if (rawQuery.isNullOrBlank()) {
            return ExecutionResult(false, "Falta parametro 'query'")
        }
        val encoded = Uri.encode(rawQuery.trim())
        val searchUri = Uri.parse("https://www.youtube.com/results?search_query=$encoded")
        val ytPackages = listOf(
            "com.google.android.youtube.tv",
            "com.teamsmart.videomanager.tv",
            "com.liskovsoft.smarttubetv.beta",
            "com.google.android.youtube"
        )

        val pm = appContext.packageManager
        for (pkg in ytPackages) {
            if (AppCatalog.getLaunchIntentForPackage(pm, pkg) != null) {
                val intent = Intent(Intent.ACTION_VIEW, searchUri).apply {
                    setPackage(pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (launchActivity(intent)) {
                    return ExecutionResult(true, "Busqueda en $pkg: $rawQuery")
                }
            }
        }

        val fallback = Intent(Intent.ACTION_VIEW, searchUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (launchActivity(fallback)) {
            ExecutionResult(true, "Busqueda YouTube (generico): $rawQuery")
        } else {
            ExecutionResult(false, "No se pudo abrir YouTube para buscar '$rawQuery'")
        }
    }

    private fun launchActivity(intent: Intent): Boolean {
        val accService = TvControlAccessibilityService.instance
        if (accService != null && accService.launchActivitySafe(intent)) {
            return true
        }
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            true
        } catch (ex: Exception) {
            Log.e(TAG, "Error lanzando actividad desde Context", ex)
            false
        }
    }

    companion object {
        private const val TAG = "CommandExecutor"
        private const val DEFAULT_STEP = 3
    }
}
