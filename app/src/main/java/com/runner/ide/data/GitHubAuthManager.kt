package com.runner.ide.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Сессия авторизации GitHub Device Flow (RFC 8628). */
data class GitHubDeviceCodeSession(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresInSec: Int,
    val intervalSec: Int
)

/** Профиль авторизованного пользователя GitHub. */
data class GitHubAccountProfile(
    val login: String,
    val name: String,
    val email: String,
    val id: Long = 0L,
    val avatarUrl: String = ""
) {
    /** Предпочитаемый email для git config (включая GitHub noreply). */
    val effectiveGitEmail: String
        get() = email.ifBlank {
            if (id > 0L) "$id+$login@users.noreply.github.com"
            else "$login@users.noreply.github.com"
        }

    val effectiveGitName: String
        get() = name.ifBlank { login }
}

/** Созданный Pull Request на GitHub. */
data class GitHubPullRequestResult(
    val number: Int,
    val htmlUrl: String,
    val title: String
)

/**
 * Авторизация GitHub через OAuth Device Flow + REST API (профиль и создание Pull Request).
 *
 * OAuth-токен хранится исключительно в [SecureStore] (AES-256-GCM в Android Keystore).
 * Поддерживает пользовательский OAuth Client ID (если разработчик задаст свой) и
 * стандартный Device Flow endpoint `https://github.com/login/device/code`.
 */
object GitHubAuthManager {

    private const val PREFS_NAME = "runner_github_prefs"
    private const val SECRET_KEY_TOKEN = "github_oauth_access_token"
    private const val KEY_CLIENT_ID = "github_oauth_client_id"
    private const val KEY_LOGIN = "github_user_login"
    private const val KEY_NAME = "github_user_name"
    private const val KEY_EMAIL = "github_user_email"
    private const val KEY_USER_ID = "github_user_id"
    private const val KEY_AVATAR = "github_user_avatar"

    // Публичный Client ID для OAuth Device Flow (можно переопределить в настройках подключения GitHub).
    const val DEFAULT_CLIENT_ID = "Iv1.b507a08c87ecfe98"
    const val DEFAULT_SCOPE = "repo read:user user:email"

