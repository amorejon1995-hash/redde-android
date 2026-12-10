package com.onyx.app.data.local

import android.content.Context

/**
 * **The last goals and lists a Hermes answered with, kept on this phone — per connection.**
 *
 * The reference keeps its goals and lists in its app group (`GoalReport.all`,
 * `TodayLists.cached`) and shows them while the next read is in flight: a list that vanished
 * for the second a refresh takes would read as a list lost. The copy here is the plugin's own
 * words (its `goals list` / `lists list` output), parsed again on read, so the kept shape can
 * never drift from the wire's. It never replaces the server: a successful refresh overwrites
 * it, and a server that stops serving them shows its problem over the kept copy.
 *
 * The key is the connection's roster scope, as for the kept roster ([BotRosterCache]): one
 * server's goals never stand in for another's.
 */
class GoalListCache(private val text: TextStore) {

    constructor(context: Context) : this(PreferencesTextStore(context, PREFERENCES))

    /** The kept `goals list` output for this connection, or null where none was ever read. */
    fun goals(scope: String): String? = text.get("goals:" + scope)

    fun keepGoals(scope: String, output: String) = text.put("goals:" + scope, output)

    /** The kept `lists list` output for this connection, or null where none was ever read. */
    fun lists(scope: String): String? = text.get("lists:" + scope)

    fun keepLists(scope: String, output: String) = text.put("lists:" + scope, output)

    /** How a goal's page is drawn (its layout pick), kept per connection and goal. */
    fun goalLayout(scope: String, goalId: String): String? = text.get("layout:$scope:$goalId")

    fun keepGoalLayout(scope: String, goalId: String, layout: String) =
        text.put("layout:$scope:$goalId", layout)

    companion object {
        const val PREFERENCES = "onyx_goal_lists"
    }
}
