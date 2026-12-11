package com.onyx.app.data.local

import android.content.Context

/**
 * **The 2.8 settings kept on this phone (R6)**: the default bot, per
 * connection (the reference's `defaultBots`), and the chat background — its
 * picture's file and how much of it shows through the theme's page colour
 * (`chatBackgroundShows`: 0 is the plain page, 1 the picture at full strength).
 * The picture itself lives in the app's own files, copied there by Settings;
 * this store keeps only where and how much.
 */
class R6SettingsStore(private val text: TextStore) {

    constructor(context: Context) : this(PreferencesTextStore(context, PREFERENCES))

    /** The bot Redde opens on for this connection, or null for the roster's first. */
    fun defaultBot(scope: String): String? = text.get("default-bot:$scope")?.ifEmpty { null }

    fun setDefaultBot(scope: String, profile: String?) =
        text.put("default-bot:$scope", profile ?: "")

    /** How much of the background picture shows, 0…1 (the reference's standard: 0.35). */
    fun backgroundShows(): Double =
        text.get("background-shows")?.toDoubleOrNull()?.coerceIn(0.0, 1.0) ?: STANDARD_SHOWS

    fun setBackgroundShows(shows: Double) =
        text.put("background-shows", shows.coerceIn(0.0, 1.0).toString())

    /** Whether a background picture is kept (one picture, as the reference keeps one). */
    fun hasBackground(): Boolean = text.get("background") == "1"

    fun setHasBackground(kept: Boolean) =
        text.put("background", if (kept) "1" else "")

    companion object {
        const val PREFERENCES: String = "onyx_r6_settings"
        const val STANDARD_SHOWS: Double = 0.35
    }
}
