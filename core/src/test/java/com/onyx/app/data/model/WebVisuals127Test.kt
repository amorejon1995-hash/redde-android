package com.onyx.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.3.127 — web visuals: the libraries a page names are served from the app
 * (WebLibraries), a ```jsx block that stands on its own is a live React
 * artifact, and the note that tells agents Redde draws these rides only on
 * messages that ask for one.
 */
class WebVisuals127Test {

    // MARK: WebLibraries

    @Test
    fun `cdn addresses name their package`() {
        assertEquals("chart.js" to "dist/chart.umd.min.js", WebLibraries.packageOf("https://cdn.jsdelivr.net/npm/chart.js@4.4.1/dist/chart.umd.min.js"))
        assertEquals("d3" to "", WebLibraries.packageOf("https://d3js.org/d3.v7.min.js"))
        assertEquals("lodash" to "lodash.min.js", WebLibraries.packageOf("https://cdnjs.cloudflare.com/ajax/libs/lodash/4.17.21/lodash.min.js"))
        assertEquals("react" to "", WebLibraries.packageOf("https://unpkg.com/react@18"))
        assertNull(WebLibraries.packageOf("https://example.com/anything.js"))
        assertNull(WebLibraries.packageOf("https://cdn.jsdelivr.net/gh/user/repo/file.js"))
    }

    @Test
    fun `a page's chart script is replaced by the app's copy, once`() {
        val page = """
            <html><head>
            <script src="https://cdn.jsdelivr.net/npm/chart.js@4.4.1/dist/chart.umd.min.js"></script>
            <script src="https://cdn.jsdelivr.net/npm/chart.js@4.4.1/dist/chart.umd.min.js"></script>
            <script src="https://example.com/track.js"></script>
            </head><body><canvas id="c"></canvas></body></html>
        """.trimIndent()
        val local = WebLibraries.local(page)
        assertEquals(1, local.split("chart.umd.min.js").size - 1)
        assertTrue(local.contains("<script src=\"artifacts/chart.umd.min.js\"></script>"))
        assertTrue(local.contains("<script src=\"artifacts/page-charts.js\"></script>"))
        // What the app hasn't got stays as it was (and still doesn't load, offline).
        assertTrue(local.contains("https://example.com/track.js"))
        assertTrue(WebLibraries.usesLibrary(page))
        assertFalse(WebLibraries.usesLibrary("<html><body><p>Words only.</p></body></html>"))
    }

    @Test
    fun `a module's imports of a library are made to read the app's copy`() {
        val needed = mutableListOf<WebLibraries.Library>()
        val rewritten = WebLibraries.rewriteImports(
            """import * as d3 from "https://cdn.jsdelivr.net/npm/d3@7/+esm"; import { scale } from "other-lib";""",
        ) { needed += it }
        assertTrue(rewritten.contains("const d3 = window.d3;"))
        assertTrue(rewritten.contains("""import { scale } from "other-lib";"""))
        assertEquals(1, needed.size)
        val named = WebLibraries.rewriteImports("""import Chart, { registerables } from "chart.js/auto";""") {}
        assertTrue(named.contains("const Chart = window.Chart;"))
        assertTrue(named.contains("const { registerables } = Object.assign({ Chart: window.Chart, registerables: [] }, window.Chart);"))
    }

    @Test
    fun `tailwind as a stylesheet becomes tailwind itself, with its config stub`() {
        val page = """<link rel="stylesheet" href="https://cdnjs.cloudflare.com/ajax/libs/tailwindcss/2.2.19/tailwind.min.css">"""
        val local = WebLibraries.local(page)
        assertTrue(local.contains("artifacts/tailwind.min.js"))
        assertTrue(local.contains("window.tailwind = window.tailwind || {};"))
    }

    // MARK: ReactArtifact

    @Test
    fun `a standalone component is drawable, a fragment of a codebase is not`() {
        val component = """
            import React from "react";
            import { LineChart } from "recharts";
            export default function Habits() { return <div><LineChart /></div>; }
        """.trimIndent()
        assertTrue(ReactArtifact.isDrawable("jsx", component))
        assertTrue(ReactArtifact.isDrawable("tsx", component))
        assertFalse(ReactArtifact.isDrawable("js", component))
        assertFalse(ReactArtifact.isDrawable("jsx", "export function helper() { return 1; }"))
        assertFalse(ReactArtifact.isDrawable("jsx", "import fs from \"fs\";\nexport default function X() { return <p/>; }"))
        assertFalse(ReactArtifact.isDrawable("jsx", "const x = <div/>;"))
    }

    @Test
    fun `the storage space is the component's name, else its source`() {
        assertEquals(
            "name-HabitTracker",
            ReactArtifact.storageSpace("export default function HabitTracker() { return <p/>; }"),
        )
        val anonymous = ReactArtifact.storageSpace("export default function App() { return <p/>; }")
        assertTrue(anonymous.startsWith("source-"))
        assertEquals(anonymous, ReactArtifact.storageSpace("export default function App() { return <p/>; }"))
    }

    @Test
    fun `the artifact page holds its source as json and loads the loader`() {
        val page = ReactArtifact.page("export default function App() { return <p>\"</script>\"</p>; }")
        assertTrue(page.contains("artifacts/artifact.js"))
        assertTrue(page.contains("id=\"artifact-source\""))
        assertFalse(page.contains("\"</script>\"</p>"))
        assertTrue(page.contains("window.webkit.messageHandlers.reddeStorage"))
    }

    // MARK: VisualsNote

    @Test
    fun `the note rides only on a message that asks for a visual`() {
        assertTrue(VisualsNote.asks("Chart my spending this month"))
        assertTrue(VisualsNote.asks("Can you plot it over time?"))
        assertTrue(VisualsNote.asks("Hazme un gráfico de gastos"))
        assertTrue(VisualsNote.asks("Make me a calculator for tips"))
        assertFalse(VisualsNote.asks("What is the capital of France?"))
        assertFalse(VisualsNote.asks("Tell me a chartreuse joke"))
        assertEquals("Draw it", VisualsNote.strip("Draw it" + VisualsNote.note))
        assertEquals("Draw it", VisualsNote.strip("Draw it"))
    }
}
