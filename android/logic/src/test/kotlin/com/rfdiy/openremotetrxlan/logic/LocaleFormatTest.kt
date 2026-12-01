// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import java.time.ZoneOffset
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Formats de la langue CHOISIE (cahier de la traduction § 3.5, lot T7) : séparateur décimal, dates, fréquences. */
class LocaleFormatTest {
    private val nov20 = 1_795_183_385_000L   // 2026-11-20 14:03:05 UTC

    private fun <T> inLang(lang: String, block: () -> T): T {
        Tr.lang = lang
        try { return block() } finally { Tr.lang = "fr" }
    }

    @Test
    fun `decimal - virgule en francais, allemand, espagnol, point en anglais`() {
        assertEquals("3,46", inLang("fr") { Format.decimal(3.456, 2) })
        assertEquals("3.46", inLang("en") { Format.decimal(3.456, 2) })
        assertEquals("3,46", inLang("de") { Format.decimal(3.456, 2) })
        assertEquals("3,46", inLang("es") { Format.decimal(3.456, 2) })
        assertEquals("-2.5", inLang("en") { Format.decimal(-2.5) })
        assertEquals("-2,5", inLang("de") { Format.decimal(-2.5) })
        assertEquals("6", inLang("de") { Format.decimal(6.0) })
        assertEquals("4,4", inLang("fr") { Format.localize("4.4") })
    }

    @Test
    fun `decimal - le telephone n'y change rien`() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("1.50", inLang("en") { Format.decimal(1.5, 2) })
            Locale.setDefault(Locale.US)
            assertEquals("1,50", inLang("fr") { Format.decimal(1.5, 2) })
        } finally { Locale.setDefault(before) }
    }

    @Test
    fun `textes affiches - TOS, dB, kHz suivent la langue`() {
        assertEquals("1,35", SwrUi.swrText(1.35))
        assertEquals("1.35", inLang("en") { SwrUi.swrText(1.35) })
        assertEquals("+7,5 dB", FreeDvs.db(7.5))
        assertEquals("+7.5 dB", inLang("en") { FreeDvs.db(7.5) })
        assertEquals("14236,0 kHz", FreeDvActivities.freqText(14_236_000))
        assertEquals("14236.0 kHz", inLang("en") { FreeDvActivities.freqText(14_236_000) })
        assertEquals("REF +2,5", inLang("de") { HfScope.refLabel(2.5) })
        assertEquals("REF +2.5", inLang("en") { HfScope.refLabel(2.5) })
        assertEquals("14 074,00 kHz", Car.frequency(14_074_000))
        assertEquals("14 074.00 kHz", inLang("en") { Car.frequency(14_074_000) })
    }

    @Test
    fun `frequences au format radio - inchangees dans toutes les langues`() {
        for (lang in Tr.LANGS) inLang(lang) {
            assertEquals("14 074 000 Hz", Format.frequency(14_074_000))
            assertEquals("27.430.00", Car.carFrequency(27_430_000))
        }
    }

    @Test
    fun `dates - format de la langue choisie`() {
        assertEquals("20/11/2026 14:03:05", inLang("fr") { Format.dateTime(nov20, ZoneOffset.UTC) })
        assertEquals("20/11/2026 14:03:05", inLang("en") { Format.dateTime(nov20, ZoneOffset.UTC) })
        assertEquals("20.11.2026 14:03:05", inLang("de") { Format.dateTime(nov20, ZoneOffset.UTC) })
        assertEquals("20/11 14:03:05", inLang("es") { Format.dayTime(nov20, ZoneOffset.UTC) })
        assertEquals("20.11. 14:03:05", inLang("de") { Format.dayTime(nov20, ZoneOffset.UTC) })
        assertEquals(Locale.GERMANY, inLang("de") { Tr.locale })
        assertEquals(Locale.UK, inLang("en") { Tr.locale })
        assertEquals(Locale.FRANCE, inLang(Tr.PSEUDO) { Tr.locale })
    }

    @Test
    fun `portugais du Bresil - virgule, dates, pluriel, langue du telephone`() {
        assertEquals("3,46", inLang("pt") { Format.decimal(3.456, 2) })
        assertEquals("20/11/2026 14:03:05", inLang("pt") { Format.dateTime(nov20, ZoneOffset.UTC) })
        assertEquals(Locale.forLanguageTag("pt-BR"), inLang("pt") { Tr.locale })
        // 0 et 1 au singulier, comme en français ; 0 au pluriel en anglais
        assertEquals(inLang("pt") { Tr.t("clusterstatus.rate_10min_one", "n" to 0) }, inLang("pt") { Tr.plural("clusterstatus.rate_10min", 0) })
        assertEquals(inLang("pt") { Tr.t("clusterstatus.rate_10min_other", "n" to 2) }, inLang("pt") { Tr.plural("clusterstatus.rate_10min", 2) })
        assertEquals(inLang("en") { Tr.t("clusterstatus.rate_10min_other", "n" to 0) }, inLang("en") { Tr.plural("clusterstatus.rate_10min", 0) })
        // Téléphone en portugais (Brésil ou Portugal) : portugais du Brésil
        assertEquals("pt", Tr.chooseLang(null, listOf("pt-BR")))
        assertEquals("pt", Tr.chooseLang(null, listOf("pt-PT", "en-GB")))
    }

    @Test
    fun `japonais - point decimal, dates annee d'abord, pas de pluriel`() {
        assertEquals("3.46", inLang("ja") { Format.decimal(3.456, 2) })
        assertEquals("2026/11/20 14:03:05", inLang("ja") { Format.dateTime(nov20, ZoneOffset.UTC) })
        assertEquals("11/20 14:03:05", inLang("ja") { Format.dayTime(nov20, ZoneOffset.UTC) })
        assertEquals(Locale.JAPAN, inLang("ja") { Tr.locale })
        for (n in listOf(0, 1, 2)) {
            assertEquals(inLang("ja") { Tr.t("clusterstatus.rate_10min_other", "n" to n) }, inLang("ja") { Tr.plural("clusterstatus.rate_10min", n) })
        }
        assertEquals("ja", Tr.chooseLang(null, listOf("ja-JP")))
        for (lang in Tr.LANGS) inLang(lang) { assertEquals("14 074 000 Hz", Format.frequency(14_074_000)) }
    }

    @Test
    fun `fenetre de la traduction japonaise - premiere fois, textes changes, jamais en emission`() {
        val sig = Tr.signature("ja")
        assertTrue(AvisTraduction.aMontrer("ja", null, emission = false))           // première utilisation
        assertTrue(AvisTraduction.aMontrer("ja", "ancienne", emission = false))     // textes japonais changés
        assertFalse(AvisTraduction.aMontrer("ja", sig, emission = false))           // déjà vue pour ces textes
        assertFalse(AvisTraduction.aMontrer("ja", null, emission = true))           // jamais pendant une émission
        for (lang in Tr.LANGS - "ja") assertFalse(AvisTraduction.aMontrer(lang, null, emission = false))
        assertEquals(sig, Tr.signature("ja"))
        assertNotEquals(sig, Tr.signature("fr"))
    }
}
