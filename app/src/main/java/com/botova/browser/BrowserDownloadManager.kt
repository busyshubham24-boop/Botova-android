package com.botova.browser

import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.URLUtil
import androidx.core.app.NotificationCompat
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

object DownloadFilenameSanitizer {
    private const val MAX_NAME_LEN = 120
    private val UNSAFE_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    fun sanitize(rawName: String?, fallback: String = "download.bin"): String {
        val candidate = rawName
            ?.replace('\u0000', '_')
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.replace("..", "_")
            ?.replace(UNSAFE_CHARS, "_")
            ?.trim()
            ?.trimStart('.')
            ?.trimEnd('.')
            .orEmpty()
        if (candidate.isBlank() || candidate.none { it.isLetterOrDigit() }) return fallback
        return if (candidate.length <= MAX_NAME_LEN) {
            candidate
        } else {
            val dot = candidate.lastIndexOf('.')
            if (dot in 1 until candidate.length - 1 && candidate.length - dot <= 12) {
                val ext = candidate.substring(dot)
                candidate.substring(0, (MAX_NAME_LEN - ext.length).coerceAtLeast(1)) + ext
            } else {
                candidate.take(MAX_NAME_LEN)
            }
        }
    }
}

/**
 * Handles both authenticated GeckoView WebResponse.body streaming downloads (preserving cookies
 * and auth sessions) and public Android DownloadManager fallbacks, with system notifications
 * and in-app SlideNotice feedback.
 */
