package com.hamzah.blaze.ui

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hamzah.blaze.R
import com.hamzah.blaze.i18n.tr
import com.hamzah.blaze.i18n.trf
import com.hamzah.blaze.update.UpdateManager
import com.hamzah.blaze.update.UpdateStatus
import kotlin.math.roundToInt

@Composable
fun UpdateDialog(
    status: UpdateStatus,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    val info = when (status) {
        is UpdateStatus.Available -> status.info
        is UpdateStatus.Downloading -> status.info
        is UpdateStatus.Ready -> status.info
        is UpdateStatus.Failed -> status.info
        else -> null
    }
    val notes = info?.notes?.takeIf { it.isNotBlank() } ?: tr("Improvements and bug fixes.")
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val dialogFade by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(280, easing = FastOutSlowInEasing),
        label = "updateDialogFade"
    )
    val dimAlpha by animateFloatAsState(
        targetValue = if (shown) 0.55f else 0f,
        animationSpec = tween(260, easing = FastOutSlowInEasing),
        label = "updateDialogDim"
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = dimAlpha))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 620.dp)
                    .fillMaxHeight(0.94f)
                    .graphicsLayer {
                        alpha = dialogFade
                    },
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 4.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 24.dp, end = 12.dp, top = 14.dp, bottom = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (status is UpdateStatus.Ready) tr("Ready to install") else tr("What's new"),
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (info != null) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "Blaze ${info.versionName}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                painter = painterResource(R.drawable.ic_cancel),
                                contentDescription = tr("Close update screen"),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(end = 12.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(
                                text = notes,
                                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (status is UpdateStatus.Ready) {
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    text = tr("The update has been downloaded and verified. Tap Install update to finish."),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (status is UpdateStatus.Failed) {
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    text = tr(status.message),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (info != null && status !is UpdateStatus.Downloading) {
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = trf(
                                        "Download size: %s",
                                        Formatter.formatShortFileSize(context, info.sizeBytes.coerceAtLeast(0L))
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (status is UpdateStatus.Downloading) {
                        val total = status.totalBytes
                        val fraction = if (total > 0L) {
                            (status.downloadedBytes.toFloat() / total).coerceIn(0f, 1f)
                        } else {
                            null
                        }
                        Spacer(Modifier.height(12.dp))
                        BlazeLinearProgress(
                            progress = fraction,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 12.dp),
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            height = 8.dp
                        )
                        Spacer(Modifier.height(8.dp))
                        val percent = fraction?.let { (it * 100f).roundToInt().coerceIn(0, 100) }
                        Text(
                            text = buildString {
                                if (percent != null) append("$percent% • ")
                                append(Formatter.formatShortFileSize(context, status.downloadedBytes))
                                if (total > 0L) {
                                    append(" / ")
                                    append(Formatter.formatShortFileSize(context, total))
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (status is UpdateStatus.Ready) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 12.dp),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_warning),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = tr("Google Play may scan the update"),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    text = tr("Because Blaze is not from the Play Store, Android may show a Play Protect scan or warning before installing."),
                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = tr("Blaze checks that the update is signed with the same key as your installed app. If asked, tap Scan app; if the install option is hidden, open More details and choose Install anyway. You do not need to turn off Play Protect."),
                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    val buttonLabel = when (status) {
                        is UpdateStatus.Downloading -> {
                            val percent = if (status.totalBytes > 0L) {
                                (status.downloadedBytes.toFloat() / status.totalBytes * 100f)
                                    .roundToInt()
                                    .coerceIn(0, 100)
                            } else {
                                null
                            }
                            if (percent != null) trf("Downloading… %d%%", percent) else tr("Downloading…")
                        }
                        is UpdateStatus.Ready -> tr("Install update")
                        is UpdateStatus.Failed -> tr("Try again")
                        else -> tr("Update now")
                    }
                    val enabled = status is UpdateStatus.Available ||
                        status is UpdateStatus.Ready ||
                        (status is UpdateStatus.Failed && status.info != null)
                    Button(
                        onClick = {
                            when (status) {
                                is UpdateStatus.Available, is UpdateStatus.Failed ->
                                    UpdateManager.startDownload(context)
                                is UpdateStatus.Ready -> UpdateManager.install(context)
                                else -> Unit
                            }
                        },
                        enabled = enabled,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 12.dp)
                            .height(58.dp)
                    ) {
                        Text(
                            text = buttonLabel,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
        }
    }
}
