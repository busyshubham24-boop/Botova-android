package com.botova.browser

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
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
    const val RELEASES_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=100"
    const val RELEASES_PAGE_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases"
    const val MAX_APK_BYTES = 250L * 1024L * 1024L

    fun isCheckDue(lastCheckedDay: String?, nowMs: Long): Boolean =
        UpdateSchedulePolicy.isCheckDue(lastCheckedDay, nowMs)

    fun shouldAutoInstall(autoInstallEnabled: Boolean, release: GitHubReleaseInfo): Boolean {
        val asset = release.apkAsset ?: return false
        return autoInstallEnabled &&
            release.approvalMetadata?.securityApproved == true &&
            UpdateSecurityPolicy.normalizeSha256(asset.sha256Digest) != null &&
            isAllowedDownloadUrl(asset.downloadUrl)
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

    fun isNewerGeckoViewVersion(remoteVersion: String?, installedVersion: String): Boolean {
        fun parts(raw: String): List<Long>? {
            val clean = raw.trim()
            if (!clean.matches(Regex("\\d+(?:\\.\\d+)+"))) return null
            return clean.split('.').map { it.toLongOrNull() ?: return null }
        }
        val remote = parts(remoteVersion ?: return false) ?: return false
        val installed = parts(installedVersion) ?: return false
        val count = maxOf(remote.size, installed.size)
        for (index in 0 until count) {
            val r = remote.getOrElse(index) { 0L }
            val i = installed.getOrElse(index) { 0L }
            if (r != i) return r > i
        }
        return false
    }

    fun isAllowedDownloadUrl(rawUrl: String?): Boolean {
        val u = rawUrl?.trim().orEmpty()
        if (!u.startsWith("https://", ignoreCase = true)) return false
        return try {
            val host = URI(u).host?.lowercase().orEmpty()
            host in ALLOWED_DOWNLOAD_HOSTS
        } catch (_: Exception) {
            false
        }
    }

    fun selectBestApkAsset(assets: List<ReleaseApkAsset>): ReleaseApkAsset? {
        val apks = assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) &&
                !it.name.contains("debug", ignoreCase = true) &&
                isAllowedDownloadUrl(it.downloadUrl)
        }
        if (apks.isEmpty()) return null
        return apks.firstOrNull { it.name.contains("arm64", ignoreCase = true) } ?: apks.first()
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
    val sizeBytes: Long,
    val sha256Digest: String? = null
)

