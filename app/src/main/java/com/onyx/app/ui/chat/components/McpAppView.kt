package com.onyx.app.ui.chat.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.onyx.app.data.model.McpApp
import com.onyx.app.data.model.McpAppBridge
import com.onyx.app.push.McpAppContexts
import com.onyx.app.push.McpAppsModel
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.json.JSONObject

/**
 * **A tool's screen** (1.3.127, MCP Apps): the page the plugin serves for one
 * call, in a web view of its own, under the policy its server declared — the
 * port of the reference's `McpAppView`. The page lives in a sandboxed frame of
 * a host page that only carries its messages to the app and back; the protocol
 * itself is [McpAppBridge]'s. Android differences, both the platform's: the
 * frame's origin is a per-call host (`https://app-….mcp.invalid/`), which is
 * what keeps one screen's storage from another's, and the one web view moves
 * between the reply and the full-screen dialog by leaving one composition
 * before entering the other.
 */
@Composable
fun McpAppView(model: McpAppsModel, call: McpApp.Call, profile: String, modifier: Modifier = Modifier) {
    val theme = LocalOnyxTheme.current
    var screen by remember(call.id) { mutableStateOf<McpApp.Screen?>(null) }
    var failed by remember(call.id) { mutableStateOf<String?>(null) }
    var fullScreen by remember(call.id) { mutableStateOf(false) }
    var heightDp by remember(call.id) { mutableStateOf(280) }

    LaunchedEffect(call.id) {
        val loaded = model.service.screen(profile, call.server, call.uri)
        if (loaded == null) failed = model.service.problem ?: "This screen could not be read."
        else screen = loaded
    }

    when {
        failed != null -> BasicText(
            failed!!,
            style = theme.footnote.copy(color = theme.secondaryText),
            modifier = modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
        screen == null -> Box(modifier = modifier.fillMaxWidth().height(120.dp))
        fullScreen -> Dialog(
            onDismissRequest = { fullScreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            McpWebFrame(
                model = model,
                call = call,
                profile = profile,
                screen = screen!!,
                dark = theme.dark,
                onResize = { heightDp = it },
                onDisplayMode = { wanted ->
                    fullScreen = wanted == "fullscreen"
                    if (fullScreen) "fullscreen" else "inline"
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        else -> McpWebFrame(
            model = model,
            call = call,
            profile = profile,
            screen = screen!!,
            dark = theme.dark,
            onResize = { heightDp = it },
            onDisplayMode = { wanted ->
                fullScreen = wanted == "fullscreen"
                if (fullScreen) "fullscreen" else "inline"
            },
            modifier = modifier.fillMaxWidth().height(heightDp.dp),
        )
    }
}

/** The web view and its bridge, created once per call and torn down with it. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun McpWebFrame(
    model: McpAppsModel,
    call: McpApp.Call,
    profile: String,
    screen: McpApp.Screen,
    dark: Boolean,
    onResize: (Int) -> Unit,
    onDisplayMode: (String) -> String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val holder = remember(call.id) { mutableStateOf<WebView?>(null) }

    val bridge = remember(call.id, screen) {
        val host = object : McpAppBridge.Host {
            override suspend fun callTool(name: String, arguments: JsonElement): JsonElement =
                model.service.call(profile, call.server, name, arguments)

            override suspend fun readResource(uri: String): JsonElement =
                model.service.read(profile, call.server, uri)

            override fun openLink(url: String) {
                if (url.startsWith("https://") || url.startsWith("http://")) {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                }
            }

            override val canSay: Boolean get() = true

            override fun say(text: String): Boolean = model.say(text)

            override fun resize(height: Double) {
                onResize(height.toInt().coerceIn(80, 1200))
            }

            override fun displayMode(wanted: String): String = onDisplayMode(wanted)

            override fun keepContext(text: String) {
                McpAppContexts.keep(model.conversationKey(), text)
            }
        }
        McpAppBridge(
            call = call,
            tool = model.tools.firstOrNull { it.name == call.name },
            initialContext = McpAppBridge.context(
                call = call,
                tool = model.tools.firstOrNull { it.name == call.name },
                dark = dark,
                variables = emptyMap(),
                width = 380.0,
                maxHeight = 1200.0,
                locale = Locale.getDefault().toLanguageTag(),
                timeZone = TimeZone.getDefault().id,
                mobile = true,
            ),
            host = host,
        )
    }

    DisposableEffect(call.id) {
        onDispose {
            scope.launch {
                bridge.teardown()?.let { post -> deliver(holder.value, post) }
            }
            holder.value?.let { webView ->
                (webView.parent as? ViewGroup)?.removeView(webView)
                webView.destroy()
            }
            holder.value = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                }
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun postMessage(text: String) {
                            val message = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: return
                            scope.launch {
                                val posts = bridge.receive(message)
                                posts.forEach { post -> deliver(this@apply, post) }
                            }
                        }
                    },
                    "McpAppNative",
                )
                holder.value = this
                loadDataWithBaseURL(
                    McpHostPage.origin(call),
                    McpHostPage.page(screen, call.tool, dark),
                    "text/html",
                    "utf-8",
                    null,
                )
            }
        },
    )
}

/** Send one host message into the page, through the host page's relay. */
private fun deliver(webView: WebView?, post: JsonObject) {
    val view = webView ?: return
    val text = post.toString()
    view.post {
        view.evaluateJavascript(
            "window.__reddeToPage && window.__reddeToPage(" + JSONObject.quote(text) + ")",
            null,
        )
    }
}

/**
 * The host page around a screen, as the reference builds it: the declared
 * policy over the whole page, the screen framed in a sandboxed iframe (its
 * own policy and Redde's root variables in its prelude), and the relay —
 * the frame's messages up to the app, the app's down to the frame. On
 * Android the native side of the relay is the `McpAppNative` interface,
 * presented to the page under the name the reference's pages expect.
 */
internal object McpHostPage {

    /** A per-call origin: one screen's storage is never another's. */
    fun origin(call: McpApp.Call): String {
        val host = call.id.lowercase().map { if (it.isLetterOrDigit() || it == '-') it else '-' }
            .joinToString("").trim('-').take(40).ifEmpty { "app" }
        return "https://app-$host.mcp.invalid/"
    }

    fun page(screen: McpApp.Screen, title: String, dark: Boolean): String {
        val policy = screen.csp.header
        val framed = framed(screen.html, policy, dark)
        val source = JSONObject.quote(framed)
        val named = title.replace("\"", "").replace("<", "")
        return """
        <!doctype html><html><head><meta charset="utf-8">
        <meta http-equiv="Content-Security-Policy" content="$policy">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <style>html,body{margin:0;padding:0;height:100%;overflow:hidden;background:transparent}
        iframe{border:0;display:block;width:100%;height:100%;background:transparent}</style>
        </head><body><iframe id="page" title="$named" sandbox="allow-scripts allow-same-origin allow-forms"></iframe>
        <script>
        window.webkit = window.webkit || {};
        window.webkit.messageHandlers = { mcpApp: { postMessage: function (t) { try { window.McpAppNative.postMessage(t); } catch (e) {} } } };
        (function () {
          var frame = document.getElementById("page");
          window.addEventListener("message", function (event) {
            if (event.source !== frame.contentWindow) return;
            try { window.webkit.messageHandlers.mcpApp.postMessage(JSON.stringify(event.data)); } catch (e) {}
          });
          window.__reddeToPage = function (text) { if (frame && frame.contentWindow) frame.contentWindow.postMessage(JSON.parse(text), "*"); };
          frame.srcdoc = $source;
        })();
        </script></body></html>
        """.trimIndent()
    }

    /** The screen's own page with its prelude: its policy, and a viewport where it asks for none. */
    private fun framed(doc: String, policy: String, dark: Boolean): String {
        var head = "<meta http-equiv=\"Content-Security-Policy\" content=\"$policy\">" +
            "<style>:root { color-scheme: ${if (dark) "dark" else "light"} }</style>"
        if (!Regex("""<meta[^>]+name\s*=\s*["']?viewport""", RegexOption.IGNORE_CASE).containsMatchIn(doc)) {
            head = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" + head
        }
        val doctype = Regex("""^\s*<!doctype[^>]*>""", RegexOption.IGNORE_CASE).find(doc)
        return if (doctype != null) {
            doc.substring(0, doctype.range.last + 1) + head + doc.substring(doctype.range.last + 1)
        } else {
            head + doc
        }
    }
}
