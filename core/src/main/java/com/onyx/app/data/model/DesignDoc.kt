package com.onyx.app.data.model

/**
 * **Designs in the chat** (Redde 2.8; `Echo/Models/DesignDoc.swift`): an agent
 * that builds a page — a ticket, a card, a poster — sends it as a file or a
 * code block, and Redde draws it in the chat instead of showing its code, with
 * a front and a back when it has them. A code block reaches nothing outside
 * itself (the [sealed] policy); a file is its own and loads what it names.
 */
object DesignDoc {
    /** The file kinds a design comes as. */
    val fileExts: Set<String> = setOf("html", "htm", "xhtml", "svg")

    fun isDesignFile(filename: String): Boolean =
        filename.substringAfterLast('.', "").lowercase() in fileExts

    fun isSVG(filename: String): Boolean =
        filename.substringAfterLast('.', "").lowercase() == "svg"

    private fun isSVGBlock(language: String?, code: String): Boolean =
        (language?.lowercase() in setOf("svg", "xml")) && code.contains("<svg")

    private fun isWholePage(language: String?, code: String): Boolean {
        if (language?.lowercase() !in setOf("html", "htm", "xhtml")) return false
        val head = code.trimStart().take(300).lowercase()
        return head.startsWith("<!doctype html") || head.startsWith("<html") || head.startsWith("<body")
    }

    /**
     * Whether a code block is drawn in place of its code: true, drawn; false,
     * shown as code with a button to draw it (an HTML fragment, whose code
     * stays readable); null, not a design at all.
     */
    fun opensDrawn(language: String?, code: String): Boolean? = when {
        isSVGBlock(language, code) -> true
        isWholePage(language, code) -> true
        language?.lowercase() in setOf("html", "htm", "xhtml") -> false
        else -> null
    }

    /** A standalone page from a design file's own words (it loads what it names). */
    fun pageForFile(filename: String, text: String): String =
        if (isSVG(filename)) pageSvg(text) else text

    /** A design that came as a code block, sealed in its own page. */
    fun pageForBlock(language: String?, code: String): String {
        if (isSVGBlock(language, code)) return pageSvg(code, sealed = true)
        val body = if (isWholePage(language, code)) code
        else "<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\"></head><body>$code</body></html>"
        val head = Regex("(?i)<head(\\s[^>]*)?>").find(body)
        return if (head != null) {
            body.substring(0, head.range.last + 1) + sealed + body.substring(head.range.last + 1)
        } else {
            sealed + body
        }
    }

    /** An SVG on its own page: sized to its drawing, in the page's colours. */
    fun pageSvg(svg: String, sealed: Boolean = false): String {
        var body = svg
        val prolog = Regex("^\\s*<\\?xml[\\s\\S]*?\\?>").find(body)
        if (prolog != null) body = body.substring(prolog.range.last + 1)
        body = body.replace(Regex("<!DOCTYPE[^>]*>"), "")
        val start = body.indexOf("<svg")
        if (start < 0) return body
        val tagEnd = body.indexOf('>', start)
        if (tagEnd < 0) return body
        val tag = body.substring(start, tagEnd + 1)
        if (!tag.contains(Regex("\\bwidth\\s*="))) {
            val viewBox = Regex("viewBox\\s*=\\s*\"([^\"]+)\"").find(tag)?.groupValues?.get(1)
            val width = viewBox?.trim()?.split(Regex("\\s+"))?.getOrNull(2)
            if (width != null) {
                body = body.substring(0, tagEnd) + " width=\"$width\"" + body.substring(tagEnd)
            }
        }
        return "<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\">" + (if (sealed) sealed else "") +
            "<style>html,body{margin:0}svg{display:block;max-width:100%;height:auto}</style></head><body>$body</body></html>"
    }

    /**
     * A code block reaches nothing outside itself: its images, fonts and
     * scripts are its own, written inline, as a reply's diagram is.
     */
    const val sealed: String =
        "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src data: blob:; media-src data: blob:; font-src data:; style-src 'unsafe-inline'; script-src 'unsafe-inline'\">"

    // MARK: Front and back

    enum class Side { FRONT, BACK }

    /** The side a file's name says it is (`ticket-front.svg`, `Back.html`), if it says. */
    fun sideOf(filename: String): Side? {
        val stem = filename.substringBeforeLast('.', filename).lowercase()
        val words = stem.split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
        if ("front" in words) return Side.FRONT
        if ("back" in words) return Side.BACK
        return null
    }

