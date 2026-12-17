package com.hamzah.blaze.update

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import com.hamzah.blaze.BuildConfig
import com.hamzah.blaze.i18n.t
import com.hamzah.blaze.i18n.tf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val versionName: String,
    val tagName: String,
    val notes: String,
    val apkUrl: String,
    val sizeBytes: Long
)

sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data object UpToDate : UpdateStatus
    data class Available(val info: UpdateInfo) : UpdateStatus
    data class Downloading(
        val info: UpdateInfo,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateStatus
    data class Ready(val info: UpdateInfo, val file: File) : UpdateStatus
    data class Failed(val info: UpdateInfo?, val message: String) : UpdateStatus
}

object UpdateVersions {
    fun parse(version: String): List<Int> =
        version.trim()
            .trimStart('v', 'V')
            .substringBefore('-')
            .split('.')
            .map { it.toIntOrNull() ?: 0 }

    fun isNewer(latest: String, current: String): Boolean {
        val a = parse(latest)
        val b = parse(current)
        val count = maxOf(a.size, b.size)
        for (index in 0 until count) {
            val left = a.getOrElse(index) { 0 }
            val right = b.getOrElse(index) { 0 }
            if (left != right) return left > right
        }
        return false
    }

    fun same(latest: String, current: String): Boolean = parse(latest) == parse(current)
}

object UpdateNotes {
    fun format(raw: String): String {
        return raw.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filterNot { line ->
                // Keep checksums in GitHub release notes, not in the phone dialog.
                Regex("^[0-9a-fA-F]{64}$").matches(line) ||
                    Regex("^SHA-?256\\b", RegexOption.IGNORE_CASE).containsMatchIn(line)
            }
            .joinToString("\n") { line ->
                var clean = line
                clean = clean.replace(Regex("^#{1,6}\\s*"), "")
                clean = clean.replace(Regex("^[-*+]\\s+"), "• ")
                clean = clean.replace("**", "").replace("__", "").replace("`", "")
                clean
            }
    }

    fun assetUrl(
        json: JSONObject,
        versionName: String,
        supportedAbis: List<String> = Build.SUPPORTED_ABIS.toList()
    ): Pair<String, Long>? {
        val assets = json.optJSONArray("assets") ?: return null
        val candidates = ArrayList<Pair<String, Pair<String, Long>>>()
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            val name = asset.optString("name")
            if (!name.endsWith(".apk", ignoreCase = true) || name.endsWith(".idsig", ignoreCase = true)) {
                continue
            }
            candidates += name to (asset.optString("browser_download_url") to asset.optLong("size", 0L))
        }
        if (candidates.isEmpty()) return null
        // Prefer the smallest APK that matches this device's CPU architecture.
        for (abi in supportedAbis) {
            candidates.firstOrNull { (name, _) ->
                name.contains(versionName) &&
                    (name.contains("-${abi}-") || name.contains("_${abi}_") || name.contains("-${abi}."))
            }?.let { return it.second }
        }
        candidates.firstOrNull { (name, _) ->
            name.contains(versionName) && name.contains("universal", ignoreCase = true)
        }?.let { return it.second }
        candidates.firstOrNull { (name, _) ->
            name.contains(versionName) && name.contains("release", ignoreCase = true)
        }?.let { return it.second }
        return candidates.firstOrNull { (name, _) ->
            name.contains("universal", ignoreCase = true)
        }?.second ?: candidates.firstOrNull { (name, _) ->
            name.contains("release", ignoreCase = true)
        }?.second ?: candidates.first().second
    }
}

/**
 * In-app updater for the GitHub Releases feed. No Google Play services are
 * required: it checks the latest release, shows the What's new screen up to
 * three times per version, downloads the APK, verifies it is signed with the
 * same release key as the installed app, and hands it to Android's installer.
 */
object UpdateManager {
    private const val API_URL = "https://api.github.com/repos/HMZsuper18/blaze/releases/latest"
    private const val PREFS = "blaze_updates"
    private const val MAX_AUTO_SHOWS = 3
    private const val APK_MIME = "application/vnd.android.package-archive"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    val status: StateFlow<UpdateStatus> = _status.asStateFlow()
    private val _showDialog = MutableStateFlow(false)
    val showDialog: StateFlow<Boolean> = _showDialog.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var downloadJob: Job? = null
    @Volatile
    private var launchCheckStarted = false

