package com.example.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.data.model.ProxyConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.coroutineContext

data class UpdateInfo(
    val hasUpdate: Boolean,
    val latestVersionName: String,
    val latestVersionCode: Int,
    val commitShort: String,
    val releaseNotes: String,
    val apkUrl: String?,
    val apkSizeBytes: Long,
    val publishedAt: String
)

sealed interface InstallResult {
    data object Launched : InstallResult
    data object NeedsPermission : InstallResult
    data class Failed(val message: String) : InstallResult
}

/**
 * Checks GitHub Releases for newer JetDM APKs, downloads them with live speed/progress,
 * and launches the Android package installer safely via FileProvider.
 */
object AppUpdater {

    private fun updatesDir(context: Context): File {
        return File(context.cacheDir, "updates").apply { mkdirs() }
    }

    fun getDownloadedApkFile(context: Context): File {
        return File(updatesDir(context), "JetDM-update.apk")
    }

    suspend fun checkForUpdate(proxyConfig: ProxyConfig): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        try {
            val client = ProxyOkHttpFactory.createClient(
                proxyConfig = proxyConfig,
                connectTimeoutSec = 15L,
                readTimeoutSec = 20L
            )
            val apiUrl = "https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest"
            val req = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "JetDM/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val msg = when (resp.code) {
                        404, 401 -> "مخزن GitHub خصوصی (Private) است یا هنوز Release عمومی منتشر نشده است (HTTP ${resp.code})."
                        else -> "GitHub API HTTP ${resp.code}"
                    }
                    return@withContext Result.failure(IOException(msg))
                }
                val body = resp.body?.string() ?: return@withContext Result.failure(IOException("Empty response"))
                val json = JSONObject(body)

                val releaseName = json.optString("name").ifBlank { json.optString("tag_name") }
                val releaseBody = json.optString("body")
                val publishedAt = json.optString("published_at")
                val assets = json.optJSONArray("assets")

                var apkUrl: String? = null
                var apkSize = 0L
                var versionJsonUrl: String? = null

                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.optString("name")
                        if (name.endsWith(".apk", ignoreCase = true) && apkUrl == null) {
                            apkUrl = a.optString("browser_download_url")
                            apkSize = a.optLong("size", 0L)
                        } else if (name.equals("version.json", ignoreCase = true)) {
                            versionJsonUrl = a.optString("browser_download_url")
                        }
                    }
                }

                var remoteVersionCode = Regex("""versionCode[:\s`]*(\d+)""", RegexOption.IGNORE_CASE)
                    .find(releaseBody)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                var remoteVersionName = Regex("""versionName[:\s`]*([0-9]+\.[0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE)
                    .find(releaseBody)?.groupValues?.get(1)
                    ?: Regex("""v([0-9]+\.[0-9]+(?:\.[0-9]+)?)""").find(releaseName)?.groupValues?.get(1)
                    ?: releaseName
                var remoteCommit = Regex("""\b([0-9a-f]{7,40})\b""").find(releaseBody)?.groupValues?.get(1)?.take(7).orEmpty()
                var notes = releaseBody.trim()

                // Prefer structured version.json asset when published by CI
                if (!versionJsonUrl.isNullOrBlank()) {
                    runCatching {
                        val vReq = Request.Builder()
                            .url(versionJsonUrl)
                            .header("User-Agent", "JetDM/${BuildConfig.VERSION_NAME}")
                            .get()
                            .build()
                        client.newCall(vReq).execute().use { vResp ->
                            if (vResp.isSuccessful) {
                                val vJson = JSONObject(vResp.body?.string().orEmpty())
                                remoteVersionCode = vJson.optInt("versionCode", remoteVersionCode)
                                remoteVersionName = vJson.optString("versionName").ifBlank { remoteVersionName }
                                remoteCommit = vJson.optString("commit").take(7).ifBlank { remoteCommit }
                                val vSize = vJson.optLong("apkSize", 0L)
                                if (vSize > 0L) apkSize = vSize
                                val vNotes = vJson.optString("notes")
                                if (vNotes.isNotBlank()) notes = vNotes
                            }
                        }
                    }
                }

                val hasUpdate = when {
                    apkUrl.isNullOrBlank() -> false
                    remoteVersionCode > BuildConfig.VERSION_CODE -> true
                    remoteVersionCode == BuildConfig.VERSION_CODE &&
                        remoteCommit.isNotBlank() &&
                        BuildConfig.BUILD_COMMIT != "local" &&
                        !remoteCommit.equals(BuildConfig.BUILD_COMMIT, ignoreCase = true) -> true
                    remoteVersionCode == 0 && remoteCommit.isNotBlank() &&
                        !remoteCommit.equals(BuildConfig.BUILD_COMMIT, ignoreCase = true) -> true
                    else -> false
                }

                Result.success(
                    UpdateInfo(
                        hasUpdate = hasUpdate,
                        latestVersionName = remoteVersionName.ifBlank { "latest" },
                        latestVersionCode = remoteVersionCode,
                        commitShort = remoteCommit,
                        releaseNotes = notes,
                        apkUrl = apkUrl,
                        apkSizeBytes = apkSize,
                        publishedAt = publishedAt
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadUpdateApk(
        context: Context,
        info: UpdateInfo,
        proxyConfig: ProxyConfig,
        onProgress: (downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val url = info.apkUrl?.takeIf { it.isNotBlank() }
            ?: return@withContext Result.failure(IOException("Missing APK download URL"))
        val dir = updatesDir(context)
        val partFile = File(dir, "JetDM-update.apk.part")
        val finalFile = File(dir, "JetDM-update.apk")

        try {
            runCatching { partFile.delete() }
            val client = ProxyOkHttpFactory.createClient(
                proxyConfig = proxyConfig,
                connectTimeoutSec = 15L,
                readTimeoutSec = 30L
            )
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "JetDM/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IOException("HTTP ${resp.code} downloading APK"))
                }
                val total = (resp.body?.contentLength() ?: -1L).let { len ->
                    if (len > 0L) len else info.apkSizeBytes
                }
                val input = resp.body?.byteStream() ?: return@withContext Result.failure(IOException("Empty APK stream"))
                val tracker = SpeedTracker()
                var downloaded = 0L
                var windowBytes = 0L
                var lastReportMs = System.currentTimeMillis()
                val buf = ByteArray(32 * 1024)

                FileOutputStream(partFile).use { out ->
                    while (coroutineContext.isActive) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        downloaded += read
                        windowBytes += read
                        val now = System.currentTimeMillis()
                        if (now - lastReportMs >= 250L) {
                            val speed = tracker.record(windowBytes, now)
                            windowBytes = 0L
                            lastReportMs = now
                            onProgress(downloaded, total, speed)
                        }
                    }
                }
                if (!coroutineContext.isActive) {
                    runCatching { partFile.delete() }
                    throw CancellationException("Update download cancelled")
                }
                if (total > 0L && downloaded < total) {
                    runCatching { partFile.delete() }
                    return@withContext Result.failure(IOException("Incomplete APK download ($downloaded/$total)"))
                }
                onProgress(downloaded, maxOf(downloaded, total), 0L)
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            Result.success(finalFile)
        } catch (e: CancellationException) {
            runCatching { partFile.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { partFile.delete() }
            Result.failure(e)
        }
    }

    fun installApk(context: Context, apkFile: File): InstallResult {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            return InstallResult.Failed("APK file not found")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            return runCatching {
                val settingsIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(settingsIntent)
                InstallResult.NeedsPermission
            }.getOrElse {
                InstallResult.Failed(it.localizedMessage ?: "Permission denied")
            }
        }
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            InstallResult.Launched
        }.getOrElse {
            InstallResult.Failed(it.localizedMessage ?: "Could not open installer")
        }
    }
}