    /**
     * A reply's pages as they are shown: a front and a back of one design as
     * one group, the front first; every other page on its own, in order.
     */
    fun <T> groups(pages: List<T>, name: (T) -> String): List<List<T>> {
        fun base(page: T): String {
            val stem = name(page).substringBeforeLast('.', name(page)).lowercase()
            return stem.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() && it != "front" && it != "back" }
                .joinToString(" ")
        }
        val groups = mutableListOf<List<T>>()
        val used = mutableSetOf<Int>()
        for (i in pages.indices) {
            if (i in used) continue
            val page = pages[i]
            val side = sideOf(name(page))
            if (side == null) {
                groups += listOf(page); continue
            }
            val other = if (side == Side.FRONT) Side.BACK else Side.FRONT
            val candidates = pages.indices.filter { it !in used && it != i && sideOf(name(pages[it])) == other }
            val j = candidates.firstOrNull { base(pages[it]) == base(page) }
                ?: (if (candidates.size == 1) candidates[0] else null)
            if (j == null) {
                groups += listOf(page); used += i; continue
            }
            used += i; used += j
            groups += if (side == Side.FRONT) listOf(page, pages[j]) else listOf(pages[j], page)
        }
        return groups
    }

    /**
     * In the page's own world, out of its reach: finds a design's front and
     * back (an element whose id, class or `data-side` says `front`, and another
     * `back`), shows one of them at a time when asked (`__reddeSide`), and fits
     * a page wider than the reply (`__reddeFit`). The reference's script, with
     * its one platform call (the sides message handler) left inert — the app
     * asks `__reddeSides()` itself.
     */
    const val SCRIPT: String = """
(function(){
  var found = null, shown = -1, stacked = true, started = false;
  function words(el) {
    return ((el.id || '') + ' ' + (el.getAttribute('class') || '') + ' ' + (el.getAttribute('data-side') || '')).toLowerCase();
  }
  function has(el, w) { return new RegExp('(^|[^a-z])' + w + '($|[^a-z])').test(words(el)); }
  function find() {
    if (!document.body) return null;
    var all = document.body.querySelectorAll('[id],[class],[data-side]'), front = null, back = null;
    for (var i = 0; i < all.length && !(front && back); i++) {
      if (!front && has(all[i], 'front')) front = all[i];
      else if (!back && has(all[i], 'back')) back = all[i];
    }
    if (!front || !back || front.contains(back) || back.contains(front)) return null;
    var a = front.getBoundingClientRect();
    if (a.width < 24 || a.height < 24) return null;
    return [front, back];
  }
  function fit() {
    var root = document.documentElement;
    root.style.zoom = '';
    var w = root.scrollWidth, room = window.innerWidth;
    if (room > 0 && w > room + 1) root.style.zoom = String(Math.max(0.5, room / w));
  }
  function restore(el) {
    if (el.__reddeStyle === undefined) el.__reddeStyle = el.getAttribute('style');
    if (el.__reddeStyle === null) el.removeAttribute('style'); else el.setAttribute('style', el.__reddeStyle);
  }
  function start() {
    if (started) return;
    started = true;
    found = find();
    if (found) {
      var a = found[0].getBoundingClientRect(), b = found[1].getBoundingClientRect();
      var x = Math.max(0, Math.min(a.right, b.right) - Math.max(a.left, b.left));
      var y = Math.max(0, Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top));
      stacked = !(x * y > 0.5 * a.width * a.height);
    }
    fit();
  }
  window.__reddeSides = function () { start(); return found ? 2 : 0; };
  window.__reddeSide = function (i) {
    start();
    if (!found) return;
    shown = i;
    found.forEach(function (el, k) {
      restore(el);
      if (i >= 0 && k !== i) { el.style.setProperty('display', 'none', 'important'); return; }
      if (i >= 0 && !stacked) {
        el.style.setProperty('transform', 'none', 'important');
        el.style.setProperty('backface-visibility', 'visible', 'important');
        el.style.setProperty('-webkit-backface-visibility', 'visible', 'important');
      }
    });
    fit();
  };
  window.__reddeFit = function () { fit(); };
  if (document.readyState === 'complete') start(); else addEventListener('load', start);
})();
"""
}
