package com.onyx.app.data.model

import java.util.regex.Pattern

/**
 * La lecture des étapes d'une recette par le mode cuisine (1.3.127 ; port
 * d'`Echo/Models/CookingSteps.swift`, amont `d52fbd8`, sans les commandes
 * vocales — l'écoute mains-libres permanente est un service à part, déclaré
 * hors de cette tranche) : les temps qu'une étape donne, pour armer un minuteur
 * d'un toucher, et lesquels des ingrédients de la recette elle utilise, pour
 * les montrer à côté d'elle avec leurs quantités.
 */
object CookingSteps {
    data class Timer(
        /** Tel que l'étape le dit (« 10 minutes », « 25–30 min »). */
        val said: String,
        /** Combien de temps il court : le moins que l'étape permet, pour regarder alors. */
        val seconds: Double,
    )

    /**
     * Les temps dans une étape, dans l'ordre, chacun un minuteur : « simmer 10
     * minutes », « bake 25–30 min », « 1 hour 30 minutes », « an hour ». Pas une
     * quantité (« 2 medium onions »), pas une température.
     */
    fun timers(step: String): List<Timer> {
        // « Half an hour » d'abord : son « an hour » n'en est pas un autre.
        val halves = mutableListOf<IntRange>()
        val halfRegex = Regex("""\bhalf an hour\b""", RegexOption.IGNORE_CASE)
        for (match in halfRegex.findAll(step)) halves += match.range
        val found = mutableListOf<Triple<IntRange, Double, Boolean>>()
        for (range in halves) found += Triple(range, 1800.0, true)

        val matcher = timePattern.matcher(step)
        while (matcher.find()) {
            val range = matcher.start() until matcher.end()
            if (halves.any { it.first <= range.first && range.last <= it.last }) continue
            val low = matcher.group(1) ?: continue
            val unit = (matcher.group(3) ?: continue).lowercase()
            val amount = number(low) ?: continue
            val each = secondsPer(unit) ?: continue
            // « h » seul seulement après des chiffres : « a h » n'est pas une heure.
            if (unit == "h" && low.toDoubleOrNull() == null) continue
            val total = amount * each
            // Une heure puis ses minutes sont un seul temps : « 1 hour 30 minutes ».
            found.sortBy { it.first.first }
            val last = found.lastOrNull()
            if (last != null && !last.third && last.first.last < range.first && each == 60.0 &&
                last.second % 3600.0 == 0.0
            ) {
                val between = step.substring(last.first.last + 1, range.first).trim().lowercase()
                    .replace(Regex("""^(and|und|y|et|e|en|og|och|i|и|ve)$"""), "")
                if (between.isEmpty()) {
                    found[found.size - 1] = Triple(last.first.first..range.last, last.second + total, false)
                    continue
                }
            }
            found += Triple(range, total, false)
        }
        return found.sortedBy { it.first.first }
            .filter { it.second >= 5 && it.second <= 86_400 }
            .map { Timer(said = step.substring(it.first).trim(), seconds = it.second) }
    }

    private const val NUMBER_PATTERN =
        """(\d+(?:[.,]\d+)?|\d*[½¼¾]|an?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|twenty|thirty|forty|forty-five|fifty|sixty|ninety)"""
    private const val HOURS =
        """hours?|hrs?|h|stunden?|std|horas?|heures?|ore|ora|uur|timmar|timme|godzin[ay]?|godzina|часов|часа|час|saat|годин[иа]?|година|小时|小時|時間|시간"""
    private const val MINUTES =
        """minutes?|mins?|minuten?|minutos?|minuti|minuto|minutter|minuter|minut|minuty|минут[уы]?|мин|dakika|dk|хвилин[иу]?|хв|分钟|分鐘|分|분"""
    private const val SECONDS_WORDS =
        """seconds?|secs?|sekunden?|segundos?|secondes?|secondi|sekunder|sekund[y]?|секунд[уы]?|сек|saniye|секунди?|秒|초"""

    /** Un nombre, peut-être une fourchette (« 25–30 », « 25 to 30 »), puis une unité de temps ; pas dans un mot. */
    private val timePattern: Pattern = Pattern.compile(
        """(?<![a-zA-Zà-žÀ-Žа-яА-ЯёЁіїєґ\d.,])""" + NUMBER_PATTERN +
            """(?:\s*(?:-|–|—|to|bis|a|à|tot|till|do|до|ila)\s*""" + NUMBER_PATTERN + """)?\s*""" +
            """(""" + HOURS + "|" + MINUTES + "|" + SECONDS_WORDS + """)""" +
            """(?![a-zA-Zà-žÀ-Žа-яА-ЯёЁіїєґ])""",
        Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE,
    )

