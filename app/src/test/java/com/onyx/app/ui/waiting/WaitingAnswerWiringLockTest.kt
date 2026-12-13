package com.onyx.app.ui.waiting

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **The Waiting answer wiring lock (1.3.122, #37).** The defect was a dead
 * end of wiring, not of logic: the listing counted a pending approval, and
 * no surface anywhere could answer it — the page's only gesture opened a
 * conversation the phone might not even have. This lock reads the three
 * call sites and fails on the pre-#37 tree: the page must offer Approve /
 * Deny on the card itself, the view model must answer through the
 * notification answerer (the one machinery that resumes a foreign session
 * and checks the command's digest), and the chats list's « Waiting for you »
 * filter must receive the server's asks as its own rows.
 */
class WaitingAnswerWiringLockTest {

    private fun source(path: String): String =
        listOf(File(path), File("../$path")).first { it.isFile }.readText()

    @Test
    fun `the waiting card answers an approval where it stands`() {
        val screen = source("app/src/main/java/com/onyx/app/ui/waiting/WaitingScreen.kt")
        assertTrue(
            "AVANT (#37) : the ask card only opened a conversation — nothing answered it",
            screen.contains("onAnswer") && screen.contains("\"Approve\"") && screen.contains("\"Deny\""),
        )
        val viewModel = source("app/src/main/java/com/onyx/app/ui/waiting/WaitingViewModel.kt")
        assertTrue(
            "the view model must answer through PushAnswerer, the digest-checked path",
            viewModel.contains("PushAnswerer") && viewModel.contains("fun answer("),
        )
    }

    @Test
    fun `the waiting filter receives the asks as rows`() {
        val host = source("app/src/main/java/com/onyx/app/ui/sidebar/ChatSidebarHost.kt")
        assertTrue(
            "the sidebar host must merge the ask rows into the WAITING filter",
            host.contains("sidebarAskRows") && host.contains("isSidebarAskRow"),
        )
        val app = source("app/src/main/java/com/onyx/app/ui/OnyxApp.kt")
        assertTrue(
            "the app must hand the waiting asks to the sidebar",
            app.contains("waitingAsks = waitingForRows.asks"),
        )
    }

    @Test
    fun `the follow-up ask rides the session and keeps its failure`() {
        val viewModel = source("app/src/main/java/com/onyx/app/ui/chat/ChatViewModel.kt")
        assertTrue(
            "AVANT (#38) : the follow-up ask went out anonymous and its failure was swallowed",
            viewModel.contains("FollowUpAsk.buildRequest") && viewModel.contains("followUpsFailure"),
        )
    }
}
