package com.onyx.app.data.model

import kotlin.math.roundToInt

/**
 * Une recette dans l'autre système de mesure (1.3.127 ; port
 * d'`Echo/Models/RecipeUnits.swift`, amont `d52fbd8`) : cups, fluid ounces,
 * pints, quarts et gallons en millilitres et litres, ounces et pounds en
 * grammes et kilogrammes, et l'inverse ; et dans les étapes, les températures
 * de four entre °F et °C et les tailles de moule entre pouces et centimètres.
 * Les cuillères à thé et à soupe restent : ce sont les mêmes cuillères des deux
 * côtés. Rien n'est deviné depuis ce qu'une chose pèse : une cup de farine ne
 * devient pas des grammes.
 */
object RecipeUnits {
    enum class Units { US, METRIC;

        val other: Units get() = if (this == US) METRIC else US
    }

    private enum class Kind { VOLUME, WEIGHT }

    private class Measure(val kind: Kind, val system: Units, val base: Double)

    private fun measure(unit: String?): Measure? {
        if (unit == null) return null
        return when (unit.lowercase().replace(".", "")) {
            "cup", "cups", "c" -> Measure(Kind.VOLUME, Units.US, 236.588)
            "fl oz", "fluid oz", "fl ounce", "fl ounces", "fluid ounce", "fluid ounces" ->
                Measure(Kind.VOLUME, Units.US, 29.5735)
            "pint", "pints", "pt" -> Measure(Kind.VOLUME, Units.US, 473.176)
            "quart", "quarts", "qt" -> Measure(Kind.VOLUME, Units.US, 946.353)
            "gallon", "gallons" -> Measure(Kind.VOLUME, Units.US, 3785.41)
            "oz", "ounce", "ounces" -> Measure(Kind.WEIGHT, Units.US, 28.3495)
            "lb", "lbs", "pound", "pounds" -> Measure(Kind.WEIGHT, Units.US, 453.592)
            "ml", "milliliter", "milliliters", "millilitre", "millilitres" ->
                Measure(Kind.VOLUME, Units.METRIC, 1.0)
            "cl" -> Measure(Kind.VOLUME, Units.METRIC, 10.0)
            "dl" -> Measure(Kind.VOLUME, Units.METRIC, 100.0)
            "l", "liter", "liters", "litre", "litres" -> Measure(Kind.VOLUME, Units.METRIC, 1000.0)
            "g", "gram", "grams" -> Measure(Kind.WEIGHT, Units.METRIC, 1.0)
            "kg", "kilogram", "kilograms" -> Measure(Kind.WEIGHT, Units.METRIC, 1000.0)
            else -> null
        }
    }

    /**
     * Le système dans lequel sont la plupart de ses quantités (et ses
     * températures de four) ; `null` quand rien n'est mesuré dans l'un ou
     * l'autre, et la carte n'offre pas le choix.
     */
    fun unitsOf(recipe: ReplyCard.Recipe): Units? {
        var us = 0
        var metric = 0
        for (ingredient in recipe.ingredients) {
            if (ingredient.amount == null) continue
            when (measure(ingredient.unit)?.system) {
                Units.US -> us += 1
                Units.METRIC -> metric += 1
                null -> Unit
            }
        }
        val fahrenheit = Regex("""\d\s*(?:°\s*|degrees\s+)F(?:ahrenheit)?\b""", RegexOption.IGNORE_CASE)
        val celsius = Regex("""\d\s*(?:°\s*|degrees\s+)C(?:elsius)?\b""", RegexOption.IGNORE_CASE)
        for (step in recipe.steps) {
            if (fahrenheit.containsMatchIn(step)) us += 1
            if (celsius.containsMatchIn(step)) metric += 1
        }
        if (us == 0 && metric == 0) return null
        return if (us >= metric) Units.US else Units.METRIC
    }

    /**
     * Un ingrédient pour `factor` fois la recette, dans `system` : sa quantité
     * calculée et arrondie comme un cuisinier la mesurerait, dans une unité de
     * ce système. Un ingrédient mesuré dans aucun des deux, ou déjà dans
     * celui-ci, est seulement échelonné.
     */
    fun converted(ingredient: ReplyCard.Recipe.Ingredient, factor: Double, system: Units): ReplyCard.Recipe.Ingredient {
        var out = ingredient.copy(
            amount = ingredient.amount?.times(factor),
            upTo = ingredient.upTo?.times(factor),
        )
        val amount = out.amount ?: return out
        val from = measure(ingredient.unit) ?: return out
        if (from.system == system) return out
        val (unit, value) = convert(amount * from.base, from.kind, system)
        out = out.copy(unit = unit, amount = value)
        // Une fourchette garde l'unité de son bas.
        out = out.copy(upTo = out.upTo?.let { convert(it * from.base, from.kind, system, fixed = unit).second })
        if (out.upTo != null && out.upTo!! <= value) out = out.copy(upTo = null)
        return out
    }

