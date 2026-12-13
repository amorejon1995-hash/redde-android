package com.onyx.app.localization

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.3.127 — Spanish: the fourth language choice, the main surfaces
 * translated, and the plain fallbacks (an untranslated key stays English,
 * never blank; French is untouched).
 */
class Spanish127Test {

    private val spanish: Locale = Locale.forLanguageTag("es")

    @Test
    fun `espanol is a choice with its own endonym and locale`() {
        assertTrue("es" in OnyxLanguage.choices)
        assertEquals("Español", OnyxLanguage.label("es"))
        assertEquals("es", OnyxLanguage.normalize("es"))
        OnyxLanguage.apply("es")
        try {
            assertEquals("es", OnyxLanguage.preferred.language)
        } finally {
            OnyxLanguage.apply("system")
        }
    }

    @Test
    fun `the main surfaces and the new ones translate`() {
        assertEquals("Hoy", OnyxLocalization.translate("Today", spanish))
        assertEquals("Ajustes", OnyxLocalization.translate("Settings", spanish))
        assertEquals("Bandeja de entrada", OnyxLocalization.translate("Inbox", spanish))
        assertEquals("Importante", OnyxLocalization.translate("Important", spanish))
        assertEquals("Necesita respuesta", OnyxLocalization.translate("Needs Reply", spanish))
        assertEquals("Lo que viene", OnyxLocalization.translate("Coming Up", spanish))
        assertEquals("Ingredientes", OnyxLocalization.translate("Ingredients", spanish))
        assertEquals("A continuación", OnyxLocalization.translate("Up Next", spanish))
        assertEquals("Sistema", OnyxLocalization.translate("System", spanish))
    }

    @Test
    fun `an untranslated key falls back to english, never blank`() {
        val key = "Some string nobody translated 127"
        assertEquals(key, OnyxLocalization.translate(key, spanish))
    }

    @Test
    fun `french still reads french and english still reads english`() {
        assertEquals("Aujourd’hui", OnyxLocalization.translate("Today", Locale.FRANCE))
        assertEquals("Today", OnyxLocalization.translate("Today", Locale.ENGLISH))
        assertTrue(OnyxLocalization.isSpanish(spanish))
    }
}
