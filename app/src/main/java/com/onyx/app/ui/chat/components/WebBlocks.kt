package com.onyx.app.ui.chat.components

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.onyx.app.data.local.ArtifactStorage
import com.onyx.app.data.model.ReactArtifact
import com.onyx.app.data.model.WebLibraries
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONObject

/**
 * **The live web blocks** (1.3.127): what the reference draws with its bundled
 * libraries — a React component (```jsx) and an HTML page that names a library
 * Redde carries (Chart.js, D3…). The libraries are the app's own copies
 * (`assets/rich/artifacts/`, [WebLibraries]); the pages load **nothing** from
 * the web — every other request is answered empty — and a component's
 * `window.storage` is served by the app ([ArtifactStorage]).
 *
 * This is a deliberate step beyond the sealed agent pages ([com.onyx.app.ui.rich.AgentPageBlock],
 * where no page script runs): a page that names a carried library is drawn
 * live, as the reference draws it, because its scripts are the point (a chart
 * is drawn by one). Its world is still fenced: the bundled libraries, its own
 * inline code, no network, and a content policy that says so.
 */

/** A ```jsx/```tsx block that stands alone: the component, drawn live. */
@Composable
fun ArtifactBlock(code: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val storage = remember { ArtifactStorage(File(context.filesDir, "ArtifactStorage")) }
    var height by remember(code) { mutableIntStateOf(280) }
    val holder = remember(code) { mutableStateOf<WebView?>(null) }
    SealedPage(
        html = remember(code) { ReactArtifact.page(code) },
        heightDp = height,
        onHeight = { height = it },
        modifier = modifier,
        extraInterfaces = mapOf(
            "ReddeStorage" to object {
                @JavascriptInterface
                fun post(fields: String, id: String, space: String) {
                    val body = runCatching { Json.parseToJsonElement(fields) }.getOrNull()
                    val answer = storage.answer(body ?: JsonObject(emptyMap()), space.ifEmpty { null })
                    val view = holder.value ?: return
                    view.post {
                        view.evaluateJavascript(
                            "window.__reddeStorageReply && window.__reddeStorageReply(" +
                                JSONObject.quote(id) + ", " + answer.toString() + ")",
                            null,
                        )
                    }
                }
            },
        ),
        onWebView = { holder.value = it },
    )
}

/** An ```html block that names a carried library: the page, drawn live with the local copies. */
@Composable
fun LivePageBlock(html: String, modifier: Modifier = Modifier) {
    var height by remember(html) { mutableIntStateOf(280) }
    val page = remember(html) {
        val local = WebLibraries.local(html)
        val policy = "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; " +
            "script-src 'unsafe-inline' 'unsafe-eval' file:; style-src 'unsafe-inline' file:; " +
            "img-src data: file: blob:; font-src file: data:; connect-src 'none'\">"
        val withPolicy = Regex("""<head(\s[^>]*)?>""", RegexOption.IGNORE_CASE).find(local)?.let { head ->
            local.substring(0, head.range.last + 1) + policy + local.substring(head.range.last + 1)
        } ?: policy + local
        // The size report the sealed pages use, so the block takes its page's height.
        if (withPolicy.contains("</body>", ignoreCase = true)) {
            withPolicy.replace(Regex("""</body>""", RegexOption.IGNORE_CASE), ReactArtifact.SIZE_SCRIPT + "</body>")
        } else {
            withPolicy + ReactArtifact.SIZE_SCRIPT
        }
    }
    SealedPage(html = page, heightDp = height, onHeight = { height = it }, modifier = modifier)
}

/**
 * One web view for a live block: the app's assets as its whole world (any
 * other request is answered empty), the `Onyx` size bridge the pages report
 * through, and the block's extra bridges.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SealedPage(
    html: String,
    heightDp: Int,
    onHeight: (Int) -> Unit,
    modifier: Modifier = Modifier,
    extraInterfaces: Map<String, Any> = emptyMap(),
    onWebView: ((WebView) -> Unit)? = null,
) {
    AndroidView(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp.dp.coerceIn(80.dp, 1200.dp)),
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                        val url = request?.url?.toString() ?: return null
                        if (url.startsWith("file:///android_asset/") || url.startsWith("about:") || url.startsWith("data:")) {
                            return null
                        }
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }

                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                }
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun postMessage(text: String) {
                            val message = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                            if (message["type"]?.jsonPrimitive?.contentOrNull == "size") {
                                val measured = message["height"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.toInt() ?: return
                                post { onHeight(measured) }
                            }
                        }
                    },
                    "Onyx",
                )
                extraInterfaces.forEach { (name, bridge) -> addJavascriptInterface(bridge, name) }
                onWebView?.invoke(this)
                loadDataWithBaseURL("file:///android_asset/rich/", html, "text/html", "utf-8", null)
            }
        },
        onRelease = { view ->
            view.stopLoading()
            view.destroy()
        },
    )
}
