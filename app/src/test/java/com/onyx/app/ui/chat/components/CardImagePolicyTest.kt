package com.onyx.app.ui.chat.components

import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **L'image d'une carte ne charge pas n'importe quoi** (Redde 1.3.113, audit de Claude).
 *
 * L'adresse vient de la carte de l'agent : ce n'est ni le serveur de la personne, ni
 * son choix. Avant, l'app la chargeait telle quelle — HTTP compris — et lisait tout
 * le corps en mémoire avant de vérifier sa taille, ce qui ne bornait rien. Ici :
 * **HTTPS seulement**, et le plafond de 4 Mo s'applique **pendant** la lecture.
 */
class CardImagePolicyTest {

    @Test
    fun `seul un https avec hote passe`() {
        assertTrue(CardImagePolicy.allows("https://image.tmdb.org/t/p/w500/poster.jpg"))
        assertTrue(CardImagePolicy.allows("HTTPS://cdn.example.com/a.png"))
        assertFalse("le http clair est refuse", CardImagePolicy.allows("http://cdn.example.com/a.png"))
        assertFalse(CardImagePolicy.allows("file:///data/local/tmp/a.png"))
        assertFalse(CardImagePolicy.allows("content://media/a.png"))
        assertFalse(CardImagePolicy.allows("javascript:alert(1)"))
        assertFalse(CardImagePolicy.allows("https://"))
        assertFalse(CardImagePolicy.allows("pas une adresse"))
        assertFalse(CardImagePolicy.allows(null))
        assertFalse(CardImagePolicy.allows(""))
    }

    @Test
    fun `la lecture rend le corps sous le plafond`() {
        val body = ByteArray(1_000) { 7 }
        val read = CardImagePolicy.readCapped(ByteArrayInputStream(body))
        assertEquals(1_000, read?.size)
    }

    @Test
    fun `la lecture s arrete au plafond au lieu de tout avaler`() {
        // Un corps plus grand que le plafond : la lecture le refuse, sans l'avoir tenu entier.
        val body = ByteArray(CardImagePolicy.MAX_BYTES + 1) { 3 }
        assertNull(CardImagePolicy.readCapped(ByteArrayInputStream(body)))
        // Exactement au plafond : accepté.
        val exact = ByteArray(CardImagePolicy.MAX_BYTES) { 3 }
        assertEquals(CardImagePolicy.MAX_BYTES, CardImagePolicy.readCapped(ByteArrayInputStream(exact))?.size)
    }

    @Test
    fun `le chargeur passe par la politique`() {
        val source = File("src/main/java/com/onyx/app/ui/chat/components/CardCommon.kt").readText()
        assertTrue(source.contains("if (!CardImagePolicy.allows(url)) return@LaunchedEffect"))
        assertTrue(source.contains("CardImagePolicy.readCapped(stream)"))
        assertFalse("l'ancien corps entier a disparu", source.contains("stream.readBytes()"))
    }
}
