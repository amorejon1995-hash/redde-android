package com.onyx.app.data.model

/**
 * Ce que l'agent apprend que Redde dessine dans une réponse (1.3.127 ; port
 * d'`Echo/Models/VisualsNote.swift`, amont `750272f`/`d52fbd8`) : un graphique
 * ou quelque chose à toucher, comme un composant ```jsx (`ReactArtifact`) ou
 * une page ```html (`WebLibraries`), dessiné en direct dans le chat. Sans
 * qu'on le lui dise, aucun agent n'en écrivait.
 *
 * Par l'API Hermes, cela fait partie de l'indication de Redde à chaque tour ;
 * le Dashboard ne prend ni l'un ni l'autre, donc cela part avec un message qui
 * demande un graphique ou semblable (`asks`), remis au plugin ou porté par le
 * message là où Redde le cache (`TurnNotes`).
 */
object VisualsNote {
    const val instruction: String =
        "To show a chart, a graph or something to tap and change (a calculator, a tracker, a quiz), " +
            "put it in your reply as a fenced code block and Redde draws it live in the chat. Either " +
            "```jsx with a React component: export default, importing only from react, recharts, " +
            "lucide-react, lodash, d3, chart.js, papaparse and shadcn-style @/components/ui/*; Tailwind " +
            "classes work, and await window.storage.get(key) and window.storage.set(key, value) keep its " +
            "data on the device. Or ```html with a whole page starting <!doctype html>: Chart.js, D3, " +
            "Mermaid, React with Babel, Tailwind, lodash and Papa Parse load from their usual CDN " +
            "addresses. Nothing else from the web loads in them and they can't fetch, so put the data in " +
            "the code. Places on a map: a ```geojson block, drawn as a map with each place's pin (a " +
            "FeatureCollection of Points, [longitude, latitude], properties name and address; a Point may " +
            "have no geometry but an address); for a trip, \"route\": \"driving\" beside \"features\" makes its " +
            "points the stops in order, with the roads between them. A recipe: a ```recipe block of JSON " +
            "(title, servings, ingredients as lines with the amount first, steps in order with their times " +
            "and oven heat as written, source and url as found, or the page's schema.org Recipe), drawn as " +
            "a card the person scales and cooks from. Use one when it shows more than words would, then " +
            "say what it shows in a line or two."

    /** Sur le message lui-même (le Dashboard ne prend pas d'instructions). */
    const val note: String = "\n\n[Redde: $instruction]"

    /** Un message relu depuis le serveur, sans la note. */
    fun strip(text: String): String =
        if (text.endsWith(note)) text.dropLast(note.length) else text

    /**
     * Un message qui demande un graphique, un graphe ou quelque chose à
     * toucher : « chart my spending », « plot how it changed », « make me a
     * calculator ». En anglais et dans les mots des autres langues de l'app
     * pour un graphique.
     */
    fun asks(text: String): Boolean =
        words.containsMatchIn(text) || unspaced.containsMatchIn(text)

    private val words = Regex(
        """\b(charts?|charting|charted|graphs?|graphing|graphed|plot(ted|ting)?\s+(it|this|that|them|these|those|the|my|a|an|how|out)\b|""" +
            """plotted|plotting|visuali[sz](e|es|ed|ing|ation|ations)|visually|dashboards?|widgets?|interactive|calculator|tracker|""" +
            """simulat(e|ion|or)|infographics?|histograms?|heat ?maps?|scatter ?plots?|over time|trends?|flash ?cards?|quiz|""" +
            """gr[aá]fic[aoi]s?|graphiques?|diagramm[ae]?n?|diagram|grafiek(en)?|grafik|wykres(y)?|график\w*|диаграмм\w*)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** Les écritures sans espaces entre les mots : pas de frontières où s'appuyer. */
    private val unspaced = Regex("""グラフ|チャート|图表|圖表|统计图|차트|그래프""")
}
