package com.onyx.app.data.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Les bibliothèques qu'une page dans une réponse charge depuis le web,
 * servies depuis l'app à la place (1.3.127 ; port
 * d'`Echo/Models/WebLibraries.swift`, amont `750272f`). Une page dans une
 * réponse est scellée : son `<script src="https://cdn…">` ne chargeait jamais,
 * et un graphique écrit de la façon habituelle (Chart.js depuis jsDelivr, D3
 * depuis d3js.org) se dessinait vide. Là où l'app a la bibliothèque
 * (`assets/rich/artifacts`), sa copie est chargée à la place de ce script, et
 * l'`import … from "https://…"` d'un module la prend de là : hors ligne, et
 * rien du web ne s'exécute. Tout ce que la page nomme d'autre reste tel quel,
 * et ne charge toujours pas.
 *
 * Adaptation Android : la base des fichiers est relative (`artifacts/…`), car
 * les pages se chargent avec la base `file:///android_asset/rich/` du moteur
 * de rendu, qui coupe le réseau de toute façon ; la référence iOS passe par
 * son schéma `redde-web://assets/`.
 */
object WebLibraries {
    /** Une bibliothèque que l'app a. */
    data class Library(
        /** Les fichiers qui la chargent, dans l'ordre, sous `rich/` (React avant ce qui en a besoin). */
        val files: List<String>,
        /** À lancer après ses fichiers : ce sur quoi une page qui la charge peut compter. */
        val after: String? = null,
        /** Ce qu'un module importe d'elle (`import * as x`, `import { a }`), en JavaScript. */
        val namespace: String,
        /** Ce que `import x from` donne. */
        val defaultValue: String? = null,
    )

    /** La base des fichiers embarqués, relative à la base du moteur de rendu. */
    const val BASE: String = "artifacts/"

    private const val REACT = "artifacts/react.production.min.js"
    private const val REACT_DOM = "artifacts/react-dom.production.min.js"

    val chartJS: Library = Library(
        files = listOf("artifacts/chart.umd.min.js", "artifacts/page-charts.js"),
        namespace = "Object.assign({ Chart: window.Chart, registerables: [] }, window.Chart)",
        defaultValue = "window.Chart",
    )
    val d3: Library = Library(files = listOf("artifacts/d3.min.js"), namespace = "window.d3")

    /** La bibliothèque qu'est un paquet, par son nom npm (ou cdnjs, ou d'un import nu) et le chemin après. */
    fun library(named: String, path: String = ""): Library? {
        return when (named.lowercase()) {
            "react" -> Library(files = listOf(REACT), namespace = "window.React")
            "react-dom" -> Library(files = listOf(REACT, REACT_DOM), namespace = "window.ReactDOM")
            "chart.js" -> chartJS
            "d3" -> d3
            "lodash", "lodash.js", "lodash-es" ->
                Library(files = listOf("artifacts/lodash.min.js"), namespace = "window._")
            "papaparse" -> Library(files = listOf("artifacts/papaparse.min.js"), namespace = "window.Papa")
            "recharts" -> Library(
                files = listOf(REACT, REACT_DOM, "artifacts/recharts.min.js"), namespace = "window.Recharts",
            )
            "lucide-react" -> Library(
                files = listOf(REACT, "artifacts/lucide-react.min.js"), namespace = "window.LucideReact",
            )
            "mermaid" -> Library(
                files = listOf("mermaid.min.js"), namespace = "window.mermaid", defaultValue = "window.mermaid",
            )
            // Le build navigateur de Tailwind. Une page écrite pour l'ancien Play CDN pose
            // `tailwind.config` après lui, ce que celui-ci n'a pas : là pour être posé, pas une
            // erreur qui arrête la page.
            "tailwindcss", "@tailwindcss/browser" -> Library(
                files = listOf("artifacts/tailwind.min.js"),
                after = "window.tailwind = window.tailwind || {};",
                namespace = "window.tailwind",
            )
            // Babel dans la page, pour `<script type="text/babel">` : Sucrase le fait (`babel.js`).
            "@babel/standalone", "babel-standalone" -> Library(
                files = listOf("artifacts/sucrase.min.js", "artifacts/babel.js"), namespace = "window.Babel",
            )
            else -> {
                // Les modules propres de D3 sont tous dans le seul fichier.
                val name = named.lowercase()
                if (name.startsWith("d3-") && name.drop(3) in d3Modules) d3 else null
            }
        }
    }

