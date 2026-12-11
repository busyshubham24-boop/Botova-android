package com.botova.browser

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Pure, unit-testable clock formatting helper for 12-hour vs 24-hour Home clock widget.
 */
object ClockFormatPolicy {
    fun formatTime(date: Date, use24Hour: Boolean, locale: Locale = Locale.getDefault()): String {
        val pattern = if (use24Hour) "HH:mm" else "h:mm a"
        return SimpleDateFormat(pattern, locale).format(date)
    }

    fun formatDate(date: Date, locale: Locale = Locale.getDefault()): String =
        SimpleDateFormat("EEE, MMM d", locale).format(date)
}

/**
 * Pure, unit-testable semantic version comparison and GitHub release asset validation.
 */
object UpdateVersionPolicy {
    const val REPO_OWNER = "busyshubham24-boop"
    const val REPO_NAME = "Botova-android"
    const val REPO_URL = "https://github.com/$REPO_OWNER/$REPO_NAME"
    const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    const val RELEASES_PAGE_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases"
    const val MAX_APK_BYTES = 250L * 1024L * 1024L
    const val AUTO_CHECK_INTERVAL_MS = 3L * 24L * 60L * 60L * 1000L

    fun isCheckDue(lastCheckMs: Long, nowMs: Long): Boolean {
        if (lastCheckMs <= 0L) return true
        return (nowMs - lastCheckMs) >= AUTO_CHECK_INTERVAL_MS
    }

    fun shouldAutoInstall(autoInstallEnabled: Boolean, release: GitHubReleaseInfo): Boolean {
        val asset = release.apkAsset ?: return false
        return autoInstallEnabled && isAllowedDownloadUrl(asset.downloadUrl)
    }

    private val SEMVER_REGEX = Regex("""(\d+)\.(\d+)(?:\.(\d+))?""")
    private val ALLOWED_DOWNLOAD_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com"
    )

    fun extractSemver(vararg candidates: String?): Triple<Int, Int, Int>? {
        for (raw in candidates) {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) continue
            val m = SEMVER_REGEX.find(text) ?: continue
            val major = m.groupValues[1].toIntOrNull() ?: continue
            val minor = m.groupValues[2].toIntOrNull() ?: 0
            val patch = m.groupValues[3].toIntOrNull() ?: 0
            return Triple(major, minor, patch)
        }
        return null
    }

    fun isNewerVersion(
        remoteTag: String?,
        remoteName: String?,
        remoteAssetName: String?,
        currentVersionName: String
    ): Boolean {
        val remote = extractSemver(remoteTag, remoteName, remoteAssetName) ?: return false
        val current = extractSemver(currentVersionName) ?: return false
        if (remote.first != current.first) return remote.first > current.first
        if (remote.second != current.second) return remote.second > current.second
        return remote.third > current.third
    }

    fun isAllowedDownloadUrl(rawUrl: String?): Boolean {
        val u = rawUrl?.trim().orEmpty()
        if (!u.startsWith("https://", ignoreCase = true)) return false
        return try {
            val host = URI(u).host?.lowercase().orEmpty()
            host in ALLOWED_DOWNLOAD_HOSTS || host.endsWith(".githubusercontent.com")
        } catch (_: Exception) {
            false
        }
    }

    fun selectBestApkAsset(assets: List<ReleaseApkAsset>): ReleaseApkAsset? {
        val apks = assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) && isAllowedDownloadUrl(it.downloadUrl)
        }
        if (apks.isEmpty()) return null
        return apks.firstOrNull { it.name.contains("arm64", ignoreCase = true) }
            ?: apks.firstOrNull { !it.name.contains("debug", ignoreCase = true) }
            ?: apks.first()
    }

    fun isValidApkHeader(headerBytes: ByteArray): Boolean =
        headerBytes.size >= 4 &&
            headerBytes[0] == 0x50.toByte() && // 'P'
            headerBytes[1] == 0x4B.toByte() && // 'K'
            headerBytes[2] == 0x03.toByte() &&
            headerBytes[3] == 0x04.toByte()
}

