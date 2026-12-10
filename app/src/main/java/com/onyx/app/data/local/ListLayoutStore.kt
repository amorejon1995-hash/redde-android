package com.onyx.app.data.local

import android.content.Context

/** How a watch list is drawn: its posters in rows, as tickets, or one large poster at a time. */
enum class FilmLayout(val wire: String, val label: String) {
    LIST("list", "List"),
    TICKETS("tickets", "Ticket Stubs"),
    SHELF("shelf", "Shelf"),
    ;

    companion object {
        fun fromWire(raw: String?): FilmLayout = entries.firstOrNull { it.wire == raw } ?: LIST
    }
}

/** How a to-do list is drawn: the reference's five (`Settings.TodoLayout`). */
enum class TodoLayout(val wire: String, val label: String) {
    BY_WHEN("byWhen", "By When"),
    NEXT_UP("nextUp", "Next Up"),
    HELP("help", "Agent Can Help"),
    WEEK("week", "Week"),
    NOTEPAD("notepad", "Notepad"),
    ;

    companion object {
        fun fromWire(raw: String?): TodoLayout = entries.firstOrNull { it.wire == raw } ?: BY_WHEN
    }
}

/**
 * **How each list is drawn, kept on this phone — per connection, per list.**
 *
 * The reference keeps these in its settings (`Settings.filmLayout(forList:)`,
 * `Settings.todoLayout(forList:)`): a look the person picked for one list, not a fact the
 * Hermes keeps. Keyed by the connection's roster scope, as the other kept copies are.
 */
class ListLayoutStore(private val text: TextStore) {

    constructor(context: Context) : this(PreferencesTextStore(context, PREFERENCES))

    fun filmLayout(scope: String, listId: String): FilmLayout =
        FilmLayout.fromWire(text.get("film:$scope:$listId"))

    fun setFilmLayout(scope: String, listId: String, layout: FilmLayout) =
        text.put("film:$scope:$listId", layout.wire)

    fun todoLayout(scope: String, listId: String): TodoLayout =
        TodoLayout.fromWire(text.get("todo:$scope:$listId"))

    fun setTodoLayout(scope: String, listId: String, layout: TodoLayout) =
        text.put("todo:$scope:$listId", layout.wire)

    companion object {
        const val PREFERENCES = "onyx_list_layouts"
    }
}