    private val d3Modules: Set<String> = setOf(
        "array", "axis", "brush", "chord", "color", "contour", "delaunay", "dispatch", "drag", "dsv",
        "ease", "fetch", "force", "format", "geo", "hierarchy", "interpolate", "path", "polygon",
        "quadtree", "random", "scale", "scale-chromatic", "selection", "shape", "time", "time-format",
        "timer", "transition", "zoom",
    )

    /**
     * Le paquet qu'une adresse nomme, sur les CDN d'où les pages chargent :
     * son nom tel que npm (ou cdnjs) l'a et le chemin après ; `null` pour
     * partout ailleurs.
     */
    fun packageOf(address: String): Pair<String, String>? {
        var url = address.trim()
        val cut = url.indexOfFirst { it == '?' || it == '#' }
        if (cut >= 0) url = url.substring(0, cut)
        val match = Regex("""^(?:https?:)?//([^/]+)/?(.*)$""", RegexOption.IGNORE_CASE).find(url) ?: return null
        val host = match.groupValues[1].lowercase()
        val rest = match.groupValues[2]
        return when (host) {
            "cdn.jsdelivr.net" -> {
                if (!rest.lowercase().startsWith("npm/")) return null
                npm(rest.drop(4))
            }
            "unpkg.com", "cdn.skypack.dev" -> npm(rest)
            "esm.sh" -> npm(rest.replace(Regex("""^(?:v\d+/|stable/)"""), ""))
            "ga.jspm.io" -> {
                if (!rest.startsWith("npm:")) return null
                npm(rest.drop(4))
            }
            "cdnjs.cloudflare.com" -> {
                val m = Regex("""^ajax/libs/([^/]+)/[^/]+/?(.*)$""").find(rest) ?: return null
                m.groupValues[1] to m.groupValues[2]
            }
            "d3js.org" -> {
                val m = Regex("""^(d3(?:-[a-z-]+)?)(?:\.v\d+)?(?:\.min)?\.js$""").find(rest) ?: return null
                m.groupValues[1] to ""
            }
            "cdn.tailwindcss.com" -> "tailwindcss" to rest
            else -> null
        }
    }

    /** « chart.js@4.4.1/dist/chart.umd.min.js » → (« chart.js », « dist/chart.umd.min.js »). */
    private fun npm(spec: String): Pair<String, String>? {
        val m = Regex("""^(@[^/@]+/[^/@]+|[^/@]+)(?:@[^/]*)?/?(.*)$""").find(spec) ?: return null
        val name = m.groupValues[1]
        return if (name.isEmpty()) null else name to m.groupValues[2]
    }

    /**
     * La bibliothèque que l'adresse d'un script ou l'import d'un module nomme :
     * une adresse de CDN, ou un nom nu (« d3 », « chart.js/auto »), par la
     * carte d'imports de la page quand elle en a une.
     */
    fun library(forSpec: String, imports: Map<String, String> = emptyMap()): Library? {
        val address = imports[forSpec] ?: forSpec
        packageOf(address)?.let { return library(named = it.first, path = it.second) }
        if (address.contains(":") || address.startsWith(".") || address.startsWith("/")) return null
        val found = npm(address) ?: return null
        return library(named = found.first, path = found.second)
    }

