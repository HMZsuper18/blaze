package com.hamzah.blaze.util

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager
import android.util.Log

object AmbientMode {
    private const val TAG = "BlazeAmbient"
    private const val MIN_MEMORY_CLASS_MB = 192
    private const val MIN_TOTAL_RAM_BYTES = 3L * 1024L * 1024L * 1024L
    private const val MIN_CORES = 4
    private const val MIN_GLES_VERSION = 0x30000

    @Volatile
    private var cachedCapable: Boolean? = null

    fun isEnabled(context: Context): Boolean {
        if (!isCapable(context)) return false
        val powerManager = context.getSystemService(PowerManager::class.java)
        return powerManager?.isPowerSaveMode != true
    }

    fun isCapable(context: Context): Boolean {
        cachedCapable?.let { return it }
        synchronized(this) {
            cachedCapable?.let { return it }
            val appContext = context.applicationContext
            val activityManager = appContext.getSystemService(ActivityManager::class.java)
            val memoryInfo = ActivityManager.MemoryInfo()
            runCatching { activityManager?.getMemoryInfo(memoryInfo) }

            val lowRam = activityManager?.isLowRamDevice == true
            val memoryClass = activityManager?.memoryClass ?: 0
            val totalRam = memoryInfo.totalMem
            val cores = Runtime.getRuntime().availableProcessors()
            val gles = activityManager?.deviceConfigurationInfo?.reqGlEsVersion ?: 0

            val capable = !lowRam &&
                memoryClass >= MIN_MEMORY_CLASS_MB &&
                totalRam >= MIN_TOTAL_RAM_BYTES &&
                cores >= MIN_CORES &&
                gles >= MIN_GLES_VERSION

            Log.i(
                TAG,
                "Device ambient capability ${if (capable) "enabled" else "disabled"}: " +
                    "lowRam=$lowRam memoryClass=${memoryClass}MB ram=${totalRam / (1024 * 1024)}MB " +
                    "cores=$cores gles=0x${gles.toString(16)}"
            )
            cachedCapable = capable
            return capable
        }
    }
}
