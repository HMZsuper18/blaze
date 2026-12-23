package com.hamzah.blaze.transfer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.hamzah.blaze.MainActivity
import com.hamzah.blaze.R
import com.hamzah.blaze.i18n.t
import com.hamzah.blaze.i18n.tf
import com.hamzah.blaze.util.Formatters
import kotlin.math.roundToInt

object TransferNotifications {
    const val CHANNEL_PROGRESS = "blaze_transfer_progress"
    const val CHANNEL_DONE = "blaze_transfer_done"
    const val FOREGROUND_ID = 2101
    private const val DONE_ID = 2102

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val progress = NotificationChannel(
            CHANNEL_PROGRESS,
            t(context, "Nearby transfer"),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = t(context, "Nearby transfer and receive progress")
            setShowBadge(false)
        }
        val done = NotificationChannel(
            CHANNEL_DONE,
            t(context, "Transfer results"),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = t(context, "Completed nearby transfers")
        }
        manager.createNotificationChannel(progress)
        manager.createNotificationChannel(done)
    }

    fun buildProgress(context: Context, state: TransferUiState): Notification {
        val outgoing = state.outgoing?.takeIf { it.phase.isActive }
        val incoming = state.incomingActive.firstOrNull { it.phase.isActive }
        val pending = state.incomingPending.firstOrNull()
        val title: String
        val text: String
        val percent: Int
        val indeterminate: Boolean
        when {
            outgoing != null -> {
                title = tf(context, "Sending to %s", outgoing.peerName.ifBlank { "Blaze device" })
                text = statusText(context, outgoing)
                percent = (outgoing.progressFraction * 100f).roundToInt()
                indeterminate = outgoing.phase in setOf(
                    TransferPhase.CONNECTING,
                    TransferPhase.WAITING_APPROVAL,
                    TransferPhase.VERIFYING
                )
            }

            incoming != null -> {
                title = tf(context, "Receiving from %s", incoming.peerName.ifBlank { "Blaze device" })
                text = statusText(context, incoming)
                percent = (incoming.progressFraction * 100f).roundToInt()
                indeterminate = incoming.phase == TransferPhase.VERIFYING
            }

            pending != null && state.receiveReady -> {
                title = t(context, "Incoming transfer request")
                text = tf(context, "%s wants to send %d files", pending.senderName, TransferProtocol.mediaCount(pending.files))
                percent = 0
                indeterminate = true
            }

            state.receiveReady -> {
                title = t(context, "Ready to receive")
                text = t(context, "Waiting for a nearby device to send media.")
                percent = 0
                indeterminate = true
            }

            else -> {
                title = t(context, "Nearby transfer")
                text = t(context, "Preparing transfer…")
                percent = 0
                indeterminate = true
            }
        }
        return NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setProgress(100, percent.coerceIn(0, 100), indeterminate)
            .setContentIntent(openApp(context))
            .build()
    }

    fun notifyReceived(context: Context, peerName: String) {
        notifyDone(context, t(context, "Transfer complete"), tf(context, "Files received from %s", peerName.ifBlank { "Blaze device" }))
    }

    fun notifySent(context: Context, peerName: String) {
        notifyDone(context, t(context, "Transfer complete"), tf(context, "Files sent to %s", peerName.ifBlank { "Blaze device" }))
    }

    private fun notifyDone(context: Context, title: String, text: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(DONE_ID, notification) }
    }

    private fun statusText(context: Context, session: TransferSessionUi): String {
        return when (session.phase) {
            TransferPhase.CONNECTING -> t(context, "Connecting…")
            TransferPhase.WAITING_APPROVAL -> t(context, "Waiting for approval")
            TransferPhase.PAUSED -> t(context, "Paused")
            TransferPhase.RECONNECTING -> t(context, "Reconnecting…")
            TransferPhase.VERIFYING -> t(context, "Verifying files…")
            TransferPhase.COMPLETED -> t(context, "Completed")
            TransferPhase.FAILED -> t(context, "Transfer failed")
            TransferPhase.CANCELED -> t(context, "Canceled")
            TransferPhase.TRANSFERRING -> {
                val percent = (session.progressFraction * 100f).roundToInt()
                if (session.speedBytesPerSec > 0) {
                    tf(context, "%d%% • %s/s", percent, Formatters.bytes(session.speedBytesPerSec))
                } else {
                    tf(context, "%d%%", percent)
                }
            }
        }
    }

    private fun openApp(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            2100,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
