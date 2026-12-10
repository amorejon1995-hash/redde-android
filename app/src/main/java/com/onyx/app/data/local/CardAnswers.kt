package com.onyx.app.data.local

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.SnapshotStateMap
import com.onyx.app.data.model.ReplyCard
import com.onyx.app.data.model.key
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Ce que la personne a répondu aux cartes, gardé sur le téléphone (miroir de `CardAnswers` et
 * `AnsweredQuestions` de la référence) : pour chaque carte, par sa clé, ce qui a été dit à
 * l'agent, les coches d'une liste, et la question de la carte — celle qui se montre au-dessus
 * du message-réponse quand la conversation est relue. Au plus [LIMIT] entrées par registre :
 * passé cela, la plus petite clé (la plus ancienne, les clés portant leur date) s'en va.
 *
 * Singleton de processus, comme `CardAnswers.shared` : les vues le lisent directement, ses
 * registres sont des états Compose — une réponse enregistrée redessine la carte aussitôt.
 */
object CardAnswers {

    const val LIMIT = 300

    /** Ce qui a été dit à l'agent, par clé de carte. */
    val said: SnapshotStateMap<String, String> = mutableStateMapOf()

    /** Les coches d'une liste, par clé de carte : les places cochées, triées. */
    val ticks: SnapshotStateMap<String, List<Int>> = mutableStateMapOf()

    /** La question d'une carte (son titre), par clé : montrée au-dessus de la réponse. */
    val questions: SnapshotStateMap<String, String> = mutableStateMapOf()

    private var prefs: android.content.SharedPreferences? = null
    private val json = Json { ignoreUnknownKeys = true }
    private val stringMap = MapSerializer(String.serializer(), String.serializer())

    /** À appeler une fois (le conteneur de l'app) : charge les registres depuis le disque. */
    fun attach(context: Context) {
        if (prefs != null) return
        val loaded = context.applicationContext
            .getSharedPreferences("onyx_card_answers", Context.MODE_PRIVATE)
        prefs = loaded
        decode(loaded.getString(KEY_SAID, null))?.let { said.putAll(it) }
        decode(loaded.getString(KEY_QUESTIONS, null))?.let { questions.putAll(it) }
        decode(loaded.getString(KEY_TICKS, null))?.forEach { (key, packed) ->
            ticks[key] = packed.split(",").mapNotNull { it.trim().toIntOrNull() }
        }
    }

    /** La réponse d'une carte : ce qui a été dit, et sa question quand elle en a une. */
    fun record(card: ReplyCard, saidText: String) {
        record(card.key, saidText, questionOf(card))
    }

    fun record(key: String, saidText: String, question: String? = null) {
        if (key.isEmpty()) return
        said[key] = saidText
        if (question != null) questions[key] = question
        cap(said)
        cap(questions)
        persist()
    }

    /**
     * Une réponse relue dans l'historique (sa note `CardNote`) : elle réenregistre ce qui a été
     * dit, et, pour une liste, ses coches telles que le message les a dites (« done (0,2) »).
     */
    fun recordFromHistory(key: String, saidText: String) {
        if (key.isEmpty()) return
        if (said[key] != saidText) {
            said[key] = saidText
            cap(said)
        }
        if (key.startsWith("checklist|")) {
            val found = tickedIn(saidText)
            if (found != null && ticks[key] != found) {
                ticks[key] = found
                capTicks()
            }
        }
        persist()
    }

    /** Les coches d'une liste, remplacées d'un coup (chaque tape de la vue passe par ici). */
    fun setTicks(key: String, now: List<Int>) {
        ticks[key] = now.sorted()
        capTicks()
        persist()
    }

    /** Marque une demande de clé comme répondue (`set` / `declined`), sous sa clé plate. */
    fun markKey(id: String, outcome: String) {
        said["key|$id"] = outcome
        persist()
    }

    /** La question enregistrée pour une clé, quand la carte elle-même n'est plus là. */
    fun questionForKey(key: String): String? = questions[key]

    /**
     * La question d'une carte, comme la référence la retient : son titre, pour les cartes que la
     * personne répond (review, choice, checklist, form, plan) ; rien pour les autres.
     */
    fun questionOf(card: ReplyCard): String? = when (card) {
        is ReplyCard.Review -> card.title
        is ReplyCard.Choice -> card.title
        is ReplyCard.Checklist -> card.title
        is ReplyCard.Form -> card.title
        is ReplyCard.Plan -> card.title
        else -> null
    }

    /** Les coches qu'un message-réponse a dites (« done (0,2): … »), ou null s'il n'en dit pas. */
    fun tickedIn(saidText: String): List<Int>? {
        val open = saidText.indexOf("done (")
        if (open < 0) return null
        val close = saidText.indexOf(')', open + 6)
        if (close < 0) return null
        return saidText.substring(open + 6, close)
            .split(",").mapNotNull { it.trim().toIntOrNull() }.sorted()
    }

    private fun cap(map: SnapshotStateMap<String, String>) {
        while (map.size > LIMIT) map.remove(map.keys.minOrNull() ?: break)
    }

    private fun capTicks() {
        while (ticks.size > LIMIT) ticks.remove(ticks.keys.minOrNull() ?: break)
    }

    private fun decode(raw: String?): Map<String, String>? =
        raw?.let { runCatching { json.decodeFromString(stringMap, it) }.getOrNull() }

    private fun persist() {
        val store = prefs ?: return
        store.edit()
            .putString(KEY_SAID, json.encodeToString(stringMap, said.toMap()))
            .putString(KEY_QUESTIONS, json.encodeToString(stringMap, questions.toMap()))
            .putString(KEY_TICKS, json.encodeToString(stringMap, ticks.mapValues { it.value.joinToString(",") }))
            .apply()
    }

    private const val KEY_SAID = "said"
    private const val KEY_TICKS = "ticks"
    private const val KEY_QUESTIONS = "questions"
}
