package com.onyx.app.data.model

/**
 * **What the person thought of what the agents brought them unasked** (`AgentFeedback`
 * in the reference): More Like This or Fewer Like This on an idea or a heads-up, Useful
 * or Not Useful on a briefing. Kept on the phone and said to the agent in the prompts
 * of the jobs that make them ([DailyJob]), so it costs nothing in a chat: the agent
 * reads it only when it runs one. The newest [MOST] each way, for a month.
 *
 * Pure rules over the kept list; the store on the phone keeps the list itself.
 */
data class AgentFeedback(
    val topic: Topic,
    /** The idea's title, the heads-up's event, the briefing's name. */
    val title: String,
    val agent: String,
    val liked: Boolean,
    val at: Long,
) {
    enum class Topic(val wire: String) {
        IDEA("idea"),
        HEADS_UP("headsUp"),
        BRIEFING("briefing");

        companion object {
            fun fromWire(value: String?): Topic? = entries.firstOrNull { it.wire == value }
        }
    }

    companion object {
        const val MOST = 8
        const val KEPT_FOR = 30L * 86_400_000

        /** The kept ones: younger than a month, newest first as recorded. */
        fun kept(all: List<AgentFeedback>, now: Long): List<AgentFeedback> =
            all.filter { now - it.at < KEPT_FOR }

        /**
         * Said of one: the last word on the same thing replaces the one before, and
         * each topic keeps at most [MOST] each way.
         */
        fun record(
            all: List<AgentFeedback>,
            topic: Topic,
            title: String,
            agent: String,
            liked: Boolean,
            now: Long,
        ): List<AgentFeedback> {
            val clean = title.trim()
            if (clean.isEmpty()) return kept(all, now)
            val before = kept(all, now).filter {
                it.topic != topic || it.title.lowercase() != clean.lowercase()
            }
            val said = AgentFeedback(topic, clean.take(80), agent, liked, now)
            val counts = mutableMapOf<String, Int>()
            return (listOf(said) + before).filter { item ->
                val side = "${item.topic.wire}/${item.liked}"
                val n = (counts[side] ?: 0) + 1
                counts[side] = n
                n <= MOST
            }
        }

        /**
         * What a job's prompt says of it, or null when there's nothing. Words to the
         * model: English, as the reference writes them.
         */
        fun note(forTopics: Set<Topic>, all: List<AgentFeedback>, now: Long): String? {
            val said = kept(all, now).filter { it.topic in forTopics }
            if (said.isEmpty()) return null
            fun quoted(items: List<AgentFeedback>): String =
                items.joinToString(", ") { "\"${it.title}\"" }
            val parts = mutableListOf<String>()
            for (topic in listOf(Topic.IDEA, Topic.HEADS_UP, Topic.BRIEFING)) {
                if (topic !in forTopics) continue
                val liked = said.filter { it.topic == topic && it.liked }
                val not = said.filter { it.topic == topic && !it.liked }
                val (more, fewer) = when (topic) {
                    Topic.IDEA -> "Ideas they wanted more like" to "ideas they wanted fewer like"
                    Topic.HEADS_UP -> "Heads-ups they wanted more like" to "heads-ups they didn't need"
                    Topic.BRIEFING -> "Briefings they found useful" to "briefings they didn't find useful"
                }
                if (liked.isNotEmpty()) parts += "$more: ${quoted(liked)}."
                if (not.isNotEmpty()) parts += "${fewer.replaceFirstChar { it.uppercase() }}: ${quoted(not)}."
            }
            if (parts.isEmpty()) return null
            return "What the user said of earlier ones (let it guide what you choose; don't mention it): " +
                parts.joinToString(" ")
        }
    }
}
