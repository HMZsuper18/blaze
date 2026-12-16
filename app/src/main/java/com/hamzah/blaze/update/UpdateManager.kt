package com.hamzah.blaze.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.hamzah.blaze.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    private var pendingPermission = false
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
        if (file.isFile && verifyApk(ctx, file, info)) {
            return UpdateStatus.Ready(info, file)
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
            val target = apkFile(ctx, info.versionName)
            target.parentFile?.mkdirs()
            val part = File(target.parentFile, target.name + ".part")
            runCatching {
                if (info.sizeBytes > 0L && part.isFile && part.length() > info.sizeBytes) {
                    part.delete()
                }
                val existing = if (part.isFile) part.length() else 0L
                val connection = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Blaze-Android")
                    setRequestProperty("Accept", "application/octet-stream")
                    if (existing > 0L) {
                        setRequestProperty("Range", "bytes=$existing-")
                    }
                }
                try {
                    val code = connection.responseCode
                    if (code == 416) {
                        part.delete()
                        error("Download interrupted. Tap Try again.")
                    }
                    if (code !in 200..299) error("Download failed (HTTP $code)")
                    val append = existing > 0L && code == 206
                    var downloaded = if (append) existing else 0L
                    val length = connection.contentLengthLong
                    val total = when {
                        append && length >= 0L -> existing + length
                        length > 0L -> length
                        else -> info.sizeBytes
                    }
                    var lastEmit = 0L
                    _status.value = UpdateStatus.Downloading(info, downloaded, total)
                    connection.inputStream.use { input ->
                        FileOutputStream(part, append).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (isActive) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= 150L) {
                                    lastEmit = now
                                    _status.value = UpdateStatus.Downloading(info, downloaded, total)
                                }
                            }
                        }
                    }
                    if (info.sizeBytes > 0L && downloaded != info.sizeBytes) {
                        error("Download interrupted. Check your connection and try again.")
                    }
                    _status.value = UpdateStatus.Downloading(info, downloaded, total)
                    if (!verifyApk(ctx, part, info)) {
                        part.delete()
                        error("The downloaded file failed verification")
                    }
                    if (target.exists()) target.delete()
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                    _status.value = UpdateStatus.Ready(info, target)
                } finally {
                    connection.disconnect()
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                val message = error.message.orEmpty()
                val friendly = when {
                    message.startsWith("Download failed") ||
                        message.startsWith("Download interrupted") ||
                        message.startsWith("The downloaded file") -> message
                    else -> "Download interrupted. Check your connection and try again."
                }
                _status.value = UpdateStatus.Failed(info, friendly)
            }
        }
    }

    fun install(context: Context) {
        val ctx = context.applicationContext
        val ready = _status.value as? UpdateStatus.Ready ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ctx.packageManager.canRequestPackageInstalls()) {
            pendingPermission = true
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${ctx.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(intent) }.onFailure {
                _status.value = UpdateStatus.Failed(
                    ready.info,
                    "Allow installing unknown apps for Blaze in Settings, then try again."
                )
            }
            return
        }
        pendingPermission = false
        runCatching {
            val uri = FileProvider.getUriForFile(
                ctx,
                "${ctx.packageName}.fileprovider",
                ready.file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        }.onFailure {
            _status.value = UpdateStatus.Failed(
                ready.info,
                "Could not open the installer. Try downloading again."
            )
        }
    }

    fun resumeAfterPermission(context: Context) {
        if (!pendingPermission) return
        val ctx = context.applicationContext
        if (_status.value !is UpdateStatus.Ready) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && ctx.packageManager.canRequestPackageInstalls()) {
            install(ctx)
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
        val ownCerts = certDigests(own)
        val archiveCerts = certDigests(archive)
        if (ownCerts.isEmpty() || archiveCerts.isEmpty()) return false
        return ownCerts.any { ownCert ->
            archiveCerts.any { archiveCert -> ownCert.contentEquals(archiveCert) }
        }
    }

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

    private fun apkFile(ctx: Context, version: String): File =
        File(File(ctx.filesDir, "updates"), "blaze-$version.apk")

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun shownCount(ctx: Context, version: String): Int =
        prefs(ctx).getInt("shown_$version", 0)

    private fun setShownCount(ctx: Context, version: String, count: Int) {
        prefs(ctx).edit().putInt("shown_$version", count).apply()
    }
}
