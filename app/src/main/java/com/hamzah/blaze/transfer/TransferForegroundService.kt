package com.hamzah.blaze.transfer

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.hamzah.blaze.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class TransferForegroundService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var started = false

    override fun onCreate() {
        super.onCreate()
        TransferNotifications.createChannels(this)
        scope.launch {
            TransferManager.uiState.collect { state ->
                if (started) {
                    val notification = TransferNotifications.buildProgress(this@TransferForegroundService, state)
                    runCatching {
                        NotificationManagerCompat.from(this@TransferForegroundService)
                            .notify(TransferNotifications.FOREGROUND_ID, notification)
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = TransferNotifications.buildProgress(this, TransferManager.uiState.value)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    TransferNotifications.FOREGROUND_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(TransferNotifications.FOREGROUND_ID, notification)
            }
            started = true
        } catch (error: Exception) {
            started = false
            Log.w("BlazeTransfer", "service startForeground failed", error)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        started = false
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
