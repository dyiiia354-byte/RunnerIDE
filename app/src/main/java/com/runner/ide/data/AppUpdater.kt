package com.runner.ide.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Информация о последнем релизе Runner IDE на GitHub. */
data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val apkSizeBytes: Long,
    val sha256Url: String?,
    val htmlUrl: String
)

sealed class UpdateCheckResult {
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class Available(val currentVersion: String, val release: AppReleaseInfo) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/**
 * Встроенный проверщик и загрузчик обновлений Runner IDE через GitHub Releases
 * с обязательной проверкой целостности `.sha256` (если файл контрольной суммы приложен к релизу).
 */
object AppUpdater {

    const val REPO_OWNER = "dyiiia354-byte"
    const val REPO_NAME = "RunnerIDE"
    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun currentVersionName(context: Context): String {
        return runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            info.versionName?.trim().orEmpty().ifBlank { "1.0" }
        }.getOrDefault("1.0")
    }

    /**
     * Сравнивает версии формата `v1.2.3` / `1.2.3-beta.1`.
     * Возвращает `true`, если [remote] строго новее [current].
     */
    fun isNewerVersion(remote: String, current: String): Boolean {
        val (rNums, rPre) = parseVersionParts(remote)
        val (cNums, cPre) = parseVersionParts(current)
        if (rNums.isEmpty() || cNums.isEmpty()) {
            return remote.trim().removePrefix("v") != current.trim().removePrefix("v")
        }
        val maxLen = maxOf(rNums.size, cNums.size)
        for (i in 0 until maxLen) {
            val rv = rNums.getOrElse(i) { 0 }
            val cv = cNums.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        // Релиз без pre-release суффикса новее pre-release той же версии (1.2.0 > 1.2.0-beta1).
        if (rPre.isEmpty() && cPre.isNotEmpty()) return true
        if (rPre.isNotEmpty() && cPre.isEmpty()) return false
        return rPre > cPre
    }

    private fun parseVersionParts(raw: String): Pair<List<Int>, String> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        val dashIdx = cleaned.indexOf('-')
        val mainPart = if (dashIdx >= 0) cleaned.substring(0, dashIdx) else cleaned
        val prePart = if (dashIdx >= 0) cleaned.substring(dashIdx + 1).lowercase() else ""
        val nums = mainPart.split('.')
            .mapNotNull { it.takeWhile(Char::isDigit).toIntOrNull() }
        return nums to prePart
    }

    /**
     * Извлекает 64-символьный hex SHA-256 из файла `.sha256` (формат `sha256sum` или голый хеш).
     */
    fun parseSha256Text(text: String, expectedFileName: String? = null): String? {
        val hexRegex = Regex("""\b([a-fA-F0-9]{64})\b""")
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (!expectedFileName.isNullOrBlank()) {
            val matchedLine = lines.firstOrNull { it.contains(expectedFileName, ignoreCase = true) }
            if (matchedLine != null) {
                hexRegex.find(matchedLine)?.groupValues?.getOrNull(1)?.let { return it.lowercase() }
            }
        }
        for (line in lines) {
            hexRegex.find(line)?.groupValues?.getOrNull(1)?.let { return it.lowercase() }
        }
        return null
    }

    fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    suspend fun checkForUpdate(context: Context): UpdateCheckResult = withContext(Dispatchers.IO) {
        val current = currentVersionName(context)
        try {
            val request = Request.Builder()
                .url(LATEST_RELEASE_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "RunnerIDE/$current")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (response.code == 404) {
                    return@withContext UpdateCheckResult.Error("Релизы ещё не опубликованы на GitHub.")
                }
                if (!response.isSuccessful) {
                    return@withContext UpdateCheckResult.Error("GitHub API вернул HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                val json = JSONObject(body)
                val tagName = json.optString("tag_name", "").trim()
                val versionName = tagName.removePrefix("v").removePrefix("V").ifBlank { tagName }
                val title = json.optString("name", tagName).ifBlank { tagName }
                val notes = json.optString("body", "").trim()
                val htmlUrl = json.optString("html_url", "https://github.com/$REPO_OWNER/$REPO_NAME/releases")

                val assets = json.optJSONArray("assets")
                var apkUrl = ""
                var apkName = ""
                var apkSize = 0L
                val shaAssets = mutableMapOf<String, String>()

                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        val url = asset.optString("browser_download_url", "")
                        if (name.endsWith(".apk", ignoreCase = true) && apkUrl.isEmpty()) {
                            apkName = name
                            apkUrl = url
                            apkSize = asset.optLong("size", 0L)
                        } else if (name.endsWith(".sha256", ignoreCase = true)) {
                            shaAssets[name.lowercase()] = url
                        }
                    }
                }

                if (apkUrl.isBlank()) {
                    return@withContext UpdateCheckResult.Error("В последнем релизе ($tagName) не найден APK-файл.")
                }

                val shaUrl = shaAssets["${apkName.lowercase()}.sha256"]
                    ?: shaAssets.values.firstOrNull()

                val release = AppReleaseInfo(
                    tagName = tagName,
                    versionName = versionName,
                    title = title,
                    notes = notes,
                    apkUrl = apkUrl,
                    apkName = apkName,
                    apkSizeBytes = apkSize,
                    sha256Url = shaUrl,
                    htmlUrl = htmlUrl
                )

                if (isNewerVersion(versionName, current)) {
                    UpdateCheckResult.Available(currentVersion = current, release = release)
                } else {
                    UpdateCheckResult.UpToDate(currentVersion = current)
                }
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.message ?: "Не удалось проверить обновления")
        }
    }

    /**
     * Скачивает APK в `cacheDir/updates/` и сверяет SHA-256 (если `.sha256` доступен в релизе).
     * При несовпадении контрольной суммы скачанный файл удаляется.
     */
    suspend fun downloadAndVerifyApk(
        context: Context,
        release: AppReleaseInfo,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Очищаем старые APK в кэше обновлений.
        updatesDir.listFiles()?.forEach { old ->
            if (old.isFile && old.name != release.apkName) old.delete()
        }
        val targetFile = File(updatesDir, release.apkName.ifBlank { "RunnerIDE-update.apk" })

        try {
            val expectedHash: String? = release.sha256Url?.let { shaUrl ->
                val shaReq = Request.Builder()
                    .url(shaUrl)
                    .header("User-Agent", "RunnerIDE-Updater")
                    .get()
                    .build()
                client.newCall(shaReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        parseSha256Text(resp.body?.string().orEmpty(), release.apkName)
                    } else null
                }
            }

            val apkReq = Request.Builder()
                .url(release.apkUrl)
                .header("User-Agent", "RunnerIDE-Updater")
                .get()
                .build()

            client.newCall(apkReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Ошибка загрузки APK: HTTP ${resp.code}"))
                }
                val body = resp.body
                    ?: return@withContext Result.failure(IllegalStateException("Пустой ответ при загрузке APK"))
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                var downloaded = 0L
                val buf = ByteArray(16 * 1024)

                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }

            if (expectedHash != null) {
                val actualHash = computeFileSha256(targetFile)
                if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                    targetFile.delete()
                    return@withContext Result.failure(
                        SecurityException(
                            "Контрольная сумма SHA-256 не совпала (ожидалось ${expectedHash.take(12)}…, получено ${actualHash.take(12)}…)."
                        )
                    )
                }
            }

            onProgress(1f)
            Result.success(targetFile)
        } catch (e: Exception) {
            targetFile.delete()
            Result.failure(e)
        }
    }

    fun buildInstallIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
