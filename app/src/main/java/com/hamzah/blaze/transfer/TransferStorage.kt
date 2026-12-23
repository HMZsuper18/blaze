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
    val sha256: String,
    val role: String = ""
) {
    val isPrimary: Boolean
        get() = role.isEmpty() || role == TransferFileRole.MAIN
}

object TransferStorage {
    private data class FileGroup(
        val grouped: Boolean,
        val desiredName: String,
        val indices: MutableList<Int> = ArrayList()
    )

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
        val groups = LinkedHashMap<String, FileGroup>()
        files.forEachIndexed { index, spec ->
            val key = if (spec.isGrouped) "g:${spec.groupId}" else "f:$index"
            val desired = if (spec.isGrouped) {
                TransferProtocol.safeDisplayName(spec.groupName.ifBlank { spec.name })
            } else {
                TransferProtocol.safeDisplayName(spec.name)
            }
            groups.getOrPut(key) { FileGroup(spec.isGrouped, desired) }.indices += index
        }
        val createdFolders = ArrayList<File>(groups.size)
        val stored = arrayOfNulls<StoredTransferFile>(files.size)
        try {
            for (group in groups.values) {
                val folderName = TransferProtocol.uniqueName(group.desiredName, existing)
                existing += folderName
                val folder = File(finalRoot, folderName)
                if (!folder.mkdirs()) throw IOException("Could not create item folder")
                createdFolders += folder

                val plannedFileNames = HashSet<String>()
                val entries = ArrayList<Triple<Int, TransferFileSpec, String>>()
                for (index in group.indices) {
                    val spec = files[index]
                    val fileName = if (group.grouped) {
                        val clean = TransferProtocol.safeDisplayName(spec.name)
                        val unique = TransferProtocol.uniqueName(clean, plannedFileNames)
                        plannedFileNames += unique
                        unique
                    } else {
                        folderName
                    }
                    entries += Triple(index, spec, fileName)
                }

                var sourceMetadata: JSONObject? = null
                var primaryIndex = -1
                var primaryName = ""
                for ((index, spec, fileName) in entries) {
                    val part = File(stagingDir, "$index.part")
                    if (!part.isFile) throw IOException("Missing staged file")
                    val destination = File(folder, fileName)
                    moveIntoPlace(part, destination)
                    stored[index] = StoredTransferFile(folder, destination, sha256ByIndex[index], spec.role)
                    if (spec.role == TransferFileRole.METADATA ||
                        fileName.equals("metadata.json", ignoreCase = true)
                    ) {
                        if (sourceMetadata == null) {
                            sourceMetadata = runCatching { JSONObject(destination.readText()) }.getOrNull()
                        }
                    }
                    if (primaryIndex == -1 && spec.isPrimary) {
                        primaryIndex = index
                        primaryName = spec.name
                    }
                }
                if (primaryIndex == -1) {
                    val fallback = entries.firstOrNull {
                        it.second.role != TransferFileRole.METADATA &&
                            it.second.role != TransferFileRole.THUMBNAIL &&
                            it.second.role != TransferFileRole.CAPTION
                    } ?: entries.first()
                    primaryIndex = fallback.first
                    primaryName = fallback.second.name
                }

                val metadata = JSONObject()
                sourceMetadata?.let { source ->
                    val keys = source.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        metadata.put(key, source.opt(key))
                    }
                }
                metadata.put("source", "transfer")
                metadata.put("sender", senderName)
                metadata.put("originalName", primaryName)
                metadata.put("sha256", sha256ByIndex[primaryIndex])
                metadata.put("receivedAt", System.currentTimeMillis())
                File(folder, "metadata.json").writeText(metadata.toString())
            }
            return stored.filterNotNull()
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