    /** Une quantité de la base (millilitres ou grammes) dans l'unité de `system`, arrondie. */
    private fun convert(base: Double, kind: Kind, system: Units, fixed: String? = null): Pair<String, Double> {
        fun round(x: Double, step: Double): Double = maxOf(step, (x / step).roundToInt() * step)
        return when (kind to system) {
            Kind.VOLUME to Units.METRIC ->
                if (fixed == "l" || (fixed == null && base >= 1000)) "l" to round(base / 1000, 0.05)
                else "ml" to when {
                    base < 20 -> round(base, 1.0)
                    base < 100 -> round(base, 5.0)
                    else -> round(base, 10.0)
                }
            Kind.WEIGHT to Units.METRIC ->
                if (fixed == "kg" || (fixed == null && base >= 1000)) "kg" to round(base / 1000, 0.05)
                else "g" to if (base < 20) round(base, 1.0) else round(base, 5.0)
            Kind.VOLUME to Units.US -> when {
                fixed == "tsp" || (fixed == null && base < 15) -> "tsp" to round(base / 4.92892, 0.25)
                fixed == "tbsp" || (fixed == null && base < 60) -> "tbsp" to round(base / 14.7868, 0.5)
                else -> "cup" to round(base / 236.588, 0.25)
            }
            else ->
                if (fixed == "oz" || (fixed == null && base < 453.592)) "oz" to round(base / 28.3495, 0.5)
                else "lb" to round(base / 453.592, 0.25)
        }
    }

    /**
     * Une étape dans `system` : ses températures de four, ses tailles de moule
     * et ses quantités (« 2 cups of stock »), dans celles de ce système ; le
     * reste tel qu'écrit.
     */
    fun convertedStep(step: String, system: Units): String {
        var text = step
        // Les températures de four : 350°F → 175°C, 180 °C → 350°F, « 350 degrees F ».
        val from = if (system == Units.METRIC) "F" else "C"
        val temperature = Regex("""(\d{2,3})\s*(?:°\s*|degrees\s+)($from)(?:ahrenheit|elsius)?\b""", RegexOption.IGNORE_CASE)
        text = temperature.replace(text) { match ->
            val degrees = match.groupValues[1].toDoubleOrNull() ?: return@replace match.value
            if (system == Units.METRIC) {
                val c = ((degrees - 32) * 5 / 9 / 5).roundToInt() * 5
                "${c}°C"
            } else {
                val f = degrees * 9 / 5 + 32
                val stepSize = if (f >= 250) 25.0 else 5.0
                "${(f / stepSize).roundToInt() * stepSize.toInt()}°F"
            }
        }
        // Les moules : « 9-inch », « 9 x 13-inch », « 23 cm ».
        if (system == Units.METRIC) {
            val pans = Regex("""(\d+(?:\.\d+)?)(?:\s*(?:x|×|by)\s*(\d+(?:\.\d+)?))?(?:-|\s)?(?:inch|inches|in\.|")(?![a-z])""", RegexOption.IGNORE_CASE)
            text = pans.replace(text) { match ->
                fun cm(written: String): String =
                    written.toDoubleOrNull()?.let { (it * 2.54).roundToInt().toString() } ?: written
                val a = cm(match.groupValues[1])
                val b = match.groupValues[2]
                if (b.isNotEmpty()) "$a × ${cm(b)} cm" else "$a cm"
            }
        } else {
            val pans = Regex("""(\d+(?:\.\d+)?)(?:\s*(?:x|×|by)\s*(\d+(?:\.\d+)?))?\s*cm\b""", RegexOption.IGNORE_CASE)
            text = pans.replace(text) { match ->
                fun inch(written: String): String =
                    written.toDoubleOrNull()?.let { (it / 2.54).roundToInt().toString() } ?: written
                val a = inch(match.groupValues[1])
                val b = match.groupValues[2]
                if (b.isNotEmpty()) "$a × ${inch(b)}-inch" else "$a-inch"
            }
        }
        // Les quantités : un nombre et une unité de l'autre système.
        val amount = """(\d+\s+\d+/\d+|\d+/\d+|\d*[½⅓⅔¼¾⅛⅜⅝⅞]|\d+(?:[.,]\d+)?)\s*"""
        val unitWords = if (system == Units.METRIC) {
            """(fl\.?\s?oz|fluid ounces?|cups?|pints?|quarts?|gallons?|ounces?|oz|pounds?|lbs?|lb)"""
        } else {
            """(ml|millilit(?:er|re)s?|cl|dl|lit(?:er|re)s?|l|grams?|g|kilograms?|kg)"""
        }
        val measured = Regex(amount + unitWords + """(?![a-zA-Z])""", RegexOption.IGNORE_CASE)
        text = measured.replace(text) { match ->
            val number = match.groupValues[1]
            val unit = match.groupValues[2]
            val found = quantityValueOf(number) ?: return@replace match.value
            val source = measure(unit) ?: return@replace match.value
            val (to, value) = convert(found * source.base, source.kind, system)
            val shown = recipeQuantity(value, to)
            val plural = if (value > 1 && to == "cup") "cups" else to
            "$shown $plural"
        }
        return text
    }

    /** La valeur d'une quantité écrite (« 1 1/2 », « ½ », « 1,5 »), ou `null`. */
    private fun quantityValueOf(written: String): Double? {
        val s = written.trim()
        val fractions = mapOf('½' to 0.5, '⅓' to 1.0 / 3, '⅔' to 2.0 / 3, '¼' to 0.25, '¾' to 0.75,
            '⅛' to 0.125, '⅜' to 0.375, '⅝' to 0.625, '⅞' to 0.875)
        s.lastOrNull()?.let { last -> fractions[last]?.let { part ->
            return (s.dropLast(1).trim().toDoubleOrNull() ?: 0.0) + part
        } }
        val words = s.split(Regex("\\s+"))
        if (words.size == 2) {
            val whole = words[0].toDoubleOrNull()
            val part = quantityValueOf(words[1])
            if (whole != null && part != null) return whole + part
        }
        val slash = s.indexOf('/')
        if (slash >= 0) {
            val a = s.substring(0, slash).toDoubleOrNull()
            val b = s.substring(slash + 1).toDoubleOrNull()
            if (a != null && b != null && b > 0) return a / b
        }
        return s.replace(",", ".").toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
    }
}