data class ReleaseApkAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long
)

data class GitHubReleaseInfo(
    val tagName: String,
    val releaseName: String,
    val displayVersion: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkAsset: ReleaseApkAsset?
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val release: GitHubReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String, val latestTag: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/**
 * Checks GitHub Releases for newer Botova Android builds, downloads the APK cleanly
 * into app-private cache, verifies APK headers, and hands it off to Android's package installer.
 */
object GitHubUpdateManager {

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun currentVersionName(context: Context): String {
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName?.takeIf { it.isNotBlank() } ?: "2.7.0"
        } catch (_: Exception) {
            "2.7.0"
        }
    }

    fun checkIfDueInBackground(
        context: Context,
        prefs: PrefsManager,
        onUpdateAvailable: (GitHubReleaseInfo) -> Unit
    ) {
        val now = System.currentTimeMillis()
        if (!UpdateVersionPolicy.isCheckDue(prefs.lastUpdateCheckMs, now)) return
        checkForUpdates(context, prefs) { result ->
            if (result is UpdateCheckResult.UpdateAvailable) {
                onUpdateAvailable(result.release)
            }
        }
    }

    fun autoDownloadAndInstall(
        activity: Activity,
        release: GitHubReleaseInfo
    ) {
        val apk = release.apkAsset ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        SlideNotice.show(activity, "Downloading Botova ${release.displayVersion}...", "download")
        downloadAndInstallApk(
            activity = activity,
            asset = apk,
            onProgress = { _, _ -> },
            onReady = {
                SlideNotice.show(activity, "Botova ${release.displayVersion} ready to install", "check")
            },
            onError = { err ->
                SlideNotice.show(activity, "Auto-update failed: $err", "close", UiKit.COLOR_DANGER)
            }
        )
    }

    fun checkForUpdates(
        context: Context,
        prefs: PrefsManager,
        onResult: (UpdateCheckResult) -> Unit
    ) {
        val currentVer = currentVersionName(context)
        ioExecutor.execute {
            val result = fetchLatestReleaseBlocking(currentVer)
            if (result !is UpdateCheckResult.Error) {
                prefs.lastUpdateCheckMs = System.currentTimeMillis()
            }
            mainHandler.post { onResult(result) }
        }
    }

    private fun fetchLatestReleaseBlocking(currentVersion: String): UpdateCheckResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(UpdateVersionPolicy.LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "BotovaBrowser/$currentVersion (Android)")
            }
            val code = conn.responseCode
            if (code == 404) {
                return UpdateCheckResult.UpToDate(currentVersion, "v$currentVersion")
            }
            if (code !in 200..299) {
                return UpdateCheckResult.Error("GitHub returned HTTP $code")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name").trim()
            val name = json.optString("name").trim().ifBlank { tag }
            val notes = json.optString("body").trim()
            val htmlUrl = json.optString("html_url").trim().ifBlank { UpdateVersionPolicy.RELEASES_PAGE_URL }

            val assetsList = mutableListOf<ReleaseApkAsset>()
            val assetsArr = json.optJSONArray("assets")
            if (assetsArr != null) {
                for (i in 0 until assetsArr.length()) {
                    val a = assetsArr.optJSONObject(i) ?: continue
                    assetsList.add(
                        ReleaseApkAsset(
                            name = a.optString("name"),
                            downloadUrl = a.optString("browser_download_url"),
                            sizeBytes = a.optLong("size", 0L)
                        )
                    )
                }
            }
            val bestApk = UpdateVersionPolicy.selectBestApkAsset(assetsList)
            val semver = UpdateVersionPolicy.extractSemver(tag, name, bestApk?.name)
            val displayVer = semver?.let { "v${it.first}.${it.second}.${it.third}" } ?: tag.ifBlank { name }

            if (UpdateVersionPolicy.isNewerVersion(tag, name, bestApk?.name, currentVersion)) {
                UpdateCheckResult.UpdateAvailable(
                    GitHubReleaseInfo(
                        tagName = tag,
                        releaseName = name,
                        displayVersion = displayVer,
                        releaseNotes = notes,
                        htmlUrl = htmlUrl,
                        apkAsset = bestApk
                    )
                )
            } else {
                UpdateCheckResult.UpToDate(currentVersion, displayVer)
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.message ?: "Unable to reach GitHub Releases")
        } finally {
            conn?.disconnect()
        }
    }

    fun showUpdateDialog(
        activity: Activity,
        app: BotovaApp,
        release: GitHubReleaseInfo,
        onOpenUrl: (String) -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val accent = app.prefs.accent.hex
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

        val currentVer = currentVersionName(activity)
        box.addView(
            UiKit.label(
                activity,
                "New release ${release.displayVersion} (current: v$currentVer)",
                13.5f,
                accent,
                bold = true
            )
        )
        release.apkAsset?.let { asset ->
            val mb = if (asset.sizeBytes > 0L) String.format(Locale.US, "%.1f MB", asset.sizeBytes / (1024.0 * 1024.0)) else ""
            box.addView(
                UiKit.label(
                    activity,
                    if (mb.isNotEmpty()) "${asset.name} · $mb" else asset.name,
                    11.5f,
                    UiKit.TEXT_MUTED
                )
            )
        }
        if (release.releaseNotes.isNotBlank()) {
            box.addView(UiKit.spacer(activity, 10))
            box.addView(
                UiKit.label(
                    activity,
                    release.releaseNotes.take(900),
                    12.5f,
                    UiKit.TEXT_SECONDARY
                )
            )
        }

        val statusTv = UiKit.label(activity, "", 12f, UiKit.TEXT_SECONDARY).apply {
            visibility = View.GONE
            setPadding(0, UiKit.dp(activity, 10), 0, UiKit.dp(activity, 4))
        }
        val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        box.addView(statusTv)
        box.addView(progress)

        val scroll = ScrollView(activity).apply { addView(box) }
        val apk = release.apkAsset
        if (apk == null) {
            UiKit.showModalDialog(
                context = activity,
                title = "Update available",
                content = scroll,
                positiveText = "Open GitHub",
                negativeText = "Later",
                accentColor = accent,
                onPositive = { onOpenUrl(release.htmlUrl) }
            )
            return
        }

        val actionRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, UiKit.dp(activity, 12), 0, 0)
        }
        var modalRef: android.app.Dialog? = null

        val githubBtn = UiKit.pillButton(activity, "Release notes", UiKit.BG_CARD, UiKit.TEXT_SECONDARY, UiKit.BORDER_LIGHT) {
            modalRef?.dismiss()
            onOpenUrl(release.htmlUrl)
        }
        lateinit var installBtn: TextView
        installBtn = UiKit.pillButton(activity, "Download & Install", accent, UiKit.ON_ACCENT) {
            installBtn.isEnabled = false
            installBtn.text = "Downloading..."
            statusTv.visibility = View.VISIBLE
            statusTv.text = "Connecting to GitHub..."
            progress.visibility = View.VISIBLE
            progress.isIndeterminate = true

            downloadAndInstallApk(
                activity = activity,
                asset = apk,
                onProgress = { pct, label ->
                    progress.isIndeterminate = pct < 0
                    if (pct >= 0) progress.progress = pct
                    statusTv.text = label
                },
                onReady = {
                    modalRef?.dismiss()
                },
                onError = { err ->
                    installBtn.isEnabled = true
                    installBtn.text = "Retry download"
                    progress.visibility = View.GONE
                    statusTv.text = err
                    statusTv.setTextColor(UiKit.COLOR_DANGER)
                }
            )
        }
        actionRow.addView(githubBtn)
        actionRow.addView(View(activity).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(activity, 8), 1) })
        actionRow.addView(installBtn)
        box.addView(actionRow)

        modalRef = UiKit.showModalDialog(
            context = activity,
            title = "Botova update available",
            content = scroll,
            positiveText = "Close",
            accentColor = accent
        )
    }

    private fun downloadAndInstallApk(
        activity: Activity,
        asset: ReleaseApkAsset,
        onProgress: (percent: Int, status: String) -> Unit,
        onReady: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (!UpdateVersionPolicy.isAllowedDownloadUrl(asset.downloadUrl)) {
            onError("Blocked untrusted download host")
            return
        }
        ioExecutor.execute {
            val updatesDir = File(activity.cacheDir, "updates").apply { mkdirs() }
            val tempFile = File(updatesDir, "botova-update.apk.part")
            val finalFile = File(updatesDir, "botova-update.apk")
            var conn: HttpURLConnection? = null
            try {
                if (tempFile.exists()) tempFile.delete()
                conn = (URL(asset.downloadUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 12_000
                    readTimeout = 20_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "BotovaBrowser (Android)")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Download failed (HTTP $code)")
                }
                val finalUrl = conn.url.toString()
                if (!UpdateVersionPolicy.isAllowedDownloadUrl(finalUrl)) {
                    throw SecurityException("Blocked redirect to untrusted host")
                }
                val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: asset.sizeBytes
                if (totalBytes > UpdateVersionPolicy.MAX_APK_BYTES) {
                    throw IllegalStateException("APK exceeds safety size limit")
                }

                var downloaded = 0L
                val header = ByteArray(4)
                var headerRead = 0
                BufferedInputStream(conn.inputStream, 32 * 1024).use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buf = ByteArray(32 * 1024)
                        var lastUiPct = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            if (headerRead < 4) {
                                val take = minOf(4 - headerRead, n)
                                System.arraycopy(buf, 0, header, headerRead, take)
                                headerRead += take
                            }
                            downloaded += n
                            if (downloaded > UpdateVersionPolicy.MAX_APK_BYTES) {
                                throw IllegalStateException("APK exceeded safety size limit")
                            }
                            output.write(buf, 0, n)
                            if (totalBytes > 0L) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastUiPct) {
                                    lastUiPct = pct
                                    val mbDone = String.format(Locale.US, "%.1f", downloaded / (1024.0 * 1024.0))
                                    val mbTot = String.format(Locale.US, "%.1f", totalBytes / (1024.0 * 1024.0))
                                    mainHandler.post { onProgress(pct, "Downloading $mbDone / $mbTot MB ($pct%)") }
                                }
                            }
                        }
                    }
                }

                if (headerRead < 4 || !UpdateVersionPolicy.isValidApkHeader(header)) {
                    tempFile.delete()
                    throw IllegalStateException("Downloaded file is not a valid APK archive")
                }
                if (finalFile.exists()) finalFile.delete()
                if (!tempFile.renameTo(finalFile)) {
                    tempFile.copyTo(finalFile, overwrite = true)
                    tempFile.delete()
                }

                mainHandler.post {
                    if (activity.isFinishing || activity.isDestroyed) return@post
                    onReady()
                    launchApkInstaller(activity, finalFile)
                }
            } catch (e: Exception) {
                tempFile.delete()
                mainHandler.post { onError(e.message ?: "Update download failed") }
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun launchApkInstaller(activity: Activity, apkFile: File) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
                SlideNotice.show(
                    activity,
                    "Allow 'Install unknown apps' for Botova, then tap update again",
                    "shield"
                )
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${activity.packageName}")
                )
                activity.startActivity(permIntent)
                return
            }
            val apkUri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(installIntent)
        } catch (e: Exception) {
            SlideNotice.show(activity, "Could not launch installer: ${e.message}", "close", UiKit.COLOR_DANGER)
        }
    }
}
