package com.hamzah.blaze.compress

import android.content.Context
import android.system.Os
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Runs the FFmpeg binary that ships with the bundled engine for fast Opus audio
 * encoding and lossless muxing. Its shared libraries come from the bundled
 * ffmpeg/aria2c/python archives; they are unpacked once into the app's private
 * files directory, without initialising the Python download engine. System
 * libraries that would be shadowed by bundled copies are left to Android.
 */
object FfmpegCli {
    private const val TAG = "BlazeCompress"
    private const val STAMP_NAME = ".blaze-fflibs-stamp"
    private const val LIBS_FORMAT_VERSION = "3"
    private const val SYSTEM_SHADOW_EXCLUDE = "libmediandk.so,libandroid.so,liblzma.so," +
        "libz.so,libcrypto.so,libssl.so,libexpat.so,libbz2.so"
    private val excluded = SYSTEM_SHADOW_EXCLUDE.split(',').toSet()
    private val extraArchives = mapOf(
        "libaria2c.zip.so" to setOf("usr/lib/libc++_shared.so"),
        "libpython.zip.so" to setOf(
            "usr/lib/libcrypto.so.3",
            "usr/lib/libssl.so.3",
            "usr/lib/libexpat.so.1",
            "usr/lib/libexpat.so.1.11.1",
            "usr/lib/libandroid-posix-semaphore.so",
            "usr/lib/libandroid-support.so"
        )
    )

    private val prepareLock = Any()
    @Volatile
    private var prepared: Boolean? = null
    @Volatile
    private var binaryFile: File? = null
    @Volatile
    private var libDir: File? = null

    suspend fun isAvailable(context: Context): Boolean = withContext(Dispatchers.IO) {
        ensurePrepared(context.applicationContext)
    }

    private fun ensurePrepared(appContext: Context): Boolean {
        prepared?.let { return it }
        synchronized(prepareLock) {
            prepared?.let { return it }
            val ok = runCatching { prepareLocked(appContext) }.getOrElse { error ->
                Log.w(TAG, "FFmpeg runtime unavailable: ${error.message}")
                false
            }
            prepared = ok
            return ok
        }
    }

    private fun prepareLocked(context: Context): Boolean {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val binary = File(nativeDir, "libffmpeg.so")
        if (!binary.isFile) return false
        val ffmpegZip = File(nativeDir, "libffmpeg.zip.so")
        if (!ffmpegZip.isFile) return false
        val extraZips = extraArchives.keys.map { File(nativeDir, it) }
        val archives = listOf(ffmpegZip) + extraZips
        if (archives.any { !it.isFile }) return false
        val targetDir = File(context.filesDir, "blaze-fflibs")
        val stamp = LIBS_FORMAT_VERSION + "|" +
            archives.joinToString("|") { "${it.name}:${it.length()}" }
        val stampFile = File(targetDir, STAMP_NAME)
        if (targetDir.isDirectory && stampFile.isFile &&
            runCatching { stampFile.readText() }.getOrNull() == stamp &&
            File(targetDir, "libavcodec.so.61.19.101").isFile
        ) {
            binaryFile = binary
            libDir = targetDir
            return true
        }
        if (targetDir.exists()) runCatching { targetDir.deleteRecursively() }
        if (!targetDir.mkdirs() && !targetDir.isDirectory) return false

        val symlinkTargets = mutableMapOf<String, String>()
        fun extractArchive(zipFile: File, onlyEntries: Set<String>?) {
            ZipFile(zipFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val path = entry.name
                    if (!path.startsWith("usr/lib/")) continue
                    val name = path.removePrefix("usr/lib/")
                    if (name.isEmpty() || name.contains('/') || !name.contains(".so")) continue
                    if (onlyEntries != null && path !in onlyEntries) continue
                    if (name in excluded) continue
                    val destination = File(targetDir, name)
                    if (destination.exists() && onlyEntries == null) continue
                    if (entry.size in 1L..63L) {
                        val target = zip.getInputStream(entry).use { stream ->
                            stream.readBytes().toString(Charsets.UTF_8).trim()
                        }
                        if (target.isNotEmpty() && !target.contains('/')) {
                            symlinkTargets[name] = target
                            continue
                        }
                    }
                    zip.getInputStream(entry).use { input ->
                        destination.outputStream().use { output -> input.copyTo(output) }
                    }
                    runCatching { destination.setExecutable(true, false) }
                }
            }
        }
        extractArchive(ffmpegZip, null)
        for (archive in extraZips) {
            extractArchive(archive, extraArchives[archive.name].orEmpty())
        }
        for ((name, rawTarget) in symlinkTargets) {
            var target = rawTarget
            var hops = 0
            while (target in symlinkTargets && hops++ < 10) {
                target = symlinkTargets.getValue(target)
            }
            val targetFile = File(targetDir, target)
            val link = File(targetDir, name)
            if (targetFile.isFile && !link.exists()) {
                val linked = runCatching {
                    Os.symlink(targetFile.absolutePath, link.absolutePath)
                    true
                }.getOrDefault(false)
                if (!linked) runCatching { targetFile.copyTo(link, overwrite = true) }
            }
        }
        if (!File(targetDir, "libavcodec.so.61.19.101").isFile) return false
        runCatching { stampFile.writeText(stamp) }
        binaryFile = binary
        libDir = targetDir
        return true
    }

    suspend fun run(
        context: Context,
        args: List<String>
    ): Result<String> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        if (!ensurePrepared(appContext)) {
            return@withContext Result.failure(
                IllegalStateException("FFmpeg is not available on this device")
            )
        }
        val binary = binaryFile ?: return@withContext Result.failure(
            IllegalStateException("FFmpeg binary missing")
        )
        val libs = libDir ?: return@withContext Result.failure(
            IllegalStateException("FFmpeg libraries missing")
        )
        val logFile = File(appContext.cacheDir, "blaze-ffmpeg-${UUID.randomUUID()}.log")
        val command = ArrayList<String>(args.size + 1).apply {
            add(binary.absolutePath)
            addAll(args)
        }
        val process = try {
            ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(logFile)
                .apply {
                    environment()["LD_LIBRARY_PATH"] = libs.absolutePath
                }
                .start()
        } catch (error: Throwable) {
            logFile.delete()
            return@withContext Result.failure(error)
        }
        try {
            val exit = awaitProcess(process)
            currentCoroutineContext().ensureActive()
            val output = runCatching {
                if (logFile.isFile) logFile.readText().trim() else ""
            }.getOrDefault("")
            if (exit == 0) {
                Result.success(output)
            } else {
                Result.failure(
                    IllegalStateException(
                        "FFmpeg exited with $exit" +
                            if (output.isNotBlank()) ": ${output.takeLast(320)}" else ""
                    )
                )
            }
        } catch (cancel: CancellationException) {
            runCatching { process.destroyForcibly() }
            throw cancel
        } catch (error: Throwable) {
            Result.failure(error)
        } finally {
            runCatching { process.destroy() }
            runCatching { logFile.delete() }
        }
    }

    private suspend fun awaitProcess(process: Process): Int = suspendCancellableCoroutine { cont ->
        val waiter = Thread({
            try {
                val exit = process.waitFor()
                runCatching { cont.resume(exit) }
            } catch (error: Throwable) {
                runCatching { cont.resumeWithException(error) }
            }
        }, "blaze-ffmpeg-wait")
        waiter.isDaemon = true
        waiter.start()
        cont.invokeOnCancellation {
            runCatching { process.destroyForcibly() }
        }
    }
}
