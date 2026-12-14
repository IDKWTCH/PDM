package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class DownloadStatus {
    QUEUED,
    ANALYZING,
    DOWNLOADING,
    MERGING,
    PAUSED,
    COMPLETED,
    FAILED,
    SCHEDULED
}

enum class DownloadCategory(val folderName: String) {
    VIDEO("Videos"),
    AUDIO("Audio"),
    ARCHIVE("Archives"),
    DOCUMENT("Documents"),
    PROGRAM("Programs"),
    IMAGE("Images"),
    OTHER("Other");

    companion object {
        fun fromFileNameAndMime(fileName: String, mimeType: String): DownloadCategory {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            val mime = mimeType.lowercase()
            return when {
                mime.startsWith("video/") || ext in setOf("mp4", "mkv", "webm", "avi", "mov", "flv", "ts", "m4v", "3gp", "m3u8") -> VIDEO
                mime.startsWith("audio/") || ext in setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "wma") -> AUDIO
                mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "svg", "heic") -> IMAGE
                ext in setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso") || mime.contains("zip") || mime.contains("compressed") -> ARCHIVE
                ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "epub", "csv", "md") || mime.contains("pdf") || mime.startsWith("text/") -> DOCUMENT
                ext in setOf("apk", "xapk", "exe", "msi", "dmg", "deb", "appimage", "bin") -> PROGRAM
                else -> OTHER
            }
        }
    }
}

enum class ProxyMode {
    DIRECT,
    HTTP,
    SOCKS5,
    SYSTEM
}

data class SegmentState(
    val index: Int,
    val startByte: Long,
    val endByte: Long,
    val downloadedBytes: Long = 0L,
    val done: Boolean = false
) {
    val totalBytes: Long
        get() = if (endByte >= startByte) (endByte - startByte + 1L) else 0L

    val progress: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f

    companion object {
        fun encodeList(segments: List<SegmentState>): String {
            return segments.joinToString(";") { s ->
                "${s.index},${s.startByte},${s.endByte},${s.downloadedBytes},${if (s.done) 1 else 0}"
            }
        }

        fun decodeList(raw: String): List<SegmentState> {
            if (raw.isBlank()) return emptyList()
            return raw.split(";").mapNotNull { token ->
                val parts = token.split(",")
                if (parts.size < 5) return@mapNotNull null
                val index = parts[0].toIntOrNull() ?: return@mapNotNull null
                val start = parts[1].toLongOrNull() ?: return@mapNotNull null
                val end = parts[2].toLongOrNull() ?: return@mapNotNull null
                val doneBytes = parts[3].toLongOrNull() ?: 0L
                val done = parts[4] == "1"
                SegmentState(index, start, end, doneBytes, done)
            }
        }
    }
}

@Entity(tableName = "download_tasks")
data class DownloadTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val url: String,
    val fileName: String,
    val localPath: String,
    val publicUri: String? = null,
    val mimeType: String = "application/octet-stream",
    val category: String = DownloadCategory.OTHER.name,
    val status: String = DownloadStatus.QUEUED.name,
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val threadCount: Int = 8,
    val supportsRanges: Boolean = false,
    val segmentsJson: String = "",
    val isHlsStream: Boolean = false,
    val hlsTotalSegments: Int = 0,
    val hlsDoneSegments: Int = 0,
    val speedLimitKbps: Long = 0L, // 0 = inherit global speed limit
    val userAgent: String = "",
    val referer: String = "",
    val cookies: String = "",
    val customHeaders: String = "",
    val proxyOverrideMode: String = "INHERIT", // INHERIT, DIRECT, HTTP, SOCKS5
    val proxyOverrideHost: String = "",
    val proxyOverridePort: Int = 0,
    val errorMessage: String? = null,
    val retryCount: Int = 0,
    val sha256: String? = null,
    val thumbnailUrl: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long = 0L
) {
    val statusEnum: DownloadStatus
        get() = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.QUEUED)

    val categoryEnum: DownloadCategory
        get() = runCatching { DownloadCategory.valueOf(category) }.getOrDefault(DownloadCategory.OTHER)

    val progressFraction: Float
        get() = when {
            statusEnum == DownloadStatus.COMPLETED -> 1f
            isHlsStream && hlsTotalSegments > 0 ->
                (hlsDoneSegments.toFloat() / hlsTotalSegments.toFloat()).coerceIn(0f, 1f)
            totalBytes > 0L ->
                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }

    val segments: List<SegmentState>
        get() = SegmentState.decodeList(segmentsJson)
}
