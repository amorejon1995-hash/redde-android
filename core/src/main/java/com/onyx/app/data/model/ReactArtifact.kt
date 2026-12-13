package com.onyx.app.data.model

import java.security.MessageDigest

/**
 * Un composant React dans une réponse, dessiné en direct comme les artifacts
 * de Claude le sont (1.3.127 ; port d'`Echo/Models/ReactArtifact.swift`,
 * amont `d52fbd8`). Un bloc ```jsx ou ```tsx qui tient seul (un export par
 * défaut, ou un `App`, n'important que ce que Redde a) est dessiné dans une
 * carte ; tout le reste (un morceau du code de quelqu'un, disons) reste du
 * code. La page charge React et les bibliothèques qu'il importe depuis l'app
 * (`assets/rich/artifacts/artifact.js`), donc elle marche hors ligne et
 * n'atteint rien sur le web (le moteur de rendu coupe le réseau).
 *
 * Adaptation Android : la page porte en plus le shim du pont de stockage —
 * `window.webkit.messageHandlers.reddeStorage` y est défini par-dessus
 * l'interface native `ReddeStorage`, avec la même forme d'appels et de
 * réponses que la référence — et le rapport de taille par le pont `Onyx` du
 * moteur de rendu.
 */
object ReactArtifact {
    val languages: Set<String> = setOf("jsx", "tsx", "react")

    /** Les bibliothèques que Redde a, par les noms sous lesquels un composant les importe. */
    fun isAvailable(module: String): Boolean {
        if (module in setOf(
                "react", "react-dom", "react-dom/client", "react/jsx-runtime", "recharts", "lucide-react",
                "lodash", "d3", "chart.js", "chart.js/auto", "papaparse",
            )
        ) return true
        if (module.startsWith("lodash/") || module.startsWith("@/components/ui/")) return true
        return Regex("""^d3-[a-z-]+$""").matches(module)
    }

    /** Ce qu'un composant importe, par nom de module. */
    fun imports(code: String): List<String> {
        val pattern = Regex("""\bfrom\s+['"]([^'"]+)['"]|^\s*import\s+['"]([^'"]+)['"]|\brequire\(\s*['"]([^'"]+)['"]\s*\)""", RegexOption.MULTILINE)
        return pattern.findAll(code).map { match ->
            (1..3).firstNotNullOfOrNull { i -> match.groups[i]?.value }
        }.filterNotNull().toList()
    }

    /**
     * Un bloc de code est-il un composant à dessiner : du JSX, quelque chose à
     * montrer (un export par défaut ou un `App`), et rien d'importé que Redde
     * n'ait pas.
     */
    fun isDrawable(language: String?, code: String): Boolean {
        if (language == null || language.lowercase() !in languages) return false
        if (!Regex("""<[A-Za-z>]""").containsMatchIn(code)) return false
        val shows = Regex("""\bexport\s+default\b""").containsMatchIn(code) ||
            Regex("""\b(function|const|let|class)\s+App\b""").containsMatchIn(code)
        return shows && imports(code).all { isAvailable(it) }
    }

    /**
     * Où ce que le composant garde est conservé : par son nom, pour que sa
     * prochaine version retrouve les mêmes données ; par sa source quand son
     * nom ne dit rien (`App`).
     */
    fun storageSpace(code: String): String {
        val patterns = listOf(
            Regex("""export\s+default\s+function\s+([A-Z][A-Za-z0-9_]*)"""),
            Regex("""export\s+default\s+(?:class\s+)?([A-Z][A-Za-z0-9_]*)"""),
        )
        val generic = setOf("App", "Component", "Main", "Artifact", "Default", "Page", "Demo", "Example", "Home")
        for (pattern in patterns) {
            val name = pattern.find(code)?.groupValues?.get(1) ?: continue
            if (name !in generic) return "name-$name"
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(code.toByteArray(Charsets.UTF_8))
        val hex = digest.take(8).joinToString("") { "%02x".format(it) }
        return "source-$hex"
    }

    /** Un nom d'espace comme un nom de fichier : lettres, chiffres, tirets et soulignés. */
    fun safeSpace(space: String): String? {
        if (space.isEmpty() || space.length > 120) return null
        return if (space.all { it.isLetterOrDigit() || it == '-' || it == '_' }) space else null
    }

    /**
     * Le pont de stockage de la page : les mêmes appels que la référence
     * (`get`/`set`/`delete`/`list` avec `key`, `value`, `shared`), promis par
     * `window.webkit.messageHandlers.reddeStorage.postMessage`, par-dessus
     * l'interface native. L'espace est posé par la page elle-même
     * (`__reddeSpace`), lu de la source qu'elle a dessinée, jamais d'elle.
     */
    const val STORAGE_SHIM: String = """
<script>
(function () {
  var waiting = {}, next = 1;
  window.__reddeStorageReply = function (id, reply) {
    var done = waiting[id];
    delete waiting[id];
    if (done) done(reply);
  };
  function ask(fields) {
    return new Promise(function (resolve) {
      var id = next++;
      waiting[id] = resolve;
      try {
        window.ReddeStorage.post(JSON.stringify(fields), String(id), window.__reddeSpace || '');
      } catch (e) {
        delete waiting[id];
        resolve({ error: 'Saving isn’t available here.' });
      }
    });
  }
  window.webkit = window.webkit || {};
  window.webkit.messageHandlers = window.webkit.messageHandlers || {};
  window.webkit.messageHandlers.reddeStorage = { postMessage: ask };
})();
</script>
"""

    /** Le rapport de taille de la page, par le pont du moteur de rendu. */
    const val SIZE_SCRIPT: String = """
<script>
(function () {
  var last = 0;
  function report() {
    var h = Math.ceil(document.documentElement.scrollHeight || document.body.scrollHeight || 0);
    if (h > 0 && h !== last && window.Onyx) {
      last = h;
      window.Onyx.postMessage(JSON.stringify({ type: 'size', height: h, width: document.documentElement.scrollWidth || 0, empty: false, title: '' }));
    }
  }
  new MutationObserver(report).observe(document.documentElement, { childList: true, subtree: true, attributes: true });
  addEventListener('resize', report);
  setInterval(report, 700);
  if (window.__reddeReady && window.__reddeReady.then) window.__reddeReady.then(function () { setTimeout(report, 50); });
})();
</script>
"""

    /**
     * La page dans laquelle un composant est dessiné : sur blanc, comme
     * Claude les montre (ils sont écrits pour une page claire), sa source
     * tenue en JSON pour le chargeur.
     */
    fun page(code: String): String {
        val json = kotlinx.serialization.json.JsonPrimitive(code).toString()
        // Rien dedans ne peut fermer le script où elle siège.
        val held = json.replace("<", "\\u003c")
        val space = storageSpace(code)
        return "<!doctype html><html><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<style>html{background:transparent}body{background:#fff;color:#0f172a;color-scheme:light;border-radius:8px;overflow:hidden}" +
            "#root{padding:12px}.redde-artifact-error{font:13px system-ui,sans-serif;color:#b91c1c;padding:4px;white-space:pre-wrap}</style>" +
            "</head><body><div id=\"root\"></div>" +
            "<script>window.__reddeSpace = " + kotlinx.serialization.json.JsonPrimitive(space).toString() + ";</script>" +
            STORAGE_SHIM +
            "<script id=\"artifact-source\" type=\"application/json\">" + held + "</script>" +
            "<script src=\"artifacts/artifact.js\"></script>" +
            SIZE_SCRIPT +
            "</body></html>"
    }
}
