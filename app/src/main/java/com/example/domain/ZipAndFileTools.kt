package com.example.domain

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.local.CloudFileEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ZipPreviewEntry(
    val path: String,
    val sizeBytes: Long,
    val compressedBytes: Long,
    val isDirectory: Boolean,
)

data class DuplicateGroup(
    val signature: String,
    val files: List<CloudFileEntity>,
    val wastedBytes: Long,
)

object ZipAndFileTools {

    suspend fun previewZip(zipFile: File): Result<List<ZipPreviewEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val entries = mutableListOf<ZipPreviewEntry>()
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    entries.add(
                        ZipPreviewEntry(
                            path = entry.name,
                            sizeBytes = entry.size.coerceAtLeast(0L),
                            compressedBytes = entry.compressedSize.coerceAtLeast(0L),
                            isDirectory = entry.isDirectory
                        )
                    )
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            entries
        }
    }

    suspend fun extractZip(zipFile: File, targetDir: File): Result<List<File>> = withContext(Dispatchers.IO) {
        runCatching {
            targetDir.mkdirs()
            val canonicalRoot = targetDir.canonicalPath
            val extracted = mutableListOf<File>()
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                val buf = ByteArray(64 * 1024)
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    val outFile = File(targetDir, entry.name)
                    if (!outFile.canonicalPath.startsWith(canonicalRoot + File.separator)) {
                        throw SecurityException("Blocked unsafe zip entry: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            while (true) {
                                val read = zis.read(buf)
                                if (read == -1) break
                                fos.write(buf, 0, read)
                            }
                        }
                        extracted.add(outFile)
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            extracted
        }
    }

    suspend fun createZipFromUris(
        context: Context,
        uris: List<Uri>,
        archiveName: String,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val outDir = File(context.cacheDir, "zip_created").apply { mkdirs() }
            val safeName = if (archiveName.lowercase().endsWith(".zip")) archiveName else "$archiveName.zip"
            val outZip = File(outDir, safeName)
            val usedNames = mutableSetOf<String>()

            ZipOutputStream(BufferedOutputStream(FileOutputStream(outZip))).use { zos ->
                val buf = ByteArray(64 * 1024)
                for (uri in uris) {
                    var name = resolveName(context, uri)
                    if (!usedNames.add(name)) {
                        name = "${System.currentTimeMillis()}_$name"
                        usedNames.add(name)
                    }
                    zos.putNextEntry(ZipEntry(name))
                    context.contentResolver.openInputStream(uri)?.use { ins ->
                        while (true) {
                            val r = ins.read(buf)
                            if (r == -1) break
                            zos.write(buf, 0, r)
                        }
                    }
                    zos.closeEntry()
                }
            }
            outZip
        }
    }

    fun findDuplicates(files: List<CloudFileEntity>): List<DuplicateGroup> {
        val grouped = files.groupBy { file ->
            if (file.sha256.isNotBlank()) "sha:${file.sha256}"
            else "meta:${file.name.lowercase()}_${file.size}"
        }
        return grouped.entries
            .filter { it.value.size > 1 }
            .map { (sig, list) ->
                val sorted = list.sortedByDescending { it.dateEpochMillis }
                val wasted = sorted.drop(1).sumOf { it.size }
                DuplicateGroup(signature = sig, files = sorted, wastedBytes = wasted)
            }
            .sortedByDescending { it.wastedBytes }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format("%.2f GB", bytes / gb)
            bytes >= mb -> String.format("%.1f MB", bytes / mb)
            bytes >= kb -> String.format("%.1f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun truncateMiddleKeepingExtension(fileName: String, maxChars: Int = 30): String {
        if (fileName.length <= maxChars || maxChars < 10) return fileName
        val dotIndex = fileName.lastIndexOf('.')
        val hasExt = dotIndex > 0 && dotIndex < fileName.length - 1 && (fileName.length - dotIndex) <= 10
        val ext = if (hasExt) fileName.substring(dotIndex) else ""
        val base = if (hasExt) fileName.substring(0, dotIndex) else fileName
        val budget = (maxChars - ext.length - 3).coerceAtLeast(4)
        val front = (budget * 2) / 3
        val back = (budget - front).coerceAtLeast(1)
        if (base.length <= front + back) return fileName
        return "${base.take(front)}...${base.takeLast(back)}$ext"
    }

    private fun resolveName(context: Context, uri: Uri): String {
        var name = "item_${System.currentTimeMillis()}"
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) name = c.getString(idx) ?: name
            }
        }
        return name
    }
}
