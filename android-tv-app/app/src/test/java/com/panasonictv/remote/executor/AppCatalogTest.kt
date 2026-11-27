package com.panasonictv.remote.executor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppCatalogTest {

    @Test
    fun normalizesAccentsAndSpaces() {
        assertEquals("configuracion", AppCatalog.normalizeKey("Configuración "))
        assertEquals("disneyplus", AppCatalog.normalizeKey("Disney+ / Plus".replace(" / ", "")))
        assertEquals("primevideo", AppCatalog.normalizeKey("Prime Video"))
    }

    @Test
    fun resolvesAliasesToCanonicalIdsAndPackages() {
        assertEquals("max", AppCatalog.resolveCanonicalId("HBO Max"))
        assertEquals("prime_video", AppCatalog.resolveCanonicalId("Amazon Prime"))
        assertEquals("settings", AppCatalog.resolveCanonicalId("Configuración"))

        val ytPackages = AppCatalog.candidatePackagesFor("YouTube")
        assertTrue(ytPackages.contains("com.google.android.youtube.tv"))
    }
}