data class GitHubReleaseInfo(
    val tagName: String,
    val releaseName: String,
    val displayVersion: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkAsset: ReleaseApkAsset?,
    val publishedAtMs: Long = 0L,
    val approvalMetadata: ReleaseApprovalMetadata? = null
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val release: GitHubReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String, val latestTag: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/**
 * Finds approved GeckoView engine releases, revalidates remote policy, verifies APK integrity
 * and installed signing identity, then hands the candidate to Android's package installer.
 */
object GitHubUpdateManager {

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun currentVersionName(context: Context): String {
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName?.takeIf { it.isNotBlank() } ?: "3.0"
        } catch (_: Exception) {
            "3.0"
        }
    }

    fun checkIfDueInBackground(
        context: Context,
        prefs: PrefsManager,
        onUpdateAvailable: (GitHubReleaseInfo) -> Unit
    ) {
        if (!prefs.autoCheckUpdates) return
        if (!prefs.pendingUpdateReleaseJson.isNullOrBlank()) {
            // Re-fetch the remote kill switch and release metadata before exposing a cached candidate.
            prefs.pendingUpdateReleaseJson = null
            val appContext = context.applicationContext
            val currentVersion = currentVersionName(appContext)
            val cohort = prefs.getOrCreateUpdateRolloutCohortId()
            ioExecutor.execute {
                val result = fetchLatestReleaseBlocking(currentVersion, cohort)
                if (result is UpdateCheckResult.UpdateAvailable) {
                    mainHandler.post { onUpdateAvailable(result.release) }
                }
            }
            return
        }
        checkForUpdates(context, prefs) { result ->
            if (result is UpdateCheckResult.UpdateAvailable) onUpdateAvailable(result.release)
        }
    }

    /** Called by WorkManager. A single local-day attempt is persisted before network I/O. */
    fun runScheduledCheck(context: Context): Boolean {
        val appContext = context.applicationContext
        val prefs = PrefsManager(appContext)
        val now = System.currentTimeMillis()
        val dayKey = UpdateSchedulePolicy.localDayKey(now)
        if (!UpdateDailyCheckGate.claim(prefs, dayKey, now)) {
            return prefs.isDailyUpdateCheckInProgress(dayKey, System.currentTimeMillis())
        }

        try {
            val cohort = prefs.getOrCreateUpdateRolloutCohortId()
            val result = fetchLatestReleaseBlocking(currentVersionName(appContext), cohort)
            prefs.pendingUpdateReleaseJson =
                if (result is UpdateCheckResult.UpdateAvailable) "pending" else null
        } finally {
            // Network/policy failures count as a completed daily attempt; only process death
            // before this point leaves a recoverable in-progress claim.
            prefs.completeDailyUpdateCheck(dayKey, System.currentTimeMillis())
        }
        return false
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
            release = release,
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
        val now = System.currentTimeMillis()
        val dayKey = UpdateSchedulePolicy.localDayKey(now)
        if (!UpdateDailyCheckGate.claim(prefs, dayKey, now)) {
            mainHandler.post { onResult(UpdateCheckResult.UpToDate(currentVersionName(context), "already-checked-today")) }
            return
        }
        val currentVer = currentVersionName(context)
        val cohort = prefs.getOrCreateUpdateRolloutCohortId()
        ioExecutor.execute {
            val result = try {
                fetchLatestReleaseBlocking(currentVer, cohort)
            } finally {
                // Release the daily claim only after the foreground request actually finishes.
                prefs.completeDailyUpdateCheck(dayKey, System.currentTimeMillis())
            }
            mainHandler.post { onResult(result) }
        }
    }

    private fun readUtf8Limited(connection: HttpURLConnection, maximumBytes: Int): String {
        val output = ByteArrayOutputStream(minOf(maximumBytes, 16 * 1024))
        connection.inputStream.use { input ->
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0) continue
                total += count
                if (total > maximumBytes) throw SecurityException("Remote response exceeded size limit")
                output.write(buffer, 0, count)
            }
        }
        return output.toByteArray().toString(Charsets.UTF_8)
    }

    private fun fetchRemotePolicyBlocking(currentVersion: String): RemoteUpdatePolicy {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(UpdateSecurityPolicy.POLICY_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache, no-store")
                setRequestProperty("Pragma", "no-cache")
                setRequestProperty("User-Agent", "BotovaBrowser/$currentVersion (Android)")
            }
            val code = conn.responseCode
            if (code !in 200..299) throw SecurityException("Remote update policy unavailable")
            if (conn.url.host?.lowercase() != "raw.githubusercontent.com") {
                throw SecurityException("Untrusted update policy host")
            }
            if (conn.contentLengthLong > 32_768L) throw SecurityException("Update policy too large")
            val raw = readUtf8Limited(conn, 32_768)
            return UpdateSecurityPolicy.parseRemotePolicy(raw)
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchLatestReleaseBlocking(
        currentVersion: String,
        installationCohortId: String
    ): UpdateCheckResult {
        var conn: HttpURLConnection? = null
        return try {
            // No release lookup is trusted unless the current emergency policy can be fetched
            // and parsed. Missing, stale, malformed, or unreachable policy means HOLD.
            val policy = fetchRemotePolicyBlocking(currentVersion)
            if (!policy.updatesEnabled) {
                return UpdateCheckResult.Error("Updates are temporarily paused by Botova security policy")
            }

            conn = (URL(UpdateVersionPolicy.RELEASES_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "BotovaBrowser/$currentVersion (Android)")
            }
            val code = conn.responseCode
            if (code == 404) return UpdateCheckResult.UpToDate(currentVersion, "no-published-release")
            if (code !in 200..299) return UpdateCheckResult.Error("GitHub release metadata unavailable")
            val body = readUtf8Limited(conn, 4_000_000)
            val releases = JSONArray(body)
            val installedGecko = BuildConfig.GECKOVIEW_VERSION

            // Search newest-first for an explicitly approved candidate. A blocked or
            // quarantined newest release does not prevent a prior approved recovery release.
            for (index in 0 until releases.length()) {
                val json = releases.optJSONObject(index) ?: continue
                if (json.optBoolean("draft", true) || json.optBoolean("prerelease", true)) continue

                val tag = json.optString("tag_name").trim()
                if (tag.isBlank() || tag in policy.blockedTags) continue
                val name = json.optString("name").trim().ifBlank { tag }
                val notes = json.optString("body").trim()
                val htmlUrl = json.optString("html_url").trim()
                val htmlUri = runCatching { URI(htmlUrl) }.getOrNull()
                if (htmlUri?.scheme != "https" || htmlUri.host?.lowercase() != "github.com") continue

                val publishedAt = runCatching {
                    Instant.parse(json.optString("published_at")).toEpochMilli()
                }.getOrDefault(0L)
                val approval = runCatching { UpdateSecurityPolicy.parseApprovalMetadata(notes) }.getOrNull()
                    ?: continue
                if (!UpdateSecurityPolicy.isReleaseAllowed(
                        policy = policy,
                        tagName = tag,
                        publishedAtMs = publishedAt,
                        approval = approval,
                        nowMs = System.currentTimeMillis(),
                        installationCohortId = installationCohortId
                    )
                ) continue

                val isNewEngine = UpdateVersionPolicy.isNewerGeckoViewVersion(
                    approval.geckoViewVersion,
                    installedGecko
                )
                if (!isNewEngine && !approval.engineRollback) continue
                if (approval.engineRollback && approval.geckoViewVersion == installedGecko) continue

                val assets = json.optJSONArray("assets") ?: continue
                val candidates = mutableListOf<ReleaseApkAsset>()
                for (assetIndex in 0 until assets.length()) {
                    val asset = assets.optJSONObject(assetIndex) ?: continue
                    candidates.add(
                        ReleaseApkAsset(
                            name = asset.optString("name"),
                            downloadUrl = asset.optString("browser_download_url"),
                            sizeBytes = asset.optLong("size", 0L),
                            sha256Digest = asset.optString("digest").takeIf { it.isNotBlank() }
                        )
                    )
                }
                val bestApk = UpdateVersionPolicy.selectBestApkAsset(candidates) ?: continue
                if (UpdateSecurityPolicy.normalizeSha256(bestApk.sha256Digest) == null) continue
                if (bestApk.sizeBytes !in 1..UpdateVersionPolicy.MAX_APK_BYTES) continue

                val displayVersion = "GeckoView ${approval.geckoViewVersion}"
                return UpdateCheckResult.UpdateAvailable(
                    GitHubReleaseInfo(
                        tagName = tag,
                        releaseName = name,
                        displayVersion = displayVersion,
                        releaseNotes = notes,
                        htmlUrl = htmlUrl,
                        apkAsset = bestApk,
                        publishedAtMs = publishedAt,
                        approvalMetadata = approval
                    )
                )
            }
            UpdateCheckResult.UpToDate(currentVersion, "no-approved-geckoview-release")
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.message ?: "Update safety checks could not be completed")
        } finally {
            conn?.disconnect()
        }
    }

    private fun encodePendingRelease(release: GitHubReleaseInfo): String {
        val asset = release.apkAsset ?: throw IllegalArgumentException("Missing APK asset")
        val approval = release.approvalMetadata ?: throw IllegalArgumentException("Missing approval")
        return JSONObject()
            .put("tag", release.tagName)
            .put("name", release.releaseName)
            .put("display", release.displayVersion)
            .put("notes", release.releaseNotes)
            .put("url", release.htmlUrl)
            .put("published", release.publishedAtMs)
            .put("approved", approval.securityApproved)
            .put("rollout", approval.rolloutPercent)
            .put("reviewed", approval.reviewedAtMs)
            .put("gecko", approval.geckoViewVersion)
            .put("rollback", approval.engineRollback)
            .put("asset", JSONObject()
                .put("name", asset.name)
                .put("url", asset.downloadUrl)
                .put("size", asset.sizeBytes)
                .put("digest", asset.sha256Digest))
            .toString()
    }

    private fun decodePendingRelease(raw: String): GitHubReleaseInfo {
        val json = JSONObject(raw)
        val assetJson = json.getJSONObject("asset")
        val asset = ReleaseApkAsset(
            name = assetJson.getString("name"),
            downloadUrl = assetJson.getString("url"),
            sizeBytes = assetJson.getLong("size"),
            sha256Digest = assetJson.getString("digest")
        )
        require(UpdateVersionPolicy.isAllowedDownloadUrl(asset.downloadUrl))
        require(UpdateSecurityPolicy.normalizeSha256(asset.sha256Digest) != null)
        val approval = ReleaseApprovalMetadata(
            securityApproved = json.getBoolean("approved"),
            rolloutPercent = json.getInt("rollout"),
            reviewedAtMs = json.getLong("reviewed"),
            geckoViewVersion = json.getString("gecko"),
            engineRollback = json.optBoolean("rollback", false)
        )
        return GitHubReleaseInfo(
            tagName = json.getString("tag"),
            releaseName = json.getString("name"),
            displayVersion = json.getString("display"),
            releaseNotes = json.getString("notes"),
            htmlUrl = json.getString("url"),
            apkAsset = asset,
            publishedAtMs = json.getLong("published"),
            approvalMetadata = approval
        )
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
                release = release,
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
        release: GitHubReleaseInfo,
        onProgress: (percent: Int, status: String) -> Unit,
        onReady: () -> Unit,
        onError: (String) -> Unit
    ) {
        val asset = release.apkAsset ?: run {
            onError("Release has no APK asset")
            return
        }
        val expectedSha = UpdateSecurityPolicy.normalizeSha256(asset.sha256Digest)
        if (!UpdateVersionPolicy.isAllowedDownloadUrl(asset.downloadUrl)) {
            onError("Blocked untrusted download host")
            return
        }
        if (expectedSha == null || asset.sizeBytes !in 1..UpdateVersionPolicy.MAX_APK_BYTES) {
            onError("Release integrity metadata is missing; installation blocked")
            return
        }

        ioExecutor.execute {
            if (!isReleaseStillApproved(activity.applicationContext, release)) {
                mainHandler.post { onError("Release was revoked or is no longer approved") }
                return@execute
            }
            val updatesDir = File(activity.filesDir, "updates")
            val tempFile = File(updatesDir, "botova-update-$expectedSha.apk.part")
            val finalFile = File(updatesDir, "botova-update-$expectedSha.apk")
            var conn: HttpURLConnection? = null
            try {
                if (!updatesDir.exists() && !updatesDir.mkdirs()) {
                    throw IllegalStateException("Cannot create update storage")
                }
                if (finalFile.exists()) {
                    try {
                        if (UpdateSecurityPolicy.sha256(finalFile).equals(expectedSha, ignoreCase = true)) {
                            verifyApkForInstalledApp(activity.applicationContext, finalFile)
                            mainHandler.post {
                                if (!activity.isFinishing && !activity.isDestroyed) {
                                    onReady()
                                    launchApkInstaller(activity, finalFile)
                                }
                            }
                            return@execute
                        }
                    } catch (_: Exception) {
                        // A cached candidate that no longer verifies is never handed to Android.
                    }
                    finalFile.delete()
                }

                // A process death can leave only this .part file. Never reuse it as an APK.
                if (tempFile.exists() && !tempFile.delete()) {
                    throw IllegalStateException("Cannot remove incomplete update download")
                }
                conn = (URL(asset.downloadUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 12_000
                    readTimeout = 20_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "BotovaBrowser (Android)")
                    setRequestProperty("Accept-Encoding", "identity")
                }
                val code = conn.responseCode
                if (code !in 200..299) throw IllegalStateException("Download failed (HTTP $code)")
                if (!UpdateVersionPolicy.isAllowedDownloadUrl(conn.url.toString())) {
                    throw SecurityException("Blocked redirect to untrusted host")
                }

                val responseLength = conn.contentLengthLong
                if (responseLength > 0L && responseLength != asset.sizeBytes) {
                    throw SecurityException("APK length does not match release metadata")
                }
                if (responseLength > UpdateVersionPolicy.MAX_APK_BYTES) {
                    throw SecurityException("APK exceeds safety size limit")
                }

                var downloaded = 0L
                val header = ByteArray(4)
                var headerRead = 0
                BufferedInputStream(conn.inputStream, 32 * 1024).use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(32 * 1024)
                        var lastUiPct = -1
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue
                            if (headerRead < 4) {
                                val take = minOf(4 - headerRead, count)
                                System.arraycopy(buffer, 0, header, headerRead, take)
                                headerRead += take
                            }
                            downloaded += count
                            if (downloaded > asset.sizeBytes || downloaded > UpdateVersionPolicy.MAX_APK_BYTES) {
                                throw SecurityException("APK exceeded its declared size")
                            }
                            output.write(buffer, 0, count)
                            val percent = ((downloaded * 100L) / asset.sizeBytes).toInt().coerceIn(0, 100)
                            if (percent != lastUiPct) {
                                lastUiPct = percent
                                val doneMb = String.format(Locale.US, "%.1f", downloaded / (1024.0 * 1024.0))
                                val totalMb = String.format(Locale.US, "%.1f", asset.sizeBytes / (1024.0 * 1024.0))
                                mainHandler.post { onProgress(percent, "Downloading $doneMb / $totalMb MB ($percent%)") }
                            }
                        }
                        output.flush()
                        output.fd.sync()
                    }
                }

                if (downloaded != asset.sizeBytes) {
                    throw SecurityException("Download is incomplete")
                }
                if (headerRead < 4 || !UpdateVersionPolicy.isValidApkHeader(header)) {
                    throw SecurityException("Downloaded file is not a valid APK archive")
                }
                val actualSha = UpdateSecurityPolicy.sha256(tempFile)
                if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                    throw SecurityException("APK SHA-256 verification failed")
                }

                // Match package ID, monotonically increasing versionCode, and the installed
                // signing certificate before the installer is ever launched.
                verifyApkForInstalledApp(activity.applicationContext, tempFile)
                if (!isReleaseStillApproved(activity.applicationContext, release)) {
                    throw SecurityException("Release approval was revoked during download")
                }

                if (!tempFile.renameTo(finalFile)) {
                    throw IllegalStateException("Could not atomically finalize verified APK")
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

    private fun isReleaseStillApproved(context: Context, release: GitHubReleaseInfo): Boolean {
        return try {
            val approval = release.approvalMetadata ?: return false
            val policy = fetchRemotePolicyBlocking(currentVersionName(context))
            val prefs = PrefsManager(context)
            UpdateSecurityPolicy.isReleaseAllowed(
                policy = policy,
                tagName = release.tagName,
                publishedAtMs = release.publishedAtMs,
                approval = approval,
                nowMs = System.currentTimeMillis(),
                installationCohortId = prefs.getOrCreateUpdateRolloutCohortId()
            )
        } catch (_: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyApkForInstalledApp(context: Context, apkFile: File) {
        val packageManager = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val installed = packageManager.getPackageInfo(context.packageName, flags)
        val candidate = packageManager.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: throw SecurityException("Android could not parse candidate APK")

        if (candidate.packageName != context.packageName) {
            throw SecurityException("APK package name does not match Botova")
        }

        val installedVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            installed.longVersionCode
        } else {
            installed.versionCode.toLong()
        }
        val candidateVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            candidate.longVersionCode
        } else {
            candidate.versionCode.toLong()
        }
        if (candidateVersionCode <= installedVersionCode) {
            throw SecurityException("APK versionCode is not newer than the installed version")
        }

        fun signerDigests(info: PackageInfo): Set<String> {
            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.signingInfo?.apkContentsSigners
            } else {
                info.signatures
            } ?: return emptySet()
            return signatures.map { UpdateSecurityPolicy.sha256Bytes(it.toByteArray()) }.toSet()
        }

        val installedSigners = signerDigests(installed)
        val candidateSigners = signerDigests(candidate)
        if (installedSigners.isEmpty() || candidateSigners != installedSigners) {
            throw SecurityException("APK signer does not match the installed Botova signing identity")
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
