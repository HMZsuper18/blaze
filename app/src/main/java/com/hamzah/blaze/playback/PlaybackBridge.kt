package com.hamzah.blaze.playback

import android.content.Context

object PlaybackBridge {
    private const val PREFS = "blaze_playback"
    private const val KEY_VOLUME = "volume_percent"

    private var volumeSetter: ((Int) -> Unit)? = null

    fun attach(setter: (Int) -> Unit) {
        volumeSetter = setter
    }

    fun detach() {
        volumeSetter = null
    }

    fun setVolumePercent(context: Context, percent: Int) {
        val value = percent.coerceIn(0, 500)
        saveVolume(context, value)
        volumeSetter?.invoke(value)
    }

    fun loadVolume(context: Context): Int {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_VOLUME, 100)
            .coerceIn(0, 500)
    }

    private fun saveVolume(context: Context, percent: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_VOLUME, percent)
            .apply()
    }
}
