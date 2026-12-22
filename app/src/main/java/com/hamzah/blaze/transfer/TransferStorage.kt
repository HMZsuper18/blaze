package com.hamzah.blaze.transfer

import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

data class StoredTransferFile(
    val folder: File,
    val file: File,
    val sha256: String
)

object TransferStorage {
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(256 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return TransferProtocol.hex(digest.digest())
    }

    fun finalizeVerifiedFiles(
        finalRoot: File,
        stagingDir: File,
        files: List<TransferFileSpec>,
        sha256ByIndex: List<String>,
        senderName: String
    ): List<StoredTransferFile> {
        if (files.size != sha256ByIndex.size) throw IOException("Digest list does not match files")
        if (!finalRoot.exists() && !finalRoot.mkdirs()) {
            throw IOException("Could not create transfer folder")
        }
        val existing = finalRoot.listFiles()
            ?.filter { it.isDirectory }
            ?.map { it.name }
            ?.toMutableSet()
            ?: mutableSetOf()
        val planned = ArrayList<String>(files.size)
        for (file in files) {
            val clean = TransferProtocol.safeDisplayName(file.name)
            val unique = TransferProtocol.uniqueName(clean, existing)
            existing += unique
            planned += unique
        }
        val createdFolders = ArrayList<File>(files.size)
        val stored = ArrayList<StoredTransferFile>(files.size)
        try {
            files.forEachIndexed { index, spec ->
                val name = planned[index]
                val part = File(stagingDir, "$index.part")
                if (!part.isFile) throw IOException("Missing staged file")
                val folder = File(finalRoot, name)
                if (!folder.mkdirs()) throw IOException("Could not create item folder")
                createdFolders += folder
                val destination = File(folder, name)
                moveIntoPlace(part, destination)
                val metadata = JSONObject().apply {
                    put("source", "transfer")
                    put("sender", senderName)
                    put("originalName", spec.name)
                    put("sha256", sha256ByIndex[index])
                    put("receivedAt", System.currentTimeMillis())
                }
                File(folder, "metadata.json").writeText(metadata.toString())
                stored += StoredTransferFile(folder, destination, sha256ByIndex[index])
            }
            return stored
        } catch (error: Exception) {
            for (folder in createdFolders) {
                runCatching { folder.deleteRecursively() }
            }
            throw error
        }
    }

    private fun moveIntoPlace(source: File, destination: File) {
        if (destination.exists()) throw IOException("Destination already exists")
        if (source.renameTo(destination)) return
        FileInputStream(source).use { input ->
            FileOutputStream(destination).use { output ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
                output.flush()
                output.fd.sync()
            }
        }
        if (!source.delete()) {
            runCatching { destination.delete() }
            throw IOException("Could not remove temporary file")
        }
    }

    fun deleteRecursively(file: File) {
        runCatching { file.deleteRecursively() }
    }

    fun resetStagingRoot(root: File) {
        deleteRecursively(root)
        root.mkdirs()
    }
}
