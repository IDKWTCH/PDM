package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.data.model.DownloadCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Locale

object FileExportHelper {

    fun getAppDownloadDir(context: Context, category: DownloadCategory): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "downloads")
        val dir = File(base, "JetDM/${category.folderName}")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun sanitizeFileName(raw: String, fallbackExt: String = "bin"): String {
        val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        val cleaned = decoded
            .substringAfterLast('/')
            .substringBefore('?')
            .substringBefore('#')
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim()
            .take(140)
        return when {
            cleaned.isBlank() || cleaned == "_" -> "download_${System.currentTimeMillis()}.$fallbackExt"
            !cleaned.contains('.') && fallbackExt.isNotBlank() -> "$cleaned.$fallbackExt"
            else -> cleaned
        }
    }

    fun uniqueFile(dir: File, desiredName: String): File {
        var candidate = File(dir, desiredName)
        if (!candidate.exists()) return candidate
        val dot = desiredName.lastIndexOf('.')
        val base = if (dot > 0) desiredName.substring(0, dot) else desiredName
        val ext = if (dot > 0) desiredName.substring(dot) else ""
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_($index)$ext")
            index++
        }
        return candidate
    }

    fun guessMimeType(fileName: String, fallback: String = "application/octet-stream"): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext.isBlank()) return fallback
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: fallback
    }

    /**
     * Zero-permission export to Android public Downloads/JetDM/<Category> using MediaStore (API 29+).
     */
    suspend fun exportToPublicDownloads(
        context: Context,
        sourceFile: File,
        fileName: String,
        mimeType: String,
        category: DownloadCategory
    ): String? = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return@withContext null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext Uri.fromFile(sourceFile).toString()
        }
        try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/JetDM/${category.folderName}"
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri.toString()
        } catch (_: Exception) {
            null
        }
    }

    suspend fun computeHash(filePath: String, algorithm: String = "SHA-256"): String? =
        withContext(Dispatchers.IO) {
            val file = File(filePath)
            if (!file.exists()) return@withContext null
            try {
                val digest = MessageDigest.getInstance(algorithm)
                val buffer = ByteArray(64 * 1024)
                FileInputStream(file).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        digest.update(buffer, 0, read)
                    }
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            } catch (_: Exception) {
                null
            }
        }

    fun openDownloadedFile(context: Context, localPath: String, publicUri: String?, mimeType: String): Boolean {
        return try {
            val uri: Uri = when {
                !publicUri.isNullOrBlank() && publicUri.startsWith("content://") -> Uri.parse(publicUri)
                File(localPath).exists() -> FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    File(localPath)
                )
                else -> return false
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun shareDownloadedFile(context: Context, localPath: String, publicUri: String?, mimeType: String): Boolean {
        return try {
            val uri: Uri = when {
                !publicUri.isNullOrBlank() && publicUri.startsWith("content://") -> Uri.parse(publicUri)
                File(localPath).exists() -> FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    File(localPath)
                )
                else -> return false
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "—"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 KB/s"
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatSpeedLimitKbps(kbps: Long, unlimitedLabel: String = "Unlimited"): String {
        if (kbps <= 0L) return unlimitedLabel
        if (kbps < 1024L) return "$kbps KB/s"
        val mb = kbps / 1024.0
        return if (kbps % 1024L == 0L) {
            "${kbps / 1024L} MB/s"
        } else {
            String.format(Locale.US, "%.2f MB/s", mb)
        }
    }

    fun formatSpeedLimitBadge(kbps: Long): String {
        if (kbps <= 0L) return ""
        return if (kbps >= 1024L && kbps % 1024L == 0L) {
            "${kbps / 1024L}M"
        } else if (kbps >= 1024L) {
            String.format(Locale.US, "%.1fM", kbps / 1024.0)
        } else {
            "${kbps}K"
        }
    }

    fun formatEta(seconds: Long): String {
        if (seconds < 0L) return "—"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return when {
            h > 0 -> String.format(Locale.US, "%d:%02d:%02d", h, m, s)
            else -> String.format(Locale.US, "%02d:%02d", m, s)
        }
    }
}
