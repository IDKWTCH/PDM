package com.example.ui.i18n

import com.example.data.model.DownloadCategory
import com.example.data.model.DownloadStatus
import com.example.data.model.ProxyMode
import com.example.viewmodel.QueueFilter

/**
 * Clean bilingual helper (Persian default RTL + English LTR toggle).
 */
class Strings(val fa: Boolean) {
    fun t(persian: String, english: String): String = if (fa) persian else english

    val tabDownloads get() = t("دانلودها", "Downloads")
    val tabPlayer get() = t("پلیر", "Player")
    val tabBrowser get() = t("شکارچی", "Sniffer")
    val tabNetwork get() = t("شبکه", "Network")
    val tabSettings get() = t("تنظیمات", "Settings")

    val addDownload get() = t("لینک جدید", "New Link")
    val pauseAll get() = t("توقف همه", "Pause All")
    val resumeAll get() = t("ادامه همه", "Resume All")
    val unlimited get() = t("نامحدود", "Unlimited")
    val speedLimit get() = t("محدودیت سرعت", "Speed Limit")
    val activeSpeed get() = t("سرعت لحظه‌ای", "Live Speed")
    val activeThreads get() = t("دانلود فعال", "Active")
    val proxyStatus get() = t("پروکسی", "Proxy")
    val directConn get() = t("مستقیم (بدون پروکسی)", "Direct (No Proxy)")
    val searchHint get() = t("جستجو در نام فایل یا لینک...", "Search files or URLs...")
    val clipboardDetected get() = t("لینک در کلیپ‌بورد شناسایی شد", "URL detected in clipboard")
    val downloadNow get() = t("دانلود کن", "Download")

    fun filterLabel(f: QueueFilter): String = when (f) {
        QueueFilter.ALL -> t("همه", "All")
        QueueFilter.ACTIVE -> t("در حال دانلود", "Active")
        QueueFilter.QUEUED -> t("صف / متوقف", "Queue")
        QueueFilter.COMPLETED -> t("تکمیل‌شده", "Done")
        QueueFilter.FAILED -> t("خطادار", "Failed")
    }

    fun statusLabel(s: DownloadStatus): String = when (s) {
        DownloadStatus.QUEUED -> t("در صف", "Queued")
        DownloadStatus.ANALYZING -> t("در حال تحلیل...", "Analyzing...")
        DownloadStatus.DOWNLOADING -> t("در حال دانلود", "Downloading")
        DownloadStatus.MERGING -> t("ادغام بخش‌ها...", "Merging...")
        DownloadStatus.PAUSED -> t("متوقف شده", "Paused")
        DownloadStatus.COMPLETED -> t("تکمیل شده", "Completed")
        DownloadStatus.FAILED -> t("خطا در دانلود", "Failed")
        DownloadStatus.SCHEDULED -> t("زمان‌بندی شده", "Scheduled")
    }

    fun categoryLabel(c: DownloadCategory): String = when (c) {
        DownloadCategory.VIDEO -> t("ویدیو", "Video")
        DownloadCategory.AUDIO -> t("صوت", "Audio")
        DownloadCategory.ARCHIVE -> t("فشرده", "Archive")
        DownloadCategory.DOCUMENT -> t("اسناد", "Docs")
        DownloadCategory.PROGRAM -> t("برنامه", "Apps")
        DownloadCategory.IMAGE -> t("تصویر", "Image")
        DownloadCategory.OTHER -> t("سایر", "Other")
    }

    fun proxyModeLabel(m: ProxyMode): String = when (m) {
        ProxyMode.DIRECT -> t("مستقیم", "Direct")
        ProxyMode.HTTP -> "HTTP / HTTPS"
        ProxyMode.SOCKS5 -> "SOCKS5"
        ProxyMode.SYSTEM -> t("پروکسی سیستم", "System")
    }
}