    /** Une page nomme-t-elle une bibliothèque que l'app a ? (Le choix du rendu vivant.) */
    fun usesLibrary(html: String): Boolean {
        val imports = importMap(html)
        val pattern = Regex("""<script\b([^>]*)>([\s\S]*?)</script\s*>|<link\b[^>]*>""", RegexOption.IGNORE_CASE)
        for (match in pattern.findAll(html)) {
            val whole = match.value
            if (whole.lowercase().startsWith("<link")) {
                val href = attribute("href", whole) ?: continue
                if (attribute("rel", whole)?.lowercase() == "stylesheet") {
                    val found = packageOf(href) ?: continue
                    if (found.first.lowercase() in setOf("tailwindcss", "@tailwindcss/browser") &&
                        library(named = found.first) != null
                    ) return true
                }
                continue
            }
            val opening = match.groupValues[1]
            val src = attribute("src", opening)
            if (src != null) {
                if (library(forSpec = src, imports = imports) != null) return true
                continue
            }
            if (attribute("type", opening)?.lowercase() == "module" &&
                Regex("""\bimport\s""").containsMatchIn(match.groupValues[2])
            ) {
                // Un module qui importe une bibliothèque de l'app passe aussi par le rendu vivant.
                val importPattern = Regex("""\bimport\s+(?:[\w$*{}, ]+?\s+from\s+)?["']([^"'\n]+)["']""")
                for (found in importPattern.findAll(match.groupValues[2])) {
                    if (library(forSpec = found.groupValues[1], imports = imports) != null) return true
                }
            }
        }
        return false
    }

    // MARK: La page

    /**
     * La page avec les bibliothèques que l'app a chargées depuis l'app : chaque
     * script d'un CDN qui en est une, remplacé par la copie de l'app (une fois
     * par page, quel que soit le script qui l'a demandée d'abord) ; chaque
     * import de module d'une d'elles, pris de ce que sa copie pose ; la feuille
     * de Tailwind, par Tailwind lui-même.
     */
    fun local(html: String): String {
        val pattern = Regex("""<script\b([^>]*)>([\s\S]*?)</script\s*>|<link\b[^>]*>""", RegexOption.IGNORE_CASE)
        val matches = pattern.findAll(html).toList()
        if (matches.isEmpty()) return html
        val imports = importMap(html)
        val loaded = mutableSetOf<String>()
        val out = StringBuilder()
        var at = 0

        fun tags(library: Library): String {
            val made = StringBuilder()
            for (file in library.files) {
                if (loaded.add(file)) made.append("<script src=\"").append(file).append("\"></script>")
            }
            val after = library.after
            if (after != null && loaded.add(after)) made.append("<script>").append(after).append("</script>")
            return made.toString()
        }

        for (match in matches) {
            out.append(html, at, match.range.first)
            at = match.range.last + 1
            val whole = match.value
            if (whole.lowercase().startsWith("<link")) {
                // Tailwind comme feuille de style d'un CDN (le 2.x de cdnjs) : le build
                // navigateur de Tailwind dessine les mêmes classes.
                val href = attribute("href", whole)
                val found = href?.let { packageOf(it) }
                val library = if (href != null && attribute("rel", whole)?.lowercase() == "stylesheet" &&
                    found != null && found.first.lowercase() in setOf("tailwindcss", "@tailwindcss/browser")
                ) {
                    library(named = found.first)
                } else {
                    null
                }
                out.append(if (library != null) tags(library) else whole)
                continue
            }
            val opening = match.groupValues[1]
            val body = match.groupValues[2]
            val src = attribute("src", opening)
            if (src != null) {
                val library = library(forSpec = src, imports = imports)
                out.append(if (library != null) tags(library) else whole)
                continue
            }
            if (attribute("type", opening)?.lowercase() != "module") {
                out.append(whole)
                continue
            }
            val needed = mutableListOf<Library>()
            val rewritten = rewriteImports(body, imports) { needed += it }
            out.append(needed.joinToString("") { tags(it) })
            out.append("<script").append(opening).append(">").append(rewritten).append("</script>")
        }
        out.append(html, at, html.length)
        return out.toString()
    }

    /** L'attribut d'une balise, sans guillemets ; `null` quand elle ne l'a pas (`src`, pas `data-src`). */
    fun attribute(name: String, tag: String): String? {
        val pattern = Regex(
            """(?:^|[\s"'])""" + Regex.escape(name) + """\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+))""",
            RegexOption.IGNORE_CASE,
        )
        val match = pattern.find(tag) ?: return null
        for (i in 1..3) {
            val group = match.groups[i]
            if (group != null) return group.value
        }
        return null
    }

