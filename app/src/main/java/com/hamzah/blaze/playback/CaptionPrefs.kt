package com.hamzah.blaze.playback

import android.content.Context

object CaptionPrefs {
    private const val PREFS = "blaze_caption_style"
    private const val KEY_SIZE = "size"
    private const val KEY_POSITION = "position"

    const val DEFAULT_SIZE = 22f
    const val DEFAULT_POSITION = 0.18f

    fun size(context: Context): Float =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat(KEY_SIZE, DEFAULT_SIZE)
            .coerceIn(14f, 40f)

    fun position(context: Context): Float =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat(KEY_POSITION, DEFAULT_POSITION)
            .coerceIn(0f, 1f)

    fun save(context: Context, size: Float, position: Float) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_SIZE, size.coerceIn(14f, 40f))
            .putFloat(KEY_POSITION, position.coerceIn(0f, 1f))
            .apply()
    }
}
