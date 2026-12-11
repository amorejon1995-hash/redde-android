package com.onyx.app.ui.browser

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **Le registre du coffre, un champ à la fois** (Redde 1.3.113, audit de Claude).
 *
 * Avant, un seul registre accumulait toute la session de conduite : courriel, Tab,
 * mot de passe — et la restitution proposait d'enregistrer `courriel + mot de passe`
 * comme le mot de passe, et proposait même après une simple recherche. Deux règles
 * sont verrouillées ici : le registre appartient au **champ courant** (un tap, un
 * Tab, un Enter le vide), et l'offre exige le **fait mesuré par le serveur** — la
 * page tient un champ `type=password` — jamais une inférence.
 */
class VaultRegisterTest {

    // MARK: - Le registre

    @Test
    fun `le registre tient ce que le champ a recu`() {
        val register = VaultRegister()
        register.append("mot")
        register.append("depasse")
        assertEquals("motdepasse", register.value)
    }

    @Test
    fun `un effacement retire son caractere`() {
        val register = VaultRegister()
        register.append("abc")
        register.backspace()
        assertEquals("ab", register.value)
        register.backspace()
        register.backspace()
        register.backspace() // vide : rien à retirer, rien ne casse
        assertEquals("", register.value)
    }

    @Test
    fun `changer de champ vide le registre - le cas de l audit`() {
        val register = VaultRegister()
        register.append("alfredo@example.com") // le champ du courriel
        register.fieldChanged() // Tab vers le mot de passe
        register.append("xyzw1234") // le champ du mot de passe
        // Ce qui serait offert au coffre : le mot de passe seul, jamais la concaténation.
        assertEquals("xyzw1234", register.value)
    }

    @Test
    fun `une nouvelle prise en main repart de zero`() {
        val register = VaultRegister()
        register.append("ancien")
        register.clear()
        assertTrue(register.isEmpty)
    }

    // MARK: - La décision d'offre

    @Test
    fun `l offre exige un champ de mot de passe mesure`() {
        assertNull("pas de champ de mot de passe : pas d'offre", VaultOffer.offerHost("recherche", false, false, "exemple.com", "exemple.com"))
        assertNull("rien de tapé : pas d'offre", VaultOffer.offerHost("", true, true, "exemple.com", "exemple.com"))
        assertNull("aucun hôte connu : pas d'offre", VaultOffer.offerHost("secret", true, true, "", ""))
    }

    @Test
    fun `un courriel tape sur une page de login ne devient pas un mot de passe`() {
        // La page tient bien un champ de mot de passe, mais le champ où la session
        // s'est terminée est celui du courriel : la présence ne suffit pas, il faut
        // que **ce champ-là** soit celui du mot de passe (focus mesuré du plugin).
        assertNull(
            VaultOffer.offerHost("alfredo@example.com", true, false, "facebook.com", "facebook.com"),
        )
        assertEquals(
            "le même texte, session finie dans le champ de mot de passe : l'offre passe",
            "facebook.com",
            VaultOffer.offerHost("xyzw1234", true, true, "facebook.com", "facebook.com"),
        )
    }

    @Test
    fun `l hote des faits gagne sur celui du cadre`() {
        assertEquals(
            "banque.example",
            VaultOffer.offerHost("secret", true, true, "banque.example", "cadre.example"),
        )
        assertEquals(
            "le cadre sert de repli",
            "cadre.example",
            VaultOffer.offerHost("secret", true, true, "", "cadre.example"),
        )
    }

    // MARK: - Les verrous de source

    @Test
    fun `l ecran attend les faits avant d offrir, et le client les lit`() {
        val ecran = File("src/main/java/com/onyx/app/ui/browser/BrowserScreen.kt").readText()
        val client = File("../core/src/main/java/com/onyx/app/data/net/BrowserScreenClient.kt").readText()
        assertTrue(
            "les faits du takeover_done sont livrés à l'écran, focus du champ compris",
            client.contains("facts.bool(\"hasPassword\") ?: false") &&
                client.contains("facts.bool(\"passwordFocused\") ?: false"),
        )
        assertTrue(
            "l'écran décide sur les faits, pas au geste",
            ecran.contains("onTakeoverFacts(factsHost, hasPassword, passwordFocused)"),
        )
        assertTrue("le registre change de champ avec la conduite", ecran.contains("register.fieldChanged()"))
        assertTrue("la frappe alimente le registre du champ", ecran.contains("register.append(input.text)"))
        assertTrue("l'ancien registre de session a disparu", !ecran.contains("typed.append"))
    }
}
