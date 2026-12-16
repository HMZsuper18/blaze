package com.hamzah.blaze.playback

import android.content.Context

object CaptionPrefs {
    private const val PREFS = "blaze_caption_style"
    private const val KEY_SIZE = "size"
    private const val KEY_POSITION = "position"
    private const val KEY_X = "x"
    private const val KEY_Y = "y"
    private const val KEY_ROTATION = "rotation"

    const val MIN_SIZE = 12f
    const val MAX_SIZE = 64f
    const val DEFAULT_SIZE = 22f
    const val DEFAULT_X = 0.5f
    const val DEFAULT_Y = 0.78f

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun size(context: Context): Float =
        prefs(context).getFloat(KEY_SIZE, DEFAULT_SIZE).coerceIn(MIN_SIZE, MAX_SIZE)

    fun x(context: Context): Float =
        prefs(context).getFloat(KEY_X, DEFAULT_X).coerceIn(0f, 1f)

    fun y(context: Context): Float {
        val preferences = prefs(context)
        if (preferences.contains(KEY_Y)) {
            return preferences.getFloat(KEY_Y, DEFAULT_Y).coerceIn(0f, 1f)
        }
        if (preferences.contains(KEY_POSITION)) {
            val legacy = preferences.getFloat(KEY_POSITION, 0.18f).coerceIn(0f, 1f)
            return (0.90f - 0.78f * legacy).coerceIn(0.10f, 0.90f)
        }
        return DEFAULT_Y
    }

    fun save(context: Context, size: Float, x: Float, y: Float) {
        prefs(context).edit()
            .putFloat(KEY_SIZE, size.coerceIn(MIN_SIZE, MAX_SIZE))
            .putFloat(KEY_X, x.coerceIn(0f, 1f))
            .putFloat(KEY_Y, y.coerceIn(0f, 1f))
            .remove(KEY_POSITION)
            .remove(KEY_ROTATION)
            .apply()
    }
}
