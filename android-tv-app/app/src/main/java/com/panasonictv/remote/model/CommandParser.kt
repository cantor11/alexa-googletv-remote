package com.panasonictv.remote.model

import com.google.gson.Gson
import com.google.gson.JsonSyntaxException

sealed class ParseOutcome {
    data class Valid(val command: TvCommand) : ParseOutcome()
    data class Ignored(val reason: String) : ParseOutcome()
    data class Invalid(val reason: String) : ParseOutcome()
}

class CommandParser(
    private val gson: Gson = Gson(),
    private val maxAgeSeconds: Long = DEFAULT_MAX_AGE_SECONDS,
    private val maxFutureSkewSeconds: Long = DEFAULT_MAX_FUTURE_SKEW_SECONDS,
    private val dedupCapacity: Int = DEFAULT_DEDUP_CAPACITY
) {
    private val lock = Any()
    private val recentCmdIds = LinkedHashSet<String>()

    fun parse(rawJson: String, nowEpochSeconds: Long = System.currentTimeMillis() / 1000L): ParseOutcome {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return ParseOutcome.Invalid("Payload vacio")
        }

        val parsed = try {
            gson.fromJson(trimmed, TvCommand::class.java)
        } catch (ex: JsonSyntaxException) {
            return ParseOutcome.Invalid("JSON invalido: ${ex.message}")
        } catch (ex: Exception) {
            return ParseOutcome.Invalid("Error parseando comando: ${ex.message}")
        } ?: return ParseOutcome.Invalid("Comando nulo")

        val normalizedAction = parsed.action.trim().lowercase()
        if (normalizedAction.isEmpty()) {
            return ParseOutcome.Invalid("Campo 'action' ausente o vacio")
        }

        val ts = parsed.ts
        if (ts != null && ts > 0L) {
            val age = nowEpochSeconds - ts
            if (age > maxAgeSeconds) {
                return ParseOutcome.Ignored("Comando expirado (${age}s)")
            }
            if (age < -maxFutureSkewSeconds) {
                return ParseOutcome.Ignored("Timestamp futuro invalido (${-age}s)")
            }
        }

        val cleanCmdId = parsed.cmdId?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanCmdId != null && isDuplicateAndRecord(cleanCmdId)) {
            return ParseOutcome.Ignored("Comando duplicado ($cleanCmdId)")
        }

        val sanitized = parsed.copy(
            action = normalizedAction,
            step = parsed.step?.coerceIn(1, 15),
            percent = parsed.percent?.coerceIn(0, 100),
            app = parsed.app?.trim()?.takeIf { it.isNotEmpty() },
            query = parsed.query?.trim()?.takeIf { it.isNotEmpty() },
            cmdId = cleanCmdId
        )
        return ParseOutcome.Valid(sanitized)
    }

    private fun isDuplicateAndRecord(cmdId: String): Boolean = synchronized(lock) {
        if (recentCmdIds.contains(cmdId)) {
            return@synchronized true
        }
        recentCmdIds.add(cmdId)
        while (recentCmdIds.size > dedupCapacity) {
            val oldest = recentCmdIds.iterator().next()
            recentCmdIds.remove(oldest)
        }
        return@synchronized false
    }

    companion object {
        const val DEFAULT_MAX_AGE_SECONDS = 30L
        const val DEFAULT_MAX_FUTURE_SKEW_SECONDS = 60L
        const val DEFAULT_DEDUP_CAPACITY = 64
    }
}