    private fun secondsPer(unit: String): Double? {
        fun whole(pattern: String): Boolean =
            Regex("""^(?:$pattern)$""", RegexOption.IGNORE_CASE).matches(unit)
        if (whole(HOURS)) return 3600.0
        if (whole(MINUTES)) return 60.0
        if (whole(SECONDS_WORDS)) return 1.0
        return null
    }

    private val words: Map<String, Double> = mapOf(
        "a" to 1.0, "an" to 1.0, "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0,
        "five" to 5.0, "six" to 6.0, "seven" to 7.0, "eight" to 8.0, "nine" to 9.0, "ten" to 10.0,
        "eleven" to 11.0, "twelve" to 12.0, "fifteen" to 15.0, "twenty" to 20.0, "thirty" to 30.0,
        "forty" to 40.0, "forty-five" to 45.0, "fifty" to 50.0, "sixty" to 60.0, "ninety" to 90.0,
    )

    private fun number(written: String): Double? {
        val text = written.lowercase()
        words[text]?.let { return it }
        text.lastOrNull()?.let { last ->
            mapOf('½' to 0.5, '¼' to 0.25, '¾' to 0.75)[last]?.let { part ->
                return (text.dropLast(1).toDoubleOrNull() ?: 0.0) + part
            }
        }
        return text.replace(",", ".").toDoubleOrNull()
    }

    // MARK: - Les ingrédients qu'une étape utilise

    /**
     * Les ingrédients (par index) dont le nom est dit par l'étape : « Add the
     * onions » nomme « 1 large onion, diced ». Par le dernier mot de chaque
     * nom, mis au singulier, au début d'un mot.
     */
    fun uses(step: String, names: List<String>): List<Int> {
        val text = step.lowercase()
        val heads = names.map { headOf(it) }
        return names.indices.filter { index ->
            val head = heads[index] ?: return@filter false
            if (isWide(head)) return@filter text.contains(head)
            val escaped = Pattern.quote(head)
            val pattern = Pattern.compile("""(?<![\p{L}])""" + escaped + """\p{L}*\s+(\p{L}+)?""")
            val plain = Pattern.compile("""(?<![\p{L}])""" + escaped)
            val plainMatcher = plain.matcher(text)
            var found = 0
            while (plainMatcher.find()) found += 1
            if (found == 0) return@filter false
            // « pepper flakes » est celui des red pepper flakes, pas du black pepper : un
            // ingrédient dont le nom a ce mot avant le sien nomme ce qui suit.
            var claimed = 0
            val matcher = pattern.matcher(text)
            while (matcher.find()) {
                val next = matcher.group(1) ?: continue
                val taken = heads.indices.any { other ->
                    other != index && heads[other]?.let { next.startsWith(it) } == true &&
                        names[other].lowercase().contains(head)
                }
                if (taken) claimed += 1
            }
            claimed < found
        }
    }

    /**
     * Le mot par lequel une recette appelle un ingrédient plus loin : « flour »
     * de « all-purpose flour », « onion » de « 1 large onion, diced », « tomato »
     * de « diced tomatoes (14 oz) ».
     */
    fun headOf(name: String): String? {
        var text = name.lowercase().replace(Regex("""\([^)]*\)"""), " ")
        val cut = text.indexOfFirst { it == ',' || it == ';' }
        if (cut >= 0) text = text.substring(0, cut)
        text.indexOf(" or ").takeIf { it >= 0 }?.let { text = text.substring(0, it) }
        val words = text.split(Regex("""[^\p{L}-]+""")).filter { it.length > 2 || isWide(it) }
        val last = words.lastOrNull() ?: return null
        // Une partie de quelque chose est appelée par le quelque chose : « basil » de « basil leaves ».
        val head = singular(last)
        if (head in parts && words.size > 1) return singular(words[words.size - 2])
        return head
    }

    private val parts: Set<String> = setOf("leave", "leaf", "clove", "sprig", "stalk", "juice", "zest")

    private fun singular(word: String): String = when {
        word.endsWith("ies") && word.length > 4 -> word.dropLast(3) + "y"
        word.endsWith("oes") || word.endsWith("ches") || word.endsWith("shes") || word.endsWith("sses") ->
            word.dropLast(2)
        word.endsWith("s") && !word.endsWith("ss") && word.length > 3 -> word.dropLast(1)
        else -> word
    }

    /** Un mot large (CJK) : il se cherche tel quel, sans frontières de lettres. */
    private fun isWide(text: String): Boolean = text.any { char ->
        val code = char.code
        code in 0x2E80..0x9FFF || code in 0xF900..0xFAFF || code in 0xFF00..0xFF60
    }
}
