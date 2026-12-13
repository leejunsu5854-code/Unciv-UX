package com.unciv.app

import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Fork-only updater. One app-level consent covers download, validation and handoff to the OS installer.
 * Android retains installation permission, system confirmation and security checks.
 * Network work is off the UI thread. No credentials, game information or device identifiers are sent.
 */
@Suppress("DEPRECATION")
internal class UxUpdater(private val activity: AndroidLauncher) {
    private companion object {
        const val REPO = "leejunsu5854-code/Unciv-UX"
        const val PACKAGE = "com.unciv.ux"
        const val APK = "Unciv-UX.apk"
        const val MAX_APK = 150L * 1024 * 1024
        const val MAX_JSON = 256 * 1024
        val SHA = Regex("[0-9a-f]{64}")
        val TAG = Regex("ux-v([0-9]+)")
        val HOSTS = setOf("api.github.com", "github.com", "release-assets.githubusercontent.com",
            "objects.githubusercontent.com", "github-releases.githubusercontent.com")
    }

    private data class Release(val code: Long, val name: String, val tag: String,
                               val size: Long, val sha: String, val signer: String)

    private val korean = Locale.getDefault().language == "ko"
    private val stopped = AtomicBoolean(false)
    private var foreground = false
    private var checked = false
    private var available: Release? = null
    private var ready: File? = null
    private var waitingPermission = false
    private var dialog: AlertDialog? = null

    private fun tr(ko: String, en: String) = if (korean) ko else en
    private fun alive() = !stopped.get() && !activity.isFinishing && !activity.isDestroyed
    private fun canShow() = alive() && foreground
    private fun ui(action: () -> Unit) = activity.runOnUiThread { if (alive()) action() }

    fun onResume() {
        foreground = true
        if (!alive()) return
        if (waitingPermission) {
            waitingPermission = false
            if (canInstall()) installReady()
            else {
                ready?.delete()
                ready = null
                toast(tr("설치 권한이 허용되지 않았습니다.", "Installation permission was not granted."))
            }
        } else if (ready != null && dialog?.isShowing != true) installReady()
        else if (available != null && dialog?.isShowing != true) showAvailable()

        if (checked) return
        checked = true
        if (activity.packageName != PACKAGE ||
            activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) return
        Thread({
            try {
                val release = findUpdate()
                if (release != null) ui {
                    available = release
                    if (canShow()) showAvailable()
                }
            } catch (_: Exception) {
                // Offline, rate limited, or no valid release: do not interrupt normal play.
            }
        }, "ux-update-check").start()
    }

    fun onPause() { foreground = false }

    fun onDestroy() {
        stopped.set(true)
        dialog?.dismiss()
        dialog = null
        // Do not remove files already handed to the external package installer.
    }

    private fun installed(): PackageInfo =
        activity.packageManager.getPackageInfo(PACKAGE, signatureFlags())

    private fun signatureFlags() = if (Build.VERSION.SDK_INT >= 28)
        PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    private fun code(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28)
        info.longVersionCode else info.versionCode.toLong()