class BrowserDownloadManager(
    private val context: Context,
    private val app: BotovaApp
) {
    companion object {
        const val CHANNEL_ID = "botova_downloads"
        private const val CHANNEL_NAME = "Downloads"
        private val notifIdGen = AtomicInteger(9000)
        // One process-wide bounded pool avoids creating fresh idle workers on Activity recreation.
        private val downloadExecutor = Executors.newFixedThreadPool(3)
    }

    private val executor get() = downloadExecutor
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "File download progress and completion notices"
                    setSound(null, null)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun postNotification(notifId: Int, builder: NotificationCompat.Builder) {
        try {
            ensureNotificationChannel()
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.notify(notifId, builder.build())
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS denied by user on Android 13+; in-app SlideNotice still informs user.
        } catch (_: Exception) {}
    }

    fun startFromWebResponse(
        response: WebResponse,
        copyToClipboard: Boolean = false,
        persistInHistory: Boolean = true,
        onOpenDownloadsUi: () -> Unit
    ) {
        val url = response.uri
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        val contentDisposition = response.headers["Content-Disposition"] ?: response.headers["content-disposition"]
        val mimeType = (response.headers["Content-Type"] ?: response.headers["content-type"])
            ?.substringBefore(';')
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "application/octet-stream"
        val guessed = URLUtil.guessFileName(url, contentDisposition, mimeType)
        val fileName = DownloadFilenameSanitizer.sanitize(guessed)
        val totalBytes = (response.headers["Content-Length"] ?: response.headers["content-length"])
            ?.trim()?.toLongOrNull() ?: -1L
        val bodyStream = response.body

        if (bodyStream != null) {
            streamAuthenticatedBody(url, fileName, mimeType, totalBytes, bodyStream, onOpenDownloadsUi, copyToClipboard, persistInHistory)
        } else if (!copyToClipboard && persistInHistory) {
            // Only normal-session downloads may fall back to Android DownloadManager, which
            // cannot inherit Gecko's private-session cookie/storage context.
            enqueueSystemDownloadManager(url, fileName, mimeType, onOpenDownloadsUi)
        } else {
            mainHandler.post {
                val message = if (copyToClipboard) {
                    "The image response could not be copied"
                } else {
                    "Private download could not be streamed safely"
                }
                SlideNotice.show(context, message, "close", UiKit.COLOR_WARN)
            }
        }
    }

    private fun streamAuthenticatedBody(
        url: String,
        fileName: String,
        mimeType: String,
        totalBytes: Long,
        body: InputStream,
        onOpenDownloadsUi: () -> Unit,
        copyToClipboard: Boolean = false,
        persistInHistory: Boolean = true
    ) {
        val notifId = notifIdGen.incrementAndGet()
        mainHandler.post {
            SlideNotice.show(context, "Downloading $fileName", "download", onClick = onOpenDownloadsUi)
        }
        postNotification(
            notifId,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(fileName)
                .setContentText("Downloading…")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, 0, totalBytes <= 0L)
        )

        executor.execute {
            var savedUri: Uri? = null
            try {
                var downloaded = 0L
                var lastProgressMs = 0L
                val buf = ByteArray(16 * 1024)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, mimeType)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("Could not create download entry")
                    savedUri = uri
                    resolver.openOutputStream(uri)?.use { out ->
                        body.use { inp ->
                            while (true) {
                                val read = inp.read(buf)
                                if (read <= 0) break
                                out.write(buf, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastProgressMs >= 350L) {
                                    lastProgressMs = now
                                    val pct = if (totalBytes > 0L) ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99) else 0
                                    postNotification(
                                        notifId,
                                        NotificationCompat.Builder(context, CHANNEL_ID)
                                            .setSmallIcon(android.R.drawable.stat_sys_download)
                                            .setContentTitle(fileName)
                                            .setContentText(formatBytes(downloaded, totalBytes))
                                            .setOngoing(true)
                                            .setOnlyAlertOnce(true)
                                            .setProgress(100, pct, totalBytes <= 0L)
                                    )
                                }
                            }
                            out.flush()
                        }
                    } ?: throw IllegalStateException("Could not open output stream")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } else {
                    @Suppress("DEPRECATION")
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    if (!dir.exists()) dir.mkdirs()
                    val dest = uniqueFile(dir, fileName)
                    FileOutputStream(dest).use { out ->
                        body.use { inp ->
                            while (true) {
                                val read = inp.read(buf)
                                if (read <= 0) break
                                out.write(buf, 0, read)
                                downloaded += read
                            }
                            out.flush()
                        }
                    }
                    savedUri = Uri.fromFile(dest)
                }

                // Private-session downloads may still be explicitly saved to the user's Downloads
                // folder, but must not leave a second, persistent URL record inside Botova's
                // normal browsing/download history.
                if (persistInHistory) app.prefs.recordDownload(fileName, url, notifId.toLong())
                val openPending = savedUri?.let { uri ->
                    val openIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, mimeType)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    PendingIntent.getActivity(
                        context,
                        notifId,
                        openIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                }
                postNotification(
                    notifId,
                    NotificationCompat.Builder(context, CHANNEL_ID)
                        .setSmallIcon(android.R.drawable.stat_sys_download_done)
                        .setContentTitle(fileName)
                        .setContentText("Download complete (${formatBytes(downloaded, -1L)})")
                        .setAutoCancel(true)
                        .setOngoing(false)
                        .apply { if (openPending != null) setContentIntent(openPending) }
                )
                if (copyToClipboard && savedUri != null) {
                    copySavedUriToClipboard(savedUri, fileName, mimeType)
                }
                mainHandler.post {
                    SlideNotice.show(context, "Downloaded $fileName", "check", onClick = onOpenDownloadsUi)
                }
            } catch (e: Exception) {
                try { body.close() } catch (_: Exception) {}
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && savedUri != null) {
                    try { context.contentResolver.delete(savedUri, null, null) } catch (_: Exception) {}
                }
                postNotification(
                    notifId,
                    NotificationCompat.Builder(context, CHANNEL_ID)
                        .setSmallIcon(android.R.drawable.stat_notify_error)
                        .setContentTitle("Download failed: $fileName")
                        .setContentText(e.message ?: "Could not save file")
                        .setAutoCancel(true)
                )
                mainHandler.post {
                    SlideNotice.show(context, "Download failed: ${e.message ?: "error"}", "close", UiKit.COLOR_DANGER)
                }
            }
        }
    }

    fun startFromMediaUrl(
        url: String,
        mimeType: String,
        isPrivate: Boolean,
        copyToClipboard: Boolean = false,
        onOpenDownloadsUi: () -> Unit
    ) {
        val parsed = Uri.parse(url)
        if ((parsed.scheme != "https" && parsed.scheme != "http") || parsed.host.isNullOrBlank()) {
            SlideNotice.show(context, "This media URL cannot be downloaded", "close", UiKit.COLOR_WARN)
            return
        }
        val accept = when {
            mimeType.startsWith("image/") -> "image/*"
            mimeType.startsWith("video/") -> "video/*"
            else -> "*/*"
        }
        val request = try {
            WebRequest.Builder(url)
                .header("Accept", accept)
                .build()
        } catch (_: Exception) {
            SlideNotice.show(context, "Invalid media URL", "close", UiKit.COLOR_WARN)
            return
        }
        val flags = if (isPrivate) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else GeckoWebExecutor.FETCH_FLAGS_NONE
        try {
            GeckoWebExecutor(app.geckoRuntime).fetch(request, flags).accept(
                { response ->
                    if (response == null) {
                        mainHandler.post {
                            SlideNotice.show(context, "Media download returned no response", "close", UiKit.COLOR_WARN)
                        }
                        return@accept
                    }
                    if (response.statusCode !in 200..299) {
                        try { response.body?.close() } catch (_: Exception) {}
                        mainHandler.post {
                            SlideNotice.show(context, "Media download failed (HTTP ${response.statusCode})", "close", UiKit.COLOR_WARN)
                        }
                        return@accept
                    }
                    startFromWebResponse(
                        response = response,
                        onOpenDownloadsUi = onOpenDownloadsUi,
                        copyToClipboard = copyToClipboard,
                        persistInHistory = !isPrivate
                    )
                },
                { error ->
                    mainHandler.post {
                        SlideNotice.show(
                            context,
                            "Media download failed: ${error?.message ?: "network error"}",
                            "close",
                            UiKit.COLOR_DANGER
                        )
                    }
                }
            )
        } catch (error: Exception) {
            mainHandler.post {
                SlideNotice.show(
                    context,
                    "Media download failed: ${error.message ?: "network error"}",
                    "close",
                    UiKit.COLOR_DANGER
                )
            }
        }
    }

    private fun copySavedUriToClipboard(uri: Uri, fileName: String, mimeType: String) {
        val shareUri = if (uri.scheme == "file" && mimeType.startsWith("image/")) {
            try {
                val inserted = MediaStore.Images.Media.insertImage(
                    context.contentResolver,
                    uri.path,
                    fileName,
                    "Downloaded with Botova"
                )
                inserted?.let(Uri::parse)
            } catch (_: Exception) {
                null
            }
        } else {
            uri.takeIf { it.scheme == "content" }
        }
        if (shareUri == null) {
            mainHandler.post {
                SlideNotice.show(context, "Image downloaded, but a shareable clipboard URI was unavailable", "close", UiKit.COLOR_WARN)
            }
            return
        }
        mainHandler.post {
            try {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, fileName, shareUri))
                SlideNotice.show(context, "Image copied to clipboard", "copy")
            } catch (_: Exception) {
                SlideNotice.show(context, "Could not copy image", "close", UiKit.COLOR_WARN)
            }
        }
    }

    private fun enqueueSystemDownloadManager(
        url: String,
        fileName: String,
        mimeType: String,
        onOpenDownloadsUi: () -> Unit
    ) {
        try {
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(fileName)
                setDescription("Downloading with Botova")
                setMimeType(mimeType)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val id = dm.enqueue(req)
            app.prefs.recordDownload(fileName, url, id)
            mainHandler.post {
                SlideNotice.show(context, "Downloading $fileName", "download", onClick = onOpenDownloadsUi)
            }
        } catch (e: Exception) {
            mainHandler.post {
                SlideNotice.show(context, "Download failed: ${e.message}", "close", UiKit.COLOR_DANGER)
            }
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val base = name.substringBeforeLast('.', name)
        val ext = if ('.' in name) "." + name.substringAfterLast('.') else ""
        var i = 1
        while (f.exists() && i < 1000) {
            f = File(dir, "$base ($i)$ext")
            i++
        }
        return f
    }

    private fun formatBytes(done: Long, total: Long): String {
        fun fmt(b: Long): String = when {
            b >= 1024L * 1024L -> String.format("%.1f MB", b / (1024.0 * 1024.0))
            b >= 1024L -> String.format("%d KB", b / 1024L)
            else -> "$b B"
        }
        return if (total > 0L) "${fmt(done)} / ${fmt(total)}" else fmt(done)
    }
}
