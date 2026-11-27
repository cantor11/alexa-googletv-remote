package com.panasonictv.remote.model

import com.google.gson.annotations.SerializedName

data class TvCommand(
    val action: String = "",
    val step: Int? = null,
    val percent: Int? = null,
    val app: String? = null,
    val query: String? = null,
    @SerializedName("cmd_id")
    val cmdId: String? = null,
    val ts: Long? = null
)

data class TvStatus(
    val online: Boolean,
    val model: String? = null,
    val accessibilityEnabled: Boolean = false,
    val volume: Int? = null,
    val maxVolume: Int? = null,
    val volumePercent: Int? = null,
    val muted: Boolean? = null,
    val reason: String? = null,
    val ts: Long = System.currentTimeMillis() / 1000L
)

data class CommandAck(
    @SerializedName("cmd_id")
    val cmdId: String?,
    val action: String,
    val ok: Boolean,
    val detail: String,
    val ts: Long = System.currentTimeMillis() / 1000L
)

data class ExecutionResult(
    val ok: Boolean,
    val detail: String
)