    fun availableVersion(current: UpdateStatus): String? = when (current) {
        is UpdateStatus.Available -> current.info.versionName
        is UpdateStatus.Downloading -> current.info.versionName
        is UpdateStatus.Ready -> current.info.versionName
        is UpdateStatus.Failed -> current.info?.versionName
        else -> null
    }

    fun checkOnLaunch(context: Context) {
        if (launchCheckStarted) return
        launchCheckStarted = true
        val ctx = context.applicationContext
        scope.launch { performCheck(ctx, auto = true) }
    }

    fun checkManually(context: Context) {
        val ctx = context.applicationContext
        val current = _status.value
        if (
            current is UpdateStatus.Available ||
            current is UpdateStatus.Downloading ||
            current is UpdateStatus.Ready ||
            (current is UpdateStatus.Failed && current.info != null)
        ) {
            _showDialog.value = true
            return
        }
        if (current is UpdateStatus.Checking) return
        scope.launch {
            _status.value = UpdateStatus.Checking
            val info = runCatching { fetchLatest(ctx) }.getOrNull()
            if (info == null) {
                _status.value = UpdateStatus.Idle
                _message.value = "Could not check for updates. Check your internet connection."
                return@launch
            }
            if (!UpdateVersions.isNewer(info.versionName, BuildConfig.VERSION_NAME)) {
                _status.value = UpdateStatus.UpToDate
                _message.value = "Blaze is up to date"
                return@launch
            }
            _status.value = prepare(ctx, info)
            _showDialog.value = true
        }
    }

    fun dismissDialog() {
        _showDialog.value = false
    }

    fun consumeMessage() {
        _message.value = null
    }

    private suspend fun performCheck(ctx: Context, auto: Boolean) {
        val info = runCatching { fetchLatest(ctx) }.getOrNull()
        if (info == null || !UpdateVersions.isNewer(info.versionName, BuildConfig.VERSION_NAME)) {
            _status.value = UpdateStatus.UpToDate
            return
        }
        _status.value = prepare(ctx, info)
        if (auto) {
            val shown = shownCount(ctx, info.versionName)
            if (shown < MAX_AUTO_SHOWS) {
                setShownCount(ctx, info.versionName, shown + 1)
                _showDialog.value = true
            }
        }
    }