    /** La carte d'imports de la page (`<script type="importmap">`) : un nom pour l'adresse qu'il remplace. */
    fun importMap(html: String): Map<String, String> {
        val pattern = Regex("""<script\b([^>]*)>([\s\S]*?)</script\s*>""", RegexOption.IGNORE_CASE)
        val map = mutableMapOf<String, String>()
        for (match in pattern.findAll(html)) {
            if (attribute("type", match.groupValues[1])?.lowercase() != "importmap") continue
            val root = runCatching {
                kotlinx.serialization.json.Json.parseToJsonElement(match.groupValues[2])
            }.getOrNull() as? JsonObject ?: continue
            val imports = root["imports"] as? JsonObject ?: continue
            for ((key, value) in imports) {
                val address = (value as? JsonPrimitive)?.contentOrNull ?: continue
                if (key !in map) map[key] = address
            }
        }
        return map
    }

    /**
     * Les imports d'un module d'une bibliothèque que l'app a, faits pour lire
     * ce que sa copie pose (`import * as d3 from "https://…"` → `const d3 =
     * window.d3;`) ; tout autre import tel quel. `uses` entend chaque
     * bibliothèque prise.
     */
    fun rewriteImports(code: String, imports: Map<String, String> = emptyMap(), uses: (Library) -> Unit): String {
        val pattern = Regex("""\bimport\s+(?:([\w$*{}, ]+?)\s+from\s+)?(["'])([^"'\n]+)\2\s*;?""")
        val out = StringBuilder()
        var at = 0
        for (match in pattern.findAll(code)) {
            val specifier = match.groupValues[3]
            val library = library(forSpec = specifier, imports = imports) ?: continue
            val clause = match.groupValues[1]
            val made = statements(clause, library) ?: continue
            uses(library)
            out.append(code, at, match.range.first).append(made)
            at = match.range.last + 1
        }
        return out.append(code, at, code.length).toString()
    }

    /** La clause d'un `import` en déclarations : `* as x`, `x`, `{ a, b as c }`, ou un défaut et l'un des autres. */
    private fun statements(clause: String, library: Library): String? {
        val clause = clause.trim()
        if (clause.isEmpty()) return "" // `import "…"` : chargé, rien de nommé.
        val parts = mutableListOf<String>()
        var rest = clause
        // Un défaut d'abord : `x` ou `x, …`.
        val first = Regex("""^([A-Za-z_$][\w$]*)\s*(?:,\s*|$)""").find(rest)
        if (first != null) {
            parts += "const ${first.groupValues[1]} = ${library.defaultValue ?: library.namespace};"
            rest = rest.substring(first.range.last + 1)
        }
        val named = rest.trim()
        if (named.isEmpty()) return if (parts.isEmpty()) null else parts.joinToString(" ")
        val star = Regex("""^\*\s*as\s+([A-Za-z_$][\w$]*)$""").find(named)
        val braces = Regex("""^\{([^}]*)\}$""").find(named)
        when {
            star != null -> parts += "const ${star.groupValues[1]} = ${library.namespace};"
            braces != null -> {
                val names = braces.groupValues[1].split(",").map { it.trim() }.filter { it.isNotEmpty() }
                val fields = mutableListOf<String>()
                for (name in names) {
                    val renamed = Regex("""^([\w$]+)\s+as\s+([\w$]+)$""").find(name)
                    when {
                        renamed != null -> fields += if (renamed.groupValues[1] == "default") {
                            "default: ${renamed.groupValues[2]}"
                        } else {
                            "${renamed.groupValues[1]}: ${renamed.groupValues[2]}"
                        }
                        Regex("""^[\w$]+$""").matches(name) -> fields += name
                        else -> return null
                    }
                }
                val source = if (fields.any { it.startsWith("default:") }) {
                    "Object.assign({ default: ${library.defaultValue ?: library.namespace} }, ${library.namespace})"
                } else {
                    library.namespace
                }
                parts += "const { ${fields.joinToString(", ")} } = $source;"
            }
            else -> return null
        }
        return parts.joinToString(" ")
    }
}
