package com.example.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import com.example.data.model.DownloadCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

data class MediaProbeInfo(
    val fileName: String,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val bitrateBps: Long,
    val videoCodec: String?,
    val audioCodec: String?,
    val audioSampleRate: Int?,
    val audioChannels: Int?,
    val trackCount: Int
)

data class MediaProcessResult(
    val success: Boolean,
    val outputFile: File? = null,
    val publicUri: String? = null,
    val message: String
)

/**
 * Native Android hardware-accelerated FFmpeg-equivalent processor using
 * MediaExtractor + MediaMuxer (zero dynamic binaries, lossless stream copy).
 */
object NativeMediaProcessor {

    suspend fun inspectMedia(context: Context, filePath: String): MediaProbeInfo? = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (!file.exists()) return@withContext null

        val retriever = MediaMetadataRetriever()
        val extractor = MediaExtractor()
        try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L

            extractor.setDataSource(file.absolutePath)
            var videoCodec: String? = null
            var audioCodec: String? = null
            var sampleRate: Int? = null
            var channels: Int? = null
            val trackCount = extractor.trackCount

            for (i in 0 until trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") && videoCodec == null) {
                    videoCodec = mime.substringAfter("video/").uppercase()
                } else if (mime.startsWith("audio/") && audioCodec == null) {
                    audioCodec = mime.substringAfter("audio/").uppercase()
                    if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                }
            }

            MediaProbeInfo(
                fileName = file.name,
                fileSizeBytes = file.length(),
                durationMs = durationMs,
                width = width,
                height = height,
                bitrateBps = bitrate,
                videoCodec = videoCodec,
                audioCodec = audioCodec,
                audioSampleRate = sampleRate,
                audioChannels = channels,
                trackCount = trackCount
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Lossless audio extraction (equivalent to `ffmpeg -i input.mp4 -vn -acodec copy output.m4a`).
     */
    suspend fun extractAudioToM4a(
        context: Context,
        inputPath: String,
        outputBaseName: String? = null
    ): MediaProcessResult = withContext(Dispatchers.IO) {
        val inputFile = File(inputPath)
        if (!inputFile.exists()) {
            return@withContext MediaProcessResult(false, message = "Input file not found")
        }
        val outDir = FileExportHelper.getAppDownloadDir(context, DownloadCategory.AUDIO)
        val base = (outputBaseName?.takeIf { it.isNotBlank() } ?: inputFile.nameWithoutExtension)
        val outFile = FileExportHelper.uniqueFile(outDir, FileExportHelper.sanitizeFileName("$base.m4a", "m4a"))

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(inputFile.absolutePath)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) {
                return@withContext MediaProcessResult(false, message = "No audio track found in file")
            }

            extractor.selectTrack(audioTrackIndex)
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxTrackIndex = muxer.addTrack(audioFormat)
            muxer.start()

            val buffer = ByteBuffer.allocate(512 * 1024)
            val bufferInfo = MediaCodec.BufferInfo()
            while (true) {
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                bufferInfo.offset = 0
                bufferInfo.size = sampleSize
                bufferInfo.presentationTimeUs = extractor.sampleTime
                bufferInfo.flags = extractor.sampleFlags
                muxer.writeSampleData(muxTrackIndex, buffer, bufferInfo)
                extractor.advance()
            }

            muxer.stop()
            val publicUri = FileExportHelper.exportToPublicDownloads(
                context, outFile, outFile.name, "audio/mp4", DownloadCategory.AUDIO
            )
            MediaProcessResult(
                success = true,
                outputFile = outFile,
                publicUri = publicUri,
                message = "Extracted audio: ${outFile.name}"
            )
        } catch (e: Exception) {
            runCatching { outFile.delete() }
            MediaProcessResult(false, message = e.localizedMessage ?: "Audio extraction failed")
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Lossless Video + Audio Muxing (equivalent to `ffmpeg -i video.mp4 -i audio.m4a -c copy merged.mp4`).
     */
    suspend fun muxVideoAndAudio(
        context: Context,
        videoSource: Uri,
        audioSource: Uri,
        outputBaseName: String = "merged_${System.currentTimeMillis()}"
    ): MediaProcessResult = withContext(Dispatchers.IO) {
        val outDir = FileExportHelper.getAppDownloadDir(context, DownloadCategory.VIDEO)
        val outFile = FileExportHelper.uniqueFile(
            outDir,
            FileExportHelper.sanitizeFileName("$outputBaseName.mp4", "mp4")
        )

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            videoExtractor.setDataSource(context, videoSource, null)
            audioExtractor.setDataSource(context, audioSource, null)

            var vTrack = -1
            var vFormat: MediaFormat? = null
            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")) {
                    vTrack = i
                    vFormat = fmt
                    break
                }
            }

            var aTrack = -1
            var aFormat: MediaFormat? = null
            for (i in 0 until audioExtractor.trackCount) {
                val fmt = audioExtractor.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    aTrack = i
                    aFormat = fmt
                    break
                }
            }

            if (vTrack < 0 || vFormat == null) {
                return@withContext MediaProcessResult(false, message = "Selected video file has no video track")
            }
            if (aTrack < 0 || aFormat == null) {
                return@withContext MediaProcessResult(false, message = "Selected audio file has no audio track")
            }

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outVTrack = muxer.addTrack(vFormat)
            val outATrack = muxer.addTrack(aFormat)
            muxer.start()

            copyTrack(videoExtractor, vTrack, muxer, outVTrack, 0L, Long.MAX_VALUE)
            copyTrack(audioExtractor, aTrack, muxer, outATrack, 0L, Long.MAX_VALUE)

            muxer.stop()
            val publicUri = FileExportHelper.exportToPublicDownloads(
                context, outFile, outFile.name, "video/mp4", DownloadCategory.VIDEO
            )
            MediaProcessResult(
                success = true,
                outputFile = outFile,
                publicUri = publicUri,
                message = "Merged into ${outFile.name}"
            )
        } catch (e: Exception) {
            runCatching { outFile.delete() }
            MediaProcessResult(false, message = e.localizedMessage ?: "Muxing failed (codec must be MP4-compatible H.264/HEVC + AAC)")
        } finally {
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    /**
     * Lossless Trim / Cut (equivalent to `ffmpeg -ss start -to end -i in.mp4 -c copy out.mp4`).
     */
    suspend fun trimMediaLossless(
        context: Context,
        inputPath: String,
        startSec: Long,
        endSec: Long
    ): MediaProcessResult = withContext(Dispatchers.IO) {
        val inputFile = File(inputPath)
        if (!inputFile.exists()) return@withContext MediaProcessResult(false, message = "File not found")
        if (endSec <= startSec) return@withContext MediaProcessResult(false, message = "End time must be greater than start time")

        val outDir = FileExportHelper.getAppDownloadDir(context, DownloadCategory.VIDEO)
        val outFile = FileExportHelper.uniqueFile(
            outDir,
            FileExportHelper.sanitizeFileName("${inputFile.nameWithoutExtension}_trim_${startSec}s_${endSec}s.mp4", "mp4")
        )

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(inputFile.absolutePath)
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val trackPairs = mutableListOf<Pair<Int, Int>>()
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    val muxIdx = muxer.addTrack(fmt)
                    trackPairs.add(i to muxIdx)
                }
            }
            if (trackPairs.isEmpty()) {
                return@withContext MediaProcessResult(false, message = "No supported media tracks")
            }

            muxer.start()
            val startUs = startSec * 1_000_000L
            val endUs = endSec * 1_000_000L

            for ((srcIdx, dstIdx) in trackPairs) {
                val singleExtractor = MediaExtractor()
                try {
                    singleExtractor.setDataSource(inputFile.absolutePath)
                    copyTrack(singleExtractor, srcIdx, muxer, dstIdx, startUs, endUs)
                } finally {
                    runCatching { singleExtractor.release() }
                }
            }

            muxer.stop()
            val publicUri = FileExportHelper.exportToPublicDownloads(
                context, outFile, outFile.name, "video/mp4", DownloadCategory.VIDEO
            )
            MediaProcessResult(
                success = true,
                outputFile = outFile,
                publicUri = publicUri,
                message = "Trimmed: ${outFile.name}"
            )
        } catch (e: Exception) {
            runCatching { outFile.delete() }
            MediaProcessResult(false, message = e.localizedMessage ?: "Trim failed")
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun copyTrack(
        extractor: MediaExtractor,
        sourceTrackIndex: Int,
        muxer: MediaMuxer,
        muxTrackIndex: Int,
        startUs: Long,
        endUs: Long
    ) {
        extractor.selectTrack(sourceTrackIndex)
        if (startUs > 0L) {
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        }
        val buffer = ByteBuffer.allocate(1024 * 1024)
        val info = MediaCodec.BufferInfo()
        var firstPts = -1L

        while (true) {
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            val pts = extractor.sampleTime
            if (pts > endUs) break
            if (pts >= startUs || startUs == 0L) {
                if (firstPts < 0L) firstPts = pts
                info.offset = 0
                info.size = size
                info.presentationTimeUs = (pts - firstPts).coerceAtLeast(0L)
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(muxTrackIndex, buffer, info)
            }
            extractor.advance()
        }
    }
}