    private fun prepare(ctx: Context, info: UpdateInfo): UpdateStatus {
        val file = apkFile(ctx, info.versionName)
        val id = savedDownloadId(ctx, info.versionName)
        if (id != -1L) {
            val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
            val state = dm?.let { runCatching { queryDownload(it, id) }.getOrNull() }
            if (dm != null && state != null) {
                when (state.status) {
                    DownloadManager.STATUS_PENDING,
                    DownloadManager.STATUS_RUNNING,
                    DownloadManager.STATUS_PAUSED -> {
                        val total = state.total.takeIf { it > 0L } ?: info.sizeBytes
                        val status = UpdateStatus.Downloading(
                            info,
                            state.downloaded.coerceAtLeast(0L),
                            total
                        )
                        if (downloadJob?.isActive != true) {
                            downloadJob = scope.launch { awaitDownload(ctx, info, id) }
                        }
                        return status
                    }
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        if (verifyDownloaded(ctx, dm, id, info)) {
                            return UpdateStatus.Ready(info, file)
                        }
                        runCatching { dm.remove(id) }
                        clearDownloadId(ctx, info.versionName)
                    }
                    else -> {
                        runCatching { dm.remove(id) }
                        clearDownloadId(ctx, info.versionName)
                    }
                }
            } else {
                clearDownloadId(ctx, info.versionName)
            }
        }
        if (file.exists()) file.delete()
        return UpdateStatus.Available(info)
    }

    private fun fetchLatest(ctx: Context): UpdateInfo? {
        val connection = (URL(API_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Blaze-Android")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            if (json.optBoolean("draft", false) || json.optBoolean("prerelease", false)) return null
            val tag = json.optString("tag_name").trim()
            val version = tag.trimStart('v', 'V')
            if (version.isBlank()) return null
            val (url, size) = UpdateNotes.assetUrl(json, version) ?: return null
            if (url.isBlank()) return null
            return UpdateInfo(
                versionName = version,
                tagName = tag,
                notes = UpdateNotes.format(json.optString("body")),
                apkUrl = url,
                sizeBytes = size
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            return null
        } finally {
            connection.disconnect()
        }
    }

    fun startDownload(context: Context) {
        val ctx = context.applicationContext
        val info = when (val current = _status.value) {
            is UpdateStatus.Available -> current.info
            is UpdateStatus.Failed -> current.info
            else -> null
        } ?: return
        if (downloadJob?.isActive == true) return
        downloadJob = scope.launch {
            try {
                val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                if (dm == null) {
                    _status.value = UpdateStatus.Failed(
                        info,
                        "Downloads are unavailable on this device. Try again."
                    )
                    return@launch
                }
                val file = apkFile(ctx, info.versionName)
                file.parentFile?.mkdirs()
                if (file.exists()) file.delete()
                val oldId = savedDownloadId(ctx, info.versionName)
                if (oldId != -1L) {
                    runCatching { dm.remove(oldId) }
                    clearDownloadId(ctx, info.versionName)
                }
                val request = DownloadManager.Request(Uri.parse(info.apkUrl)).apply {
                    setTitle("Blaze ${info.versionName}")
                    setDescription(t(ctx, "Downloading update"))
                    setMimeType(APK_MIME)
                    setNotificationVisibility(
                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                    )
                    setDestinationInExternalFilesDir(
                        ctx,
                        Environment.DIRECTORY_DOWNLOADS,
                        file.name
                    )
                    setAllowedOverMetered(true)
                    setAllowedOverRoaming(true)
                    addRequestHeader("User-Agent", "Blaze-Android")
                }
                val id = dm.enqueue(request)
                saveDownloadId(ctx, info.versionName, id)
                _status.value = UpdateStatus.Downloading(info, 0L, info.sizeBytes)
                awaitDownload(ctx, info, id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                _status.value = UpdateStatus.Failed(
                    info,
                    "Could not start the download. Check your connection and try again."
                )
            }
        }
    }

    private suspend fun awaitDownload(ctx: Context, info: UpdateInfo, id: Long) {
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return
        val file = apkFile(ctx, info.versionName)
        while (currentCoroutineContext().isActive) {
            delay(300)
            val state = runCatching { queryDownload(dm, id) }.getOrNull()
            if (state == null) {
                clearDownloadId(ctx, info.versionName)
                _status.value = UpdateStatus.Failed(
                    info,
                    "Download interrupted. Check your connection and try again."
                )
                return
            }
            when (state.status) {
                DownloadManager.STATUS_PENDING,
                DownloadManager.STATUS_RUNNING,
                DownloadManager.STATUS_PAUSED -> {
                    val total = state.total.takeIf { it > 0L } ?: info.sizeBytes
                    var downloaded = state.downloaded.coerceAtLeast(0L)
                    if (total > 0L) downloaded = downloaded.coerceAtMost(total)
                    _status.value = UpdateStatus.Downloading(info, downloaded, total)
                }
                DownloadManager.STATUS_SUCCESSFUL -> {
                    if (verifyDownloaded(ctx, dm, id, info)) {
                        _status.value = UpdateStatus.Ready(info, file)
                    } else {
                        if (file.exists()) file.delete()
                        runCatching { dm.remove(id) }
                        clearDownloadId(ctx, info.versionName)
                        _status.value = UpdateStatus.Failed(
                            info,
                            "The downloaded file failed verification. Tap Try again."
                        )
                    }
                    return
                }
                DownloadManager.STATUS_FAILED -> {
                    if (file.exists()) file.delete()
                    runCatching { dm.remove(id) }
                    clearDownloadId(ctx, info.versionName)
                    _status.value = UpdateStatus.Failed(info, failureMessage(state.reason))
                    return
                }
                else -> Unit
            }
        }
    }

    private fun failureMessage(reason: Int): String = when (reason) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE ->
            "Not enough storage space for the update."
        DownloadManager.ERROR_DEVICE_NOT_FOUND ->
            "Storage is unavailable. Free up space and try again."
        DownloadManager.ERROR_FILE_ERROR,
        DownloadManager.ERROR_FILE_ALREADY_EXISTS ->
            "Could not save the update. Tap Try again."
        DownloadManager.ERROR_UNHANDLED_HTTP_CODE,
        DownloadManager.ERROR_TOO_MANY_REDIRECTS ->
            "Download failed. Tap Try again."
        else ->
            "Download interrupted. Check your connection and try again."
    }

    private data class DownloadState(
        val status: Int,
        val downloaded: Long,
        val total: Long,
        val reason: Int
    )

    private fun queryDownload(dm: DownloadManager, id: Long): DownloadState? {
        return dm.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            DownloadState(
                status = cursor.getInt(
                    cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                ),
                downloaded = cursor.getLong(
                    cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                ),
                total = cursor.getLong(
                    cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                ),
                reason = cursor.getInt(
                    cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)
                )
            )
        }
    }

    fun install(context: Context) {
        val ctx = context.applicationContext
        val ready = _status.value as? UpdateStatus.Ready ?: return
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
        val id = savedDownloadId(ctx, ready.info.versionName)
        val openedInstaller = runCatching {
            if (dm == null || id == -1L) return@runCatching false
            val uri = dm.getUriForDownloadedFile(id) ?: return@runCatching false
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!openedInstaller) {
            val opened = runCatching {
                ctx.startActivity(
                    Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            }.getOrDefault(false)
            if (!opened) {
                _status.value = UpdateStatus.Failed(
                    ready.info,
                    "Could not open the update. Open Downloads and tap the Blaze update file."
                )
            }
        }
    }

    /**
     * Verifies the APK from DownloadManager's own content handle, so no
     * storage permission is needed to read the downloaded update.
     */
    private fun verifyDownloaded(
        ctx: Context,
        dm: DownloadManager,
        id: Long,
        info: UpdateInfo
    ): Boolean {
        val temp = File(ctx.cacheDir, "update-verify.apk")
        return try {
            val descriptor = runCatching { dm.openDownloadedFile(id) }.getOrNull()
                ?: return false
            ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                FileOutputStream(temp).use { output -> input.copyTo(output) }
            }
            verifyApk(ctx, temp, info)
        } catch (_: Throwable) {
            false
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun verifyApk(ctx: Context, file: File, info: UpdateInfo): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        val pm = ctx.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val archive = runCatching {
            pm.getPackageArchiveInfo(file.absolutePath, flags)
        }.getOrNull() ?: return false
        if (archive.packageName != ctx.packageName) return false
        if (!UpdateVersions.same(archive.versionName ?: return false, info.versionName)) return false
        val own = runCatching {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(ctx.packageName, flags)
        }.getOrNull() ?: return false
        val ownCerts = certDigests(own).ifEmpty { legacyCertDigests(own) }
        val archiveCerts = certDigests(archive).ifEmpty {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES)
                }.getOrNull()?.let { legacyCertDigests(it) } ?: emptyList()
            } else {
                emptyList()
            }
        }
        if (ownCerts.isEmpty() || archiveCerts.isEmpty()) return false
        return ownCerts.any { ownCert ->
            archiveCerts.any { archiveCert -> ownCert.contentEquals(archiveCert) }
        }
    }

    @Suppress("DEPRECATION")
    private fun legacyCertDigests(info: PackageInfo): List<ByteArray> =
        info.signatures?.map { it.toByteArray() } ?: emptyList()

    private fun certDigests(info: PackageInfo): List<ByteArray> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo ?: return emptyList()
            val certificates = if (signing.hasMultipleSigners()) {
                signing.apkContentsSigners
            } else {
                signing.signingCertificateHistory
            }
            certificates?.map { it.toByteArray() } ?: emptyList()
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.map { it.toByteArray() } ?: emptyList()
        }
    }

    private fun apkFile(ctx: Context, version: String): File {
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir
        return File(dir, "Blaze-$version.apk")
    }

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun savedDownloadId(ctx: Context, version: String): Long =
        prefs(ctx).getLong("download_$version", -1L)

    private fun saveDownloadId(ctx: Context, version: String, id: Long) {
        prefs(ctx).edit().putLong("download_$version", id).apply()
    }

    private fun clearDownloadId(ctx: Context, version: String) {
        prefs(ctx).edit().remove("download_$version").apply()
    }

    private fun shownCount(ctx: Context, version: String): Int =
        prefs(ctx).getInt("shown_$version", 0)

    private fun setShownCount(ctx: Context, version: String, count: Int) {
        prefs(ctx).edit().putInt("shown_$version", count).apply()
    }
}
