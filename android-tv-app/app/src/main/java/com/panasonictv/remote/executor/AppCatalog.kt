package com.panasonictv.remote.executor

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.text.Normalizer

object AppCatalog {

    private val packageMap: Map<String, List<String>> = mapOf(
        "youtube" to listOf(
            "com.google.android.youtube.tv",
            "com.teamsmart.videomanager.tv",
            "com.liskovsoft.smarttubetv.beta",
            "com.google.android.youtube"
        ),
        "netflix" to listOf(
            "com.netflix.ninja",
            "com.netflix.mediaclient"
        ),
        "prime_video" to listOf(
            "com.amazon.amazonvideo.livingroom",
            "com.amazon.avod.thirdpartyclient"
        ),
        "disney_plus" to listOf(
            "com.disney.disneyplus"
        ),
        "spotify" to listOf(
            "com.spotify.tv.android",
            "com.spotify.music"
        ),
        "max" to listOf(
            "com.wbd.stream",
            "com.hbo.hbonow",
            "com.hbo.max"
        ),
        "twitch" to listOf(
            "tv.twitch.android.app"
        ),
        "plex" to listOf(
            "com.plexapp.android"
        ),
        "apple_tv" to listOf(
            "com.apple.atve.androidtv.appletv",
            "com.apple.atve.sony.appletv"
        ),
        "paramount_plus" to listOf(
            "com.cbs.ott",
            "com.cbs.ca"
        ),
        "crunchyroll" to listOf(
            "com.crunchyroll.crunchyroid"
        ),
        "kodi" to listOf(
            "org.xbmc.kodi"
        ),
        "smarttube" to listOf(
            "com.teamsmart.videomanager.tv",
            "com.liskovsoft.smarttubetv.beta",
            "com.liskovsoft.smarttubetv"
        ),
        "pluto_tv" to listOf(
            "tv.pluto.android"
        ),
        "vix" to listOf(
            "com.univision.prendetv"
        ),
        "mercado_play" to listOf(
            "com.mercadolibre"
        ),
        "tubi" to listOf(
            "com.tubitv"
        ),
        "stremio" to listOf(
            "com.stremio.one"
        )
    )

    private val aliasMap: Map<String, String> = mapOf(
        "youtube" to "youtube",
        "youtubetv" to "youtube",
        "netflix" to "netflix",
        "prime" to "prime_video",
        "primevideo" to "prime_video",
        "amazonprime" to "prime_video",
        "amazonvideo" to "prime_video",
        "disney" to "disney_plus",
        "disneyplus" to "disney_plus",
        "spotify" to "spotify",
        "max" to "max",
        "hbo" to "max",
        "hbomax" to "max",
        "twitch" to "twitch",
        "plex" to "plex",
        "appletv" to "apple_tv",
        "appletvplus" to "apple_tv",
        "paramount" to "paramount_plus",
        "paramountplus" to "paramount_plus",
        "crunchyroll" to "crunchyroll",
        "kodi" to "kodi",
        "smarttube" to "smarttube",
        "pluto" to "pluto_tv",
        "plutotv" to "pluto_tv",
        "vix" to "vix",
        "vixplus" to "vix",
        "mercadoplay" to "mercado_play",
        "tubi" to "tubi",
        "tubitv" to "tubi",
        "stremio" to "stremio",
        "ajustes" to "settings",
        "configuracion" to "settings",
        "settings" to "settings",
        "tvsettings" to "settings"
    )

    fun normalizeKey(raw: String): String {
        val decomposed = Normalizer.normalize(raw.trim().lowercase(), Normalizer.Form.NFD)
        return decomposed.replace(Regex("[^a-z0-9]"), "")
    }

    fun resolveCanonicalId(raw: String): String {
        val normalized = normalizeKey(raw)
        return aliasMap[normalized] ?: raw.trim().lowercase()
    }

    fun candidatePackagesFor(raw: String): List<String> {
        val canonical = resolveCanonicalId(raw)
        return packageMap[canonical].orEmpty()
    }

    fun findLaunchIntent(context: Context, rawAppName: String): Pair<Intent, String>? {
        val pm = context.packageManager

        // 1. Buscar entre paquetes conocidos (Leanback primero, luego Launcher estandar)
        for (pkg in candidatePackagesFor(rawAppName)) {
            val intent = getLaunchIntentForPackage(pm, pkg)
            if (intent != null) {
                return intent to pkg
            }
        }

        // 2. Permitir abrir directamente por package name explicito (ej. com.foo.bar)
        val trimmed = rawAppName.trim()
        if (trimmed.contains(".")) {
            val direct = getLaunchIntentForPackage(pm, trimmed)
            if (direct != null) {
                return direct to trimmed
            }
        }

        // 3. Fallback: buscar por etiqueta visible normalizada entre apps instaladas en el TV
        val targetNorm = normalizeKey(rawAppName)
        if (targetNorm.isEmpty()) return null

        val categories = listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
        for (category in categories) {
            val queryIntent = Intent(Intent.ACTION_MAIN).addCategory(category)
            val resolved = pm.queryIntentActivities(queryIntent, 0)
            for (info in resolved) {
                val label = info.loadLabel(pm)?.toString().orEmpty()
                val labelNorm = normalizeKey(label)
                if (labelNorm == targetNorm || (targetNorm.length >= 3 && labelNorm.contains(targetNorm))) {
                    val pkg = info.activityInfo.packageName
                    val launchIntent = getLaunchIntentForPackage(pm, pkg)
                    if (launchIntent != null) {
                        return launchIntent to pkg
                    }
                }
            }
        }
        return null
    }

    fun getLaunchIntentForPackage(pm: PackageManager, packageName: String): Intent? {
        return pm.getLeanbackLaunchIntentForPackage(packageName)
            ?: pm.getLaunchIntentForPackage(packageName)
    }
}