    private const val DEVICE_CODE_URL = "https://github.com/login/device/code"
    private const val ACCESS_TOKEN_URL = "https://github.com/login/oauth/access_token"
    private const val API_BASE = "https://api.github.com"

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun getClientId(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_CLIENT_ID, null)?.trim()?.takeIf { it.isNotBlank() } ?: DEFAULT_CLIENT_ID
    }

    fun setClientId(context: Context, clientId: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_CLIENT_ID, clientId.trim()).apply()
    }

    fun getAccessToken(context: Context): String? =
        SecureStore.getSecret(context, SECRET_KEY_TOKEN)?.takeIf { it.isNotBlank() }

    fun saveAccessToken(context: Context, token: String): Boolean =
        SecureStore.putSecret(context, SECRET_KEY_TOKEN, token.trim())

    fun isSignedIn(context: Context): Boolean = !getAccessToken(context).isNullOrBlank()

    fun getSavedProfile(context: Context): GitHubAccountProfile? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val login = prefs.getString(KEY_LOGIN, null)?.takeIf { it.isNotBlank() } ?: return null
        return GitHubAccountProfile(
            login = login,
            name = prefs.getString(KEY_NAME, "") ?: "",
            email = prefs.getString(KEY_EMAIL, "") ?: "",
            id = prefs.getLong(KEY_USER_ID, 0L),
            avatarUrl = prefs.getString(KEY_AVATAR, "") ?: ""
        )
    }

    fun saveProfile(context: Context, profile: GitHubAccountProfile) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_LOGIN, profile.login)
            .putString(KEY_NAME, profile.name)
            .putString(KEY_EMAIL, profile.email)
            .putLong(KEY_USER_ID, profile.id)
            .putString(KEY_AVATAR, profile.avatarUrl)
            .apply()
    }

    fun signOut(context: Context) {
        SecureStore.removeSecret(context, SECRET_KEY_TOKEN)
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .remove(KEY_LOGIN)
            .remove(KEY_NAME)
            .remove(KEY_EMAIL)
            .remove(KEY_USER_ID)
            .remove(KEY_AVATAR)
            .apply()
    }

    /** Шаг 1 Device Flow: запрашивает код устройства и URL подтверждения. */
    suspend fun requestDeviceCode(
        clientId: String = DEFAULT_CLIENT_ID,
        scope: String = DEFAULT_SCOPE
    ): Result<GitHubDeviceCodeSession> = withContext(Dispatchers.IO) {
        runCatching {
            val body = FormBody.Builder()
                .add("client_id", clientId.trim())
                .add("scope", scope)
                .build()
            val req = Request.Builder()
                .url(DEVICE_CODE_URL)
                .header("Accept", "application/json")
                .post(body)
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("GitHub вернул HTTP ${resp.code}: ${raw.take(200)}")
                }
                parseDeviceCodeJson(raw)
            }
        }
    }

    internal fun parseDeviceCodeJson(raw: String): GitHubDeviceCodeSession {
        val obj = JSONObject(raw)
        val error = obj.optString("error").trim()
        if (error.isNotEmpty()) {
            val desc = obj.optString("error_description").ifBlank { error }
            throw IllegalStateException(desc)
        }
        val deviceCode = obj.optString("device_code").trim()
        val userCode = obj.optString("user_code").trim()
        val uri = obj.optString("verification_uri").trim().ifBlank { "https://github.com/login/device" }
        require(deviceCode.isNotEmpty() && userCode.isNotEmpty()) {
            "Некорректный ответ GitHub Device Flow"
        }
        return GitHubDeviceCodeSession(
            deviceCode = deviceCode,
            userCode = userCode,
            verificationUri = uri,
            expiresInSec = obj.optInt("expires_in", 900).coerceAtLeast(60),
            intervalSec = obj.optInt("interval", 5).coerceAtLeast(3)
        )
    }

    /**
     * Шаг 2 Device Flow: опрашивает GitHub до получения access_token, отмены или истечения срока.
     */
    suspend fun pollForAccessToken(
        session: GitHubDeviceCodeSession,
        clientId: String = DEFAULT_CLIENT_ID,
        shouldCancel: () -> Boolean = { false }
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val deadlineMs = System.currentTimeMillis() + session.expiresInSec * 1000L
            var intervalMs = session.intervalSec * 1000L

            while (System.currentTimeMillis() < deadlineMs) {
                if (shouldCancel()) {
                    throw IllegalStateException("Авторизация отменена")
                }
                delay(intervalMs)
                if (shouldCancel()) {
                    throw IllegalStateException("Авторизация отменена")
                }

                val form = FormBody.Builder()
                    .add("client_id", clientId.trim())
                    .add("device_code", session.deviceCode)
                    .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                    .build()
                val req = Request.Builder()
                    .url(ACCESS_TOKEN_URL)
                    .header("Accept", "application/json")
                    .post(form)
                    .build()

                val obj = client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Ошибка GitHub OAuth HTTP ${resp.code}")
                    }
                    JSONObject(raw)
                }

                val token = obj.optString("access_token").trim()
                if (token.isNotEmpty()) {
                    return@runCatching token
                }

                when (val err = obj.optString("error").trim()) {
                    "authorization_pending" -> Unit
                    "slow_down" -> intervalMs += 5_000L
                    "expired_token" -> throw IllegalStateException("Срок действия кода истёк. Запросите новый код.")
                    "access_denied" -> throw IllegalStateException("Доступ отклонён пользователем на GitHub.")
                    else -> throw IllegalStateException(
                        obj.optString("error_description").ifBlank { err.ifBlank { "Не удалось получить токен" } }
                    )
                }
            }
            throw IllegalStateException("Время ожидания подтверждения истекло")
        }
    }

    /** Загружает профиль пользователя GitHub (`/user`) по токену. */
    suspend fun fetchUserProfile(token: String): Result<GitHubAccountProfile> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("$API_BASE/user")
                .header("Accept", "application/vnd.github+json")
                .header("Authorization", "Bearer ${token.trim()}")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("GitHub /user вернул HTTP ${resp.code}: ${raw.take(180)}")
                }
                parseUserProfileJson(raw)
            }
        }
    }

    internal fun parseUserProfileJson(raw: String): GitHubAccountProfile {
        val obj = JSONObject(raw)
        val login = obj.optString("login").trim()
        require(login.isNotEmpty()) { "В ответе GitHub отсутствует login" }
        val id = obj.optLong("id", 0L)
        val name = obj.optString("name").takeIf { it != "null" }.orEmpty().trim()
        val email = obj.optString("email").takeIf { it != "null" }.orEmpty().trim()
        val avatar = obj.optString("avatar_url").takeIf { it != "null" }.orEmpty().trim()
        return GitHubAccountProfile(
            login = login,
            name = name.ifBlank { login },
            email = email.ifBlank {
                if (id > 0L) "$id+$login@users.noreply.github.com" else "$login@users.noreply.github.com"
            },
            id = id,
            avatarUrl = avatar
        )
    }

    /**
     * Извлекает `(owner, repo)` из GitHub remote URL:
     * - `https://github.com/owner/repo.git`
     * - `git@github.com:owner/repo.git`
     */
    fun parseGitHubOwnerRepo(remoteUrl: String): Pair<String, String>? {
        val clean = remoteUrl.trim()
        val httpsMatch = Regex("""https?://(?:[^@/\s]+@)?github\.com/([^/\s]+)/([^/\s#?]+)""", RegexOption.IGNORE_CASE)
            .find(clean)
        if (httpsMatch != null) {
            return httpsMatch.groupValues[1] to httpsMatch.groupValues[2].removeSuffix(".git")
        }
        val sshMatch = Regex("""git@github\.com:([^/\s]+)/([^/\s#?]+)""", RegexOption.IGNORE_CASE)
            .find(clean)
        if (sshMatch != null) {
            return sshMatch.groupValues[1] to sshMatch.groupValues[2].removeSuffix(".git")
        }
        return null
    }

    /**
     * Формирует аутентифицированный HTTPS URL для clone/push/pull (токен используется только в команде).
     */
    fun injectTokenIntoHttpsUrl(remoteUrl: String, token: String?): String {
        val cleanToken = token?.trim().orEmpty()
        if (cleanToken.isEmpty()) return remoteUrl
        val cleanUrl = remoteUrl.trim()
        if (!cleanUrl.startsWith("https://github.com/", ignoreCase = true)) return cleanUrl
        val rest = cleanUrl.removePrefix("https://").removePrefix("HTTPS://")
        return "https://x-access-token:$cleanToken@$rest"
    }

    /** Создаёт Pull Request через GitHub REST API (`POST /repos/{owner}/{repo}/pulls`). */
    suspend fun createPullRequest(
        token: String,
        owner: String,
        repo: String,
        title: String,
        body: String,
        head: String,
        base: String = "main"
    ): Result<GitHubPullRequestResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(title.isNotBlank()) { "Укажите заголовок Pull Request" }
            require(head.isNotBlank() && base.isNotBlank()) { "Укажите ветки head и base" }
            val payload = JSONObject().apply {
                put("title", title.trim())
                put("body", body.trim())
                put("head", head.trim())
                put("base", base.trim())
            }
            val req = Request.Builder()
                .url("$API_BASE/repos/$owner/$repo/pulls")
                .header("Accept", "application/vnd.github+json")
                .header("Authorization", "Bearer ${token.trim()}")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = runCatching { JSONObject(raw).optString("message") }.getOrNull().orEmpty()
                    throw IllegalStateException("GitHub PR HTTP ${resp.code}: ${msg.ifBlank { raw.take(180) }}")
                }
                val obj = JSONObject(raw)
                GitHubPullRequestResult(
                    number = obj.optInt("number", 0),
                    htmlUrl = obj.optString("html_url"),
                    title = obj.optString("title", title)
                )
            }
        }
    }
}