    private fun signer(info: PackageInfo): String {
        val signatures = if (Build.VERSION.SDK_INT >= 28)
            info.signingInfo?.apkContentsSigners else info.signatures
        require(signatures != null && signatures.size == 1)
        return hex(MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray()))
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }

    private fun open(url: String): HttpURLConnection {
        var current = URL(url)
        repeat(6) {
            check(!stopped.get())
            require(current.protocol == "https" && current.host in HOSTS && current.userInfo == null)
            val connection = current.openConnection() as HttpURLConnection
            connection.connectTimeout = 12000
            connection.readTimeout = 20000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "Unciv-UX-Updater")
            if (current.host == "api.github.com") {
                connection.setRequestProperty("Accept", "application/vnd.github+json")
            }
            try {
                val status = connection.responseCode
                if (status in 300..399) {
                    val location = connection.getHeaderField("Location") ?: throw IOException("No redirect")
                    current = URL(current, location)
                    connection.disconnect()
                } else if (status == 200) return connection
                else throw IOException("HTTP $status")
            } catch (ex: Exception) {
                connection.disconnect()
                throw ex
            }
        }
        throw IOException("Too many redirects")
    }

    private fun json(url: String): JSONObject {
        val connection = open(url)
        try {
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= MAX_JSON)
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            return JSONObject(String(bytes, Charsets.UTF_8))
        } finally { connection.disconnect() }
    }

    private fun findUpdate(): Release? {
        val current = installed()
        val latest = json("https://api.github.com/repos/$REPO/releases/latest")
        if (latest.optBoolean("draft") || latest.optBoolean("prerelease")) return null
        val tag = latest.getString("tag_name")
        val latestCode = TAG.matchEntire(tag)?.groupValues?.get(1)?.toLongOrNull() ?: return null
        if (latestCode <= code(current)) return null
        val metadata = json("https://github.com/$REPO/releases/download/$tag/update.json")
        val release = Release(metadata.getLong("versionCode"), metadata.getString("versionName"), tag,
            metadata.getLong("size"), metadata.getString("sha256").lowercase(Locale.ROOT),
            metadata.getString("signerSha256").lowercase(Locale.ROOT))
        require(metadata.getString("packageName") == PACKAGE)
        require(release.code == latestCode && release.name.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+")))
        require(release.size in 1..MAX_APK && SHA.matches(release.sha) && SHA.matches(release.signer))
        require(release.signer == signer(current))
        return release
    }

    private fun showAvailable() {
        val release = available ?: return
        if (!canShow()) return
        available = null
        val current = installed().versionName ?: "?"
        dialog = AlertDialog.Builder(activity)
            .setTitle(tr("새 업데이트", "Update available"))
            .setMessage(tr("Unciv-UX $current → ${release.name}\n\n업데이트하시겠습니까? 저장하지 않은 게임이 있다면 먼저 저장하세요. 다운로드 및 검증 후 설치 화면이 자동으로 열립니다.",
                "Unciv-UX $current → ${release.name}\n\nUpdate now? Save any game first. The installer opens automatically after download and verification."))
            .setNegativeButton(tr("나중에", "Later"), null)
            .setPositiveButton(tr("업데이트", "Update")) { _, _ -> download(release) }
            .show()
    }

    private fun download(release: Release) {
        val cancelled = AtomicBoolean(false)
        val progress = AlertDialog.Builder(activity)
            .setTitle(tr("업데이트 중", "Updating"))
            .setMessage("0%")
            .setNegativeButton(tr("취소", "Cancel")) { _, _ -> cancelled.set(true) }
            .setOnCancelListener { cancelled.set(true) }
            .show()
        dialog = progress
        Thread({
            var file: File? = null
            try {
                val directory = File(activity.cacheDir, "ux-updates")
                check(directory.isDirectory || directory.mkdirs())
                directory.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 172800000L }
                    ?.forEach { it.delete() }
                val target = File.createTempFile("update-", ".apk", directory)
                file = target
                val digest = MessageDigest.getInstance("SHA-256")
                val connection = open("https://github.com/$REPO/releases/download/${release.tag}/$APK")
                try {
                    var received = 0L
                    var previousPercent = -5
                    connection.inputStream.use { input ->
                        target.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                check(!cancelled.get() && !stopped.get())
                                val count = input.read(buffer)
                                if (count < 0) break
                                received += count
                                require(received <= release.size)
                                digest.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                                val percent = (received * 100 / release.size).toInt()
                                if (percent >= previousPercent + 5) {
                                    previousPercent = percent
                                    ui { if (progress.isShowing) progress.setMessage(tr("다운로드 $percent%", "Downloading $percent%")) }
                                }
                            }
                        }
                    }
                    require(received == release.size && hex(digest.digest()) == release.sha)
                } finally { connection.disconnect() }

                check(!cancelled.get() && !stopped.get())
                ui { if (progress.isShowing) progress.setMessage(tr("APK 검증 중…", "Verifying APK…")) }
                val archive = activity.packageManager.getPackageArchiveInfo(target.absolutePath, signatureFlags())
                    ?: throw IOException("Invalid APK")
                val current = installed()
                require(archive.packageName == PACKAGE && code(archive) == release.code && code(archive) > code(current))
                require(archive.versionName == release.name && signer(archive) == release.signer && signer(current) == release.signer)
                if (!alive() || cancelled.get()) return@Thread
                ui {
                    progress.dismiss()
                    if (cancelled.get()) target.delete()
                    else {
                        ready = target
                        if (canShow()) installReady()
                    }
                }
                file = null
            } catch (_: Exception) {
                ui {
                    progress.dismiss()
                    if (!cancelled.get() && canShow()) toast(tr("업데이트 다운로드 또는 검증 실패. 다음 실행 시 다시 시도해 주세요.",
                        "Download or verification failed. Try again when you reopen the app."))
                }
            } finally { file?.delete() }
        }, "ux-update-download").start()
    }

    private fun canInstall() = Build.VERSION.SDK_INT < 26 || activity.packageManager.canRequestPackageInstalls()

    /** The user's initial Update tap already authorized this verified APK's installer handoff. */
    private fun installReady() {
        val apk = ready ?: return
        if (!canShow()) return
        try {
            if (!canInstall() && Build.VERSION.SDK_INT >= 26) {
                waitingPermission = true
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.packageName)))
                return
            }

            val uri = FileProvider.getUriForFile(activity, activity.packageName + ".uxupdates", apk)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(intent)
            // Do not relaunch the installer on resume if the user cancels it.
            ready = null
        } catch (_: Exception) {
            waitingPermission = false
            ready = null
            apk.delete()
            toast(tr("설치 화면을 열 수 없습니다. 다음 실행 시 다시 시도해 주세요.",
                "Could not open the installer. Try again when you reopen the app."))
        }
    }

    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
}
