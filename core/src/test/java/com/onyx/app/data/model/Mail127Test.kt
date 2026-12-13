package com.onyx.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.3.127 (R8) — the mail contract of Redde's plugin, read from its answers:
 * the status with its piles and counts, a page of a pile, and one message.
 * The shapes are those of the plugin's `mail.py` itself.
 */
class Mail127Test {

    private val statusJson = """
        redde-push mail {"accounts":[{"id":"main","name":"Main","address":"a@x.com","provider":"gmail","via":"gmail_api","usable":true,"problem":null,"last_sync":1765000000,"unread":3,"buckets":{"important":2,"needs_reply":1},"piles":{"important":2,"needs_reply":1,"fyi":0,"receipts":0,"notifications":0,"promotions":0,"newsletters":4,"unsorted":5,"p-school":2},"suggestions":[{"id":"s1","why":"Bills from one sender."}]}],
        "setup":{"secrets":[],"providers":["gmail"],"command":true},"triage":"auto","sync_minutes":15,"brief":null,
        "piles":[{"id":"important","about":"What matters","own":false},{"id":"p-school","name":"School","about":"School mail","own":true}]}
    """.trimIndent()

    @Test
    fun `the status reads its accounts, counts, piles and suggestions`() {
        val status = MailParse.status(statusJson)!!
        assertEquals(1, status.accounts.size)
        val account = status.accounts[0]
        assertEquals("a@x.com", account.address)
        assertEquals(3, account.unread)
        assertEquals(2, account.counts["p-school"])
        assertEquals(5, account.counts["unsorted"])
        assertEquals("s1", account.suggestions[0].id)
        assertTrue(status.newer)
        assertEquals("School", status.nameOf("p-school"))
        assertEquals("Needs Reply", status.nameOf("needs_reply"))
        assertEquals("Reply", status.tabOf("needs_reply"))
    }

    @Test
    fun `the offered tabs add unsorted only while mail waits in it`() {
        val status = MailParse.status(statusJson)!!
        val offered = status.offered { bucket -> status.count(bucket) }
        assertTrue("unsorted" in offered)
        assertEquals("p-school", offered[offered.size - 2])
        val empty = status.copy(accounts = status.accounts.map { it.copy(counts = it.counts - "unsorted") })
        assertFalse("unsorted" in empty.offered { bucket -> empty.count(bucket) })
    }

    @Test
    fun `an older plugin without piles reads as the older four`() {
        val old = MailParse.status("""redde-push mail {"accounts":[],"setup":{"command":true}}""")!!
        assertFalse(old.newer)
        assertEquals(MailBucket.older, old.shown)
    }

    @Test
    fun `a page of a pile reads its threads`() {
        val page = MailParse.page(
            """redde-push mail {"account":"main","bucket":"needs_reply","page":0,"more":true,"threads":[
              {"id":"m1","thread":"t1","from":"Ada","address":"ada@x.com","subject":"Hi","snippet":"…","date":1765000000,"unread":true,"bucket":"needs_reply","summary":null,"has_attachments":true,"can_unsubscribe":false,"receipt":false,"flagged":true}]}""",
        )!!
        assertTrue(page.more)
        val thread = page.threads.single()
        assertEquals("m1", thread.id)
        assertTrue(thread.unread)
        assertTrue(thread.hasAttachments)
        assertTrue(thread.flagged)
        assertEquals(1765000000L, thread.date)
    }

    @Test
    fun `one message reads whole, with its attachments and links`() {
        val message = MailParse.message(
            """redde-push mail {"id":"m1","from":"Ada","address":"ada@x.com","to":["b@y.com"],"cc":[],"subject":"Hi","date":1765000000,"text":"Body","links":["https://x.example"],"attachments":[{"name":"a.pdf","size":12}],"can_unsubscribe":true,"unsubscribe":"one_click","message_id":"<m1@x>","html":null}""",
        )!!
        assertEquals("Body", message.text)
        assertEquals(listOf("b@y.com"), message.to)
        assertEquals("a.pdf", message.attachments[0].name)
        assertTrue(message.canUnsubscribe)
    }

    @Test
    fun `an error answer is read as an error, and prose is not a status`() {
        assertEquals("That suggestion isn't open any more.", MailParse.error("""redde-push mail {"error":"That suggestion isn't open any more."}"""))
        assertNull(MailParse.status("the plugin is not installed"))
    }

    @Test
    fun `buckets are the plugin's names or the person's own`() {
        assertTrue(MailBucket.isBucket("needs_reply"))
        assertTrue(MailBucket.isBucket("p-school"))
        assertFalse(MailBucket.isBucket("p-"))
        assertFalse(MailBucket.isBucket("spam"))
        assertTrue(MailBucket.isOwn("p-school"))
    }
}
