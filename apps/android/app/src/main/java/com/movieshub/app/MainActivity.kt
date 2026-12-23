package com.movieshub.app

import android.os.Bundle
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.Manifest
import android.util.Rational
import android.content.ContextWrapper
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.*
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.tasks.await
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem as PlayerMediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.work.Constraints
import androidx.work.BackoffPolicy
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.io.File
import java.util.concurrent.TimeUnit
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import com.startapp.sdk.adsbase.model.AdPreferences
import com.startapp.sdk.ads.banner.Banner

private data class MoviePalette(
    val background: Color,
    val panel: Color,
    val accent: Color,
    val muted: Color,
    val text: Color
)
private val LocalMoviePalette = staticCompositionLocalOf {
    MoviePalette(Color(0xFF050608), Color(0xFF11151B), Color(0xFFFFC94A), Color(0xFF9AA1AC), Color.White)
}
private object UiColors {
    val background: Color @Composable get() = LocalMoviePalette.current.background
    val panel: Color @Composable get() = LocalMoviePalette.current.panel
    val accent: Color @Composable get() = LocalMoviePalette.current.accent
    val muted: Color @Composable get() = LocalMoviePalette.current.muted
    val text: Color @Composable get() = LocalMoviePalette.current.text
    val surfaceAlt: Color @Composable get() = if (background == Color(0xFF07090D)) Color(0xFF202630) else Color(0xFFE8E4DB)
    val border: Color @Composable get() = if (background == Color(0xFF07090D)) Color(0xFF303640) else Color(0xFFD8D2C7)
    val selected: Color @Composable get() = accent.copy(alpha = if (background == Color(0xFF07090D)) 0.14f else 0.16f)
}

@Composable
private fun movieHubTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = UiColors.text,
    unfocusedTextColor = UiColors.text,
    focusedContainerColor = UiColors.panel,
    unfocusedContainerColor = UiColors.panel,
    focusedBorderColor = UiColors.accent,
    unfocusedBorderColor = UiColors.border,
    focusedLabelColor = UiColors.accent,
    unfocusedLabelColor = UiColors.muted,
    cursorColor = UiColors.accent
)

class MainActivity : ComponentActivity() {
    private val incomingShareUri = mutableStateOf<Uri?>(null)
    private val openDownloadsFromIntent = mutableStateOf(false)
    var playerScreenVisible: Boolean = false

    fun showTransitionAdIfAllowed() {
        if (isFinishing || isDestroyed || playerScreenVisible) return
        val prefs = getSharedPreferences("moviehub_ad_prefs", MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("last_interstitial_at", 0L) < 180 * 1000L) return
        val displayed = runCatching { StartAppAd.showAd(this) }.getOrDefault(false)
        if (displayed) prefs.edit().putLong("last_interstitial_at", now).apply()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching {
            if (BuildConfig.DEBUG) StartAppSDK.setTestAdsEnabled(true)
            StartAppSDK.initParams(applicationContext, "211966519")
                .setReturnAdsEnabled(false)
                .setCallback { }
                .init()
        }
        incomingShareUri.value = extractIncomingVideo(intent)
        openDownloadsFromIntent.value = intent?.getBooleanExtra("open_downloads", false) == true
        setContent {
            MoviesHubApp(
                incomingShareUri.value,
                openDownloadsFromIntent.value,
                onIncomingShareConsumed = { incomingShareUri.value = null },
                onOpenDownloadsConsumed = { openDownloadsFromIntent.value = false }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingShareUri.value = extractIncomingVideo(intent)
        openDownloadsFromIntent.value = intent.getBooleanExtra("open_downloads", false)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (android.os.Build.VERSION.SDK_INT >= 26 && playerScreenVisible) {
            runCatching {
                enterPictureInPictureMode(
                    android.app.PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .build()
                )
            }
        }
    }

    private fun extractIncomingVideo(source: Intent?): Uri? {
        val incoming = source ?: return null
        if (incoming.action != Intent.ACTION_SEND && incoming.action != Intent.ACTION_VIEW) return null
        val mime = incoming.type ?: return null
        if (!mime.startsWith("video/") && mime != "application/octet-stream") return null
        if (incoming.action == Intent.ACTION_VIEW) return incoming.data
        return if (android.os.Build.VERSION.SDK_INT >= 33) {
            incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            incoming.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
        }
    }
}

private enum class Screen { HOME, CATEGORIES, SEARCH, DETAIL, BULK_DOWNLOAD, PLAYER, DOWNLOADS, PROFILE, SETTINGS, AUTH, FAVORITES, HISTORY, NOTIFICATIONS }

data class SessionUser(val id: String, val email: String, val displayName: String)
data class AuthSessionData(val user: SessionUser, val accessToken: String, val refreshToken: String, val expiresAtMillis: Long)
internal data class HistoryEntry(
    val id: String,
    val content: MediaItem,
    val positionSeconds: Int,
    val durationSeconds: Int?,
    val versionId: String?,
    val completed: Boolean
)

private object SecureSessionStore {
    private fun preferences(context: Context) = EncryptedSharedPreferences.create(
        context,
        "moviehub_secure_session",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun read(context: Context): AuthSessionData? = runCatching {
        val prefs = preferences(context)
        val id = prefs.getString("user_id", null) ?: return null
        val email = prefs.getString("email", null) ?: return null
        val name = prefs.getString("display_name", null) ?: return null
        val access = prefs.getString("access_token", null) ?: return null
        val refresh = prefs.getString("refresh_token", null) ?: return null
        val expiresAt = prefs.getLong("expires_at", 0L)
        AuthSessionData(SessionUser(id, email, name), access, refresh, expiresAt)
    }.getOrNull()

    fun save(context: Context, session: AuthSessionData) {
        preferences(context).edit()
            .putString("user_id", session.user.id)
            .putString("email", session.user.email)
            .putString("display_name", session.user.displayName)
            .putString("access_token", session.accessToken)
            .putString("refresh_token", session.refreshToken)
            .putLong("expires_at", session.expiresAtMillis)
            .apply()
    }

    fun clear(context: Context) { preferences(context).edit().clear().apply() }
}

private data class InboxMessage(val id: String, val title: String, val body: String, val unread: Boolean)
private data class HomeRow(val title: String, val items: List<MediaItem>)

internal data class Genre(val slug: String, val name: String)

internal data class VideoVersion(
    val id: String,
    val label: String,
    val height: Int?,
    val durationSeconds: Int?
)

internal data class SeasonItem(val id: String, val number: Int, val title: String?, val episodeCount: Int)
internal data class EpisodeItem(
    val id: String, val number: Int, val title: String?, val description: String?,
    val durationSeconds: Int?, val versions: List<VideoVersion>, val poster: String? = null
)

private data class BulkDownloadSelection(
    val content: MediaItem,
    val season: SeasonItem,
    val episodes: List<EpisodeItem>
)

internal data class MediaItem(
    val id: String,
    val title: String,
    val type: String = "Film",
    val year: String = "",
    val description: String = "",
    val poster: String? = null,
    val slug: String = id,
    val trailerUrl: String? = null,
    val versions: List<VideoVersion> = emptyList(),
    val seasons: List<SeasonItem> = emptyList()
)

internal object MoviesHubApi {
    private class ApiHttpException(val statusCode: Int, message: String) : IllegalStateException(message)

    private fun request(path: String, method: String, body: JSONObject? = null, bearer: String? = null): String {
        val base = BuildConfig.API_BASE_URL.trimEnd('/')
        val connection = (URL(base + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10000
            readTimeout = 15000
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            bearer?.let { setRequestProperty("Authorization", "Bearer $it") }
        }
        return try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = runCatching { JSONObject(response).optString("message") }.getOrNull()
                throw ApiHttpException(code, message?.takeIf { it.isNotBlank() } ?: "Erreur API HTTP $code")
            }
            response
        } finally {
            connection.disconnect()
        }
    }

    private fun get(path: String): String = request(path, "GET")

    private fun refreshSession(session: AuthSessionData): AuthSessionData {
        val refreshed = JSONObject(request("/auth/refresh", "POST", JSONObject().put("refreshToken", session.refreshToken)))
        val user = refreshed.getJSONObject("user")
        return AuthSessionData(
            SessionUser(user.getString("id"), user.getString("email"), user.getString("displayName")),
            refreshed.getString("accessToken"),
            refreshed.getString("refreshToken"),
            System.currentTimeMillis() + refreshed.optLong("expiresIn", 900L) * 1000L
        )
    }

    private fun authorizedRequest(
        path: String,
        method: String,
        session: AuthSessionData,
        body: JSONObject? = null
    ): Pair<AuthSessionData, String> {
        var active = if (session.expiresAtMillis <= System.currentTimeMillis() + 60_000L) {
            refreshSession(session)
        } else session

        try {
            return active to request(path, method, body = body, bearer = active.accessToken)
        } catch (error: ApiHttpException) {
            if (error.statusCode != 401) throw error
            active = refreshSession(active)
            return active to request(path, method, body = body, bearer = active.accessToken)
        }
    }

    suspend fun authorizedPutRaw(path: String, session: AuthSessionData, body: JSONObject): Pair<AuthSessionData, String> =
        withContext(Dispatchers.IO) { authorizedRequest(path, "PUT", session, body) }

    suspend fun authenticateWithGoogle(firebaseIdToken: String): AuthSessionData = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("idToken", firebaseIdToken)
            .put("platform", "ANDROID")
            .put("deviceName", "Android")
        val result = JSONObject(request("/auth/google", "POST", body))
        val user = result.getJSONObject("user")
        AuthSessionData(
            SessionUser(user.getString("id"), user.getString("email"), user.getString("displayName")),
            result.getString("accessToken"),
            result.getString("refreshToken"),
            System.currentTimeMillis() + result.optLong("expiresIn", 900L) * 1000L
        )
    }

    suspend fun authenticate(email: String, password: String, displayName: String?, register: Boolean): AuthSessionData =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("email", email.trim())
                .put("password", password)
                .put("platform", "ANDROID")
                .put("deviceName", "Android")
            if (register) body.put("displayName", displayName?.trim().orEmpty())
            val result = JSONObject(request(if (register) "/auth/register" else "/auth/login", "POST", body))
            val user = result.getJSONObject("user")
            AuthSessionData(
                SessionUser(user.getString("id"), user.getString("email"), user.getString("displayName")),
                result.getString("accessToken"),
                result.getString("refreshToken"),
                System.currentTimeMillis() + result.optLong("expiresIn", 900L) * 1000L
            )
        }

    suspend fun authorizedGet(path: String, session: AuthSessionData): Pair<AuthSessionData, String> =
        withContext(Dispatchers.IO) { authorizedRequest(path, "GET", session) }

    suspend fun authorizedPost(path: String, session: AuthSessionData, body: JSONObject): Pair<AuthSessionData, String> =
        withContext(Dispatchers.IO) { authorizedRequest(path, "POST", session, body) }

    suspend fun putAuthorized(path: String, session: AuthSessionData, body: JSONObject? = null): AuthSessionData =
        withContext(Dispatchers.IO) { authorizedRequest(path, "PUT", session, body).first }

    suspend fun recordHistory(
        contentId: String,
        versionId: String,
        positionSeconds: Int,
        durationSeconds: Int,
        session: AuthSessionData
    ): AuthSessionData = putAuthorized(
        "/me/history",
        session,
        JSONObject()
            .put("contentId", contentId)
            .put("versionId", versionId)
            .put("positionSeconds", positionSeconds.coerceAtLeast(0))
            .put("durationSeconds", durationSeconds.coerceAtLeast(1))
            .put("completed", durationSeconds > 0 && positionSeconds >= durationSeconds * 0.95)
    )

    suspend fun deleteAuthorized(path: String, session: AuthSessionData): AuthSessionData =
        withContext(Dispatchers.IO) { authorizedRequest(path, "DELETE", session).first }

    suspend fun logout(refreshToken: String) = withContext(Dispatchers.IO) {
        request("/auth/logout", "POST", JSONObject().put("refreshToken", refreshToken))
    }

    suspend fun home(): List<MediaItem> = withContext(Dispatchers.IO) {
        parseMedia(get("/home"))
    }

    suspend fun homeRaw(): String = withContext(Dispatchers.IO) { get("/home") }

    fun parseHome(raw: String): List<MediaItem> = parseMedia(raw)

    suspend fun contents(type: String? = null, genre: String? = null): List<MediaItem> = withContext(Dispatchers.IO) {
        val params = mutableListOf<String>()
        type?.let { params += "type=$it" }
        genre?.let { params += "genre=${java.net.URLEncoder.encode(it, "UTF-8")}" }
        params += "limit=30"
        parseMedia(get("/contents?${params.joinToString("&")}"))
    }

    suspend fun genres(): List<Genre> = withContext(Dispatchers.IO) {
        val root = JSONObject(get("/genres"))
        val array = root.optJSONArray("genres") ?: return@withContext emptyList()
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val slug = item.optString("slug")
                val name = item.optString("name")
                if (slug.isNotBlank() && name.isNotBlank()) add(Genre(slug, name))
            }
        }
    }

    fun parseAccountItems(raw: String): List<MediaItem> = parseMedia(raw)

    fun parseHistory(raw: String): List<HistoryEntry> {
        val root = JSONObject(raw)
        val array = root.optJSONArray("items") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val entry = array.optJSONObject(i) ?: continue
                val content = entry.optJSONObject("content") ?: continue
                add(
                    HistoryEntry(
                        id = entry.optString("id"),
                        content = parseItem(content),
                        positionSeconds = entry.optInt("positionSeconds"),
                        durationSeconds = entry.optInt("durationSeconds").takeIf { it > 0 },
                        versionId = entry.optString("versionId").takeIf { it.isNotBlank() && it != "null" },
                        completed = entry.optBoolean("completed")
                    )
                )
            }
        }
    }

    suspend fun search(query: String): List<MediaItem> = withContext(Dispatchers.IO) {
        parseMedia(get("/search?q=${java.net.URLEncoder.encode(query, "UTF-8")}"))
    }

    suspend fun detail(slug: String): MediaItem? = withContext(Dispatchers.IO) {
        runCatching { parseItem(JSONObject(get("/contents/${java.net.URLEncoder.encode(slug, "UTF-8")}"))) }.getOrNull()
    }

    suspend fun publicDownloadUrl(versionId: String): String = withContext(Dispatchers.IO) {
        val encodedId = java.net.URLEncoder.encode(versionId, "UTF-8")
        JSONObject(request("/public/versions/$encodedId/download", "POST")).getString("url")
    }

    suspend fun seasonEpisodes(seasonId: String): List<EpisodeItem> = withContext(Dispatchers.IO) {
        val root = JSONObject(get("/seasons/${java.net.URLEncoder.encode(seasonId, "UTF-8")}/episodes"))
        val array = root.optJSONArray("episodes") ?: return@withContext emptyList()
        buildList {
            for (index in 0 until array.length()) {
                val episode = array.optJSONObject(index) ?: continue
                val versionsArray = episode.optJSONArray("versions")
                val versions = buildList {
                    if (versionsArray != null) for (versionIndex in 0 until versionsArray.length()) {
                        val version = versionsArray.optJSONObject(versionIndex) ?: continue
                        val versionId = version.optString("id")
                        if (versionId.isBlank()) continue
                        val height = version.optInt("height").takeIf { it > 0 }
                        val label = version.optString("label").takeIf { it.isNotBlank() }
                            ?: height?.let { "${it}p" } ?: "Version vidéo ${versionIndex + 1}"
                        add(VideoVersion(versionId, label, height, version.optInt("durationSeconds").takeIf { it > 0 }))
                    }
                }
                add(EpisodeItem(
                    id = episode.optString("id"), number = episode.optInt("number"),
                    title = episode.optString("title").takeIf { it.isNotBlank() && it != "null" },
                    description = episode.optString("description").takeIf { it.isNotBlank() && it != "null" },
                    durationSeconds = episode.optInt("durationSeconds").takeIf { it > 0 },
                    versions = versions,
                    poster = episode.optString("posterUrl").takeIf { it.isNotBlank() && it != "null" }
                        ?: episode.optString("poster").takeIf { it.isNotBlank() && it != "null" }
                        ?: episode.optString("thumbnailUrl").takeIf { it.isNotBlank() && it != "null" }
                ))
            }
        }.sortedBy { it.number }
    }

    private fun parseMedia(raw: String): List<MediaItem> {
        val root = JSONObject(raw)
        val result = mutableListOf<MediaItem>()
        val keys = listOf("newReleases", "trending", "newSeasons", "upcoming", "items", "contents", "results")
        keys.forEach { key ->
            val array = root.optJSONArray(key)
            if (array != null) {
                for (i in 0 until array.length()) {
                    array.optJSONObject(i)?.let { obj ->
                        val item = parseItem(obj)
                        if (result.none { it.id == item.id }) result += item
                    }
                }
            }
        }
        if (result.isEmpty()) {
            val data = root.optJSONObject("data")
            val array = data?.optJSONArray("items") ?: data?.optJSONArray("contents")
            if (array != null) for (i in 0 until array.length()) array.optJSONObject(i)?.let { result += parseItem(it) }
        }
        return result
    }

    private fun parseItem(obj: JSONObject): MediaItem {
        val source = obj.optJSONObject("content") ?: obj.optJSONObject("data") ?: obj
        val id = source.optString("id", source.optString("slug", source.optString("title", "item")))
        val posterObject = source.optJSONObject("primaryPoster") ?: source.optJSONObject("poster")
        val trailerObject = source.optJSONObject("primaryTrailer") ?: source.optJSONObject("trailer")
        val trailerUrl = source.optString("trailerUrl").takeIf { it.startsWith("https://") }
            ?: trailerObject?.optString("url")?.takeIf { it.startsWith("https://") }
        val poster = source.optString("posterUrl").takeIf { it.startsWith("http") }
            ?: source.optString("imageUrl").takeIf { it.startsWith("http") }
            ?: posterObject?.optString("url")?.takeIf { it.startsWith("http") }
        val versionsArray = source.optJSONArray("versions")
        val versions = buildList {
            if (versionsArray != null) for (index in 0 until versionsArray.length()) {
                val version = versionsArray.optJSONObject(index) ?: continue
                val versionId = version.optString("id")
                if (versionId.isBlank()) continue
                val height = version.optInt("height").takeIf { it > 0 }
                val label = version.optString("label").takeIf { it.isNotBlank() }
                    ?: height?.let { "${it}p" } ?: "Version vidéo ${index + 1}"
                add(VideoVersion(versionId, label, height, version.optInt("durationSeconds").takeIf { it > 0 }))
            }
        }
        val seasonsArray = source.optJSONArray("seasons")
        val seasons = buildList {
            if (seasonsArray != null) for (index in 0 until seasonsArray.length()) {
                val season = seasonsArray.optJSONObject(index) ?: continue
                val seasonId = season.optString("id")
                if (seasonId.isBlank()) continue
                add(SeasonItem(
                    id = seasonId,
                    number = season.optInt("number"),
                    title = season.optString("title").takeIf { it.isNotBlank() && it != "null" },
                    episodeCount = season.optInt("episodeCount")
                ))
            }
        }.sortedBy { it.number }
        return MediaItem(
            id = id,
            slug = source.optString("slug", id),
            title = source.optString("title", "Sans titre"),
            type = source.optString("type", "Film"),
            year = source.optString("year", ""),
            description = source.optString("description", ""),
            poster = poster,
            trailerUrl = trailerUrl,
            versions = versions,
            seasons = seasons
        )
    }
}

@Composable
private fun MoviesHubApp(
    incomingShareUri: Uri?,
    openDownloadsFromIntent: Boolean,
    onIncomingShareConsumed: () -> Unit,
    onOpenDownloadsConsumed: () -> Unit
) {
    var screen by remember { mutableStateOf(if (openDownloadsFromIntent) Screen.DOWNLOADS else Screen.HOME) }
    val backStack = remember { mutableStateListOf<Screen>() }
    val navigate: (Screen) -> Unit = { destination ->
        if (destination != screen) { backStack.add(screen); screen = destination }
    }
    val goBack: () -> Unit = {
        screen = if (backStack.isNotEmpty()) backStack.removeAt(backStack.lastIndex) else Screen.HOME
    }
    val context = LocalContext.current
    val downloadWorkInfos by WorkManager.getInstance(context)
        .getWorkInfosByTagLiveData(PrivateDownloadWorker.TAG).observeAsState(emptyList())
    val activeDownloadCount = downloadWorkInfos.count {
        it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED
    }
    LaunchedEffect(openDownloadsFromIntent) {
        if (openDownloadsFromIntent) {
            backStack.clear()
            screen = Screen.DOWNLOADS
            onOpenDownloadsConsumed()
        }
    }
    var importedVideos by remember { mutableStateOf(listSharedVideos(context)) }
    var transferNotice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(incomingShareUri) {
        val uri = incomingShareUri
        if (uri != null) {
            runCatching { importSharedVideo(context, uri) }
                .onSuccess {
                    importedVideos = listSharedVideos(context)
                    transferNotice = "Vidéo reçue : ${it.title}"
                    screen = Screen.DOWNLOADS
                }
                .onFailure { transferNotice = it.message ?: "Réception impossible." }
            onIncomingShareConsumed()
        }
    }
    var session by remember { mutableStateOf(SecureSessionStore.read(context)) }
    var adsAllowed by remember { mutableStateOf(session == null) }
    LaunchedEffect(session?.user?.id) {
        val current = session
        if (current == null) {
            adsAllowed = true
        } else {
            adsAllowed = false
            runCatching { MoviesHubApi.authorizedGet("/me/subscription", current) }
                .onSuccess { (updated, raw) ->
                    session = updated
                    SecureSessionStore.save(context, updated)
                    adsAllowed = !JSONObject(raw).optJSONObject("benefits")?.optBoolean("adsDisabled", false).orFalse()
                }
        }
    }
    val preferences = remember { context.getSharedPreferences("moviehub_preferences", 0) }
    var themeMode by remember {
        mutableStateOf(preferences.getString("theme", "Sombre") ?: "Sombre")
    }
    var appLanguage by remember {
        mutableStateOf(preferences.getString("language", null))
    }
    LaunchedEffect(themeMode) {
        preferences.edit().putString("theme", themeMode).apply()
    }
    LaunchedEffect(appLanguage) {
        appLanguage?.let { preferences.edit().putString("language", it).apply() }
    }
    var splash by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<MediaItem?>(null) }
    var bulkDownloadSelection by remember { mutableStateOf<BulkDownloadSelection?>(null) }
    var offlinePlaybackPath by remember { mutableStateOf<String?>(null) }
    var offlinePlaybackTitle by remember { mutableStateOf<String?>(null) }
    var streamingPlaybackUrl by remember { mutableStateOf<String?>(null) }
    var playbackProgressId by remember { mutableStateOf<String?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf("Tous") }
    var genres by remember { mutableStateOf<List<Genre>>(emptyList()) }
    var genreRows by remember { mutableStateOf<List<HomeRow>>(emptyList()) }
    var inbox by remember { mutableStateOf<List<InboxMessage>>(emptyList()) }
    var unread by remember { mutableStateOf(0) }
    var inboxError by remember { mutableStateOf<String?>(null) }
    var followed by remember { mutableStateOf<Set<String>>(emptySet()) }
    var followError by remember { mutableStateOf<String?>(null) }
    var media by remember {
        mutableStateOf(
            runCatching {
                preferences.getString("home_catalogue_cache", null)
                    ?.let(MoviesHubApi::parseHome).orEmpty()
            }.getOrDefault(emptyList())
        )
    }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val leavePlayer: () -> Unit = {
        goBack()
        val current = session
        scope.launch {
            val mayShowAd = if (current == null) true else runCatching {
                val (updated, raw) = MoviesHubApi.authorizedGet("/me/subscription", current)
                session = updated
                SecureSessionStore.save(context, updated)
                !JSONObject(raw).optJSONObject("benefits")?.optBoolean("adsDisabled", false).orFalse()
            }.getOrDefault(false)
            if (mayShowAd) {
                delay(500)
                (context.findActivity() as? MainActivity)?.showTransitionAdIfAllowed()
            }
        }
    }
    BackHandler(enabled = !splash && screen != Screen.HOME) {
        if (screen == Screen.PLAYER) leavePlayer() else goBack()
    }
    var authError by remember { mutableStateOf<String?>(null) }
    var accountItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var accountLoading by remember { mutableStateOf(false) }
    var accountError by remember { mutableStateOf<String?>(null) }
    var historyIds by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var historyProgress by remember { mutableStateOf<Map<String, Pair<Int, Int>>>(emptyMap()) }
    var favoriteIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(session?.user?.id, screen == Screen.NOTIFICATIONS) {
        val current = session ?: run { inbox = emptyList(); unread = 0; followed = emptySet(); return@LaunchedEffect }
        runCatching { MoviesHubApi.authorizedGet("/me/notifications?limit=50", current) }.onSuccess { (updated, raw) ->
            session = updated; SecureSessionStore.save(context, updated)
            val root = JSONObject(raw); val arr = root.optJSONArray("items")
            inbox = buildList { if (arr != null) for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                val n = row.optJSONObject("notification") ?: continue
                add(InboxMessage(row.optString("id"), n.optString("title"), n.optString("body"), row.isNull("readAt")))
            } }
            unread = root.optInt("unread"); inboxError = null
        }.onFailure { inboxError = "Impossible de charger les notifications" }
        runCatching { MoviesHubApi.authorizedGet("/me/follows?limit=50", current) }.onSuccess { (_, raw) ->
            val arr = JSONObject(raw).optJSONArray("items")
            followed = buildSet { if (arr != null) for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.optJSONObject("content")?.optString("id")?.let { add(it) }
            } }
        }
    }
    LaunchedEffect(session?.user?.id) {
        val current = session ?: return@LaunchedEffect
        runCatching { MoviesHubApi.authorizedGet("/me/favorites", current) }
            .onSuccess { (updated, raw) ->
                session = updated
                SecureSessionStore.save(context, updated)
                favoriteIds = MoviesHubApi.parseAccountItems(raw).map { it.id }.toSet()
            }
    }

    LaunchedEffect(Unit) {
        // Show the real app shell immediately; load independent catalogue requests together.
        splash = false
        loading = media.isEmpty()
        kotlinx.coroutines.coroutineScope {
            val homeRequest = async { runCatching { MoviesHubApi.homeRaw() } }
            val genresRequest = async { runCatching { MoviesHubApi.genres() } }
            homeRequest.await()
                .onSuccess { raw ->
                    preferences.edit().putString("home_catalogue_cache", raw).apply()
                    media = MoviesHubApi.parseHome(raw)
                    error = null
                }
                .onFailure {
                    if (media.isEmpty()) error = "Connexion à l’API indisponible"
                }
            genresRequest.await()
                .onSuccess { loaded ->
                genres = loaded
                genreRows = kotlinx.coroutines.coroutineScope {
                    loaded.take(12).map { genre ->
                        async { runCatching { HomeRow(genre.name, MoviesHubApi.contents(genre = genre.slug)) }.getOrNull() }
                    }.mapNotNull { it.await() }.filter { it.items.isNotEmpty() }
                }
            }
        }
        loading = false
    }

    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) { "Clair" -> false; "Système" -> systemDark; else -> true }
    val palette = if (useDark) {
        MoviePalette(Color(0xFF07090D), Color(0xFF131720), Color(0xFFF2C344), Color(0xFFADB4C0), Color(0xFFF8F7F3))
    } else {
        MoviePalette(Color(0xFFF4F1E9), Color.White, Color(0xFF9A6500), Color(0xFF68645C), Color(0xFF191919))
    }
    CompositionLocalProvider(
        LocalMoviePalette provides palette,
        LocalMovieHubLanguage provides (appLanguage ?: "fr")
    ) {
    MaterialTheme(colorScheme = if (useDark) darkColorScheme(
        primary = palette.accent, background = palette.background, surface = palette.panel,
        onPrimary = palette.background, onBackground = palette.text, onSurface = palette.text
    ) else lightColorScheme(
        primary = palette.accent, background = palette.background, surface = palette.panel,
        onPrimary = Color.White, onBackground = palette.text, onSurface = palette.text
    )) {
        if (splash) {
            SplashScreen()
        } else if (appLanguage == null) {
            LanguageSelectionScreen(onSelect = { appLanguage = it })
        } else {
            Scaffold(
                containerColor = UiColors.background,
                bottomBar = {
                    if (screen in listOf(Screen.HOME, Screen.CATEGORIES, Screen.DOWNLOADS, Screen.PROFILE)) {
                        BottomNavigationBar(screen, activeDownloadCount, UiColors.panel) { destination -> backStack.clear(); if (destination == Screen.CATEGORIES) activeFilter = "Tous"; screen = destination }
                    }
                }
            ) { padding ->
                Box(
                    Modifier.fillMaxSize()
                        .background(if (useDark) Brush.verticalGradient(listOf(Color(0xFF07090D), Color(0xFF10141D), Color(0xFF07090D))) else Brush.verticalGradient(listOf(palette.background, Color.White, palette.background)))
                        .padding(padding)
                ) {
                    when (screen) {
                        Screen.HOME -> HomeScreen(
                            media, loading, error, adsAllowed, genreRows, unread,
                            onNotifications = { if (session == null) navigate(Screen.AUTH) else navigate(Screen.NOTIFICATIONS) },
                            onFilterChange = { filter ->
                                val type = when (filter) {
                                    "Films" -> "MOVIE"
                                    "Séries" -> "SERIES"
                                    "Animes" -> "ANIME"
                                    else -> null
                                }
                                scope.launch {
                                    loading = true
                                    runCatching { if (type == null) MoviesHubApi.home() else MoviesHubApi.contents(type) }
                                        .onSuccess { media = it; error = null }
                                        .onFailure { error = "Impossible de charger cette catégorie" }
                                    loading = false
                                }
                            },
                            onCategories = { navigate(Screen.CATEGORIES) },
                            onSearch = { navigate(Screen.SEARCH) },
                            onSelect = { selected = it; navigate(Screen.DETAIL); detailLoading = true; scope.launch { MoviesHubApi.detail(it.slug)?.let { fresh -> selected = fresh }; detailLoading = false } }
                        )
                        Screen.CATEGORIES -> CategoriesScreen(
                            activeFilter, genres, media, loading,
                            onFilter = { category ->
                                activeFilter = category.slug
                                scope.launch {
                                    loading = true
                                    runCatching {
                                        if (category.slug.startsWith("type:")) {
                                            MoviesHubApi.contents(type = category.slug.substringAfter("type:"))
                                        } else {
                                            MoviesHubApi.contents(genre = category.slug)
                                        }
                                    }
                                        .onSuccess { media = it; error = null }
                                        .onFailure { error = "Impossible de charger cette catégorie" }
                                    loading = false
                                }
                            },
                            onClearFilter = {
                                activeFilter = "Tous"
                                scope.launch {
                                    loading = true
                                    runCatching { MoviesHubApi.contents() }
                                        .onSuccess { media = it; error = null }
                                        .onFailure { error = "Impossible de charger le catalogue" }
                                    loading = false
                                }
                            },
                            onBack = { goBack() },
                            onSelect = {
                                selected = it
                                navigate(Screen.DETAIL)
                                detailLoading = true
                                scope.launch {
                                    MoviesHubApi.detail(it.slug)?.let { fresh -> selected = fresh }
                                    detailLoading = false
                                }
                            }
                        )
                        Screen.SEARCH -> SearchScreen(
                            query = searchText,
                            onQuery = { searchText = it },
                            onSelect = {
                                selected = it
                                navigate(Screen.DETAIL)
                                detailLoading = true
                                scope.launch {
                                    MoviesHubApi.detail(it.slug)?.let { fresh -> selected = fresh }
                                    detailLoading = false
                                }
                            }
                        )
                        Screen.NOTIFICATIONS -> InboxScreen(inbox, inboxError, onBack = { goBack() }, onRead = { message ->
                            val current = session
                            if (current != null && message.unread) scope.launch {
                                runCatching { MoviesHubApi.authorizedPost("/me/notifications/" + message.id + "/read", current, JSONObject()) }.onSuccess { (updated, _) ->
                                    session = updated; SecureSessionStore.save(context, updated)
                                    inbox = inbox.map { if (it.id == message.id) it.copy(unread = false) else it }; unread = (unread - 1).coerceAtLeast(0)
                                }.onFailure { inboxError = "Impossible de marquer comme lu" }
                            }
                        }, onReadAll = {
                            val current = session
                            if (current != null) scope.launch {
                                runCatching { MoviesHubApi.authorizedPost("/me/notifications/read-all", current, JSONObject()) }.onSuccess { (updated, _) ->
                                    session = updated; SecureSessionStore.save(context, updated); inbox = inbox.map { it.copy(unread = false) }; unread = 0
                                }.onFailure { inboxError = "Impossible de marquer comme lu" }
                            }
                        })
                        Screen.DETAIL -> DetailScreen(
                            selected, detailLoading,
                            isFavorite = selected?.id in favoriteIds,
                            isFollowed = selected?.id in followed,
                            followError = followError,
                            onFollow = {
                                val item = selected; val current = session
                                if (current == null) navigate(Screen.AUTH)
                                else if (item != null) scope.launch {
                                    val wasFollowed = item.id in followed
                                    runCatching {
                                        if (wasFollowed) MoviesHubApi.deleteAuthorized("/me/follows/" + item.id, current)
                                        else MoviesHubApi.putAuthorized("/me/follows/" + item.id, current, JSONObject().put("notifyNewEpisodes", true).put("notifyNewSeasons", true))
                                    }.onSuccess { updated ->
                                        session = updated; SecureSessionStore.save(context, updated)
                                        followed = if (wasFollowed) followed - item.id else followed + item.id
                                        followError = null
                                    }.onFailure { followError = "Impossible de modifier le suivi" }
                                }
                            },
                            onBack = { goBack() },
                            onDownload = { version, title ->
                                enqueuePrivateDownload(context, selected, version, title)
                            },
                            onBulkDownload = { content, season, episodes ->
                                bulkDownloadSelection = BulkDownloadSelection(content, season, episodes)
                                navigate(Screen.BULK_DOWNLOAD)
                            },
                            onOpenDownloads = { backStack.clear(); screen = Screen.DOWNLOADS },
                            onPlayEpisode = { version, title ->
                                scope.launch {
                                    runCatching { MoviesHubApi.publicDownloadUrl(version.id) }
                                        .onSuccess { url ->
                                            offlinePlaybackPath = null
                                            streamingPlaybackUrl = url
                                            offlinePlaybackTitle = title
                                            playbackProgressId = version.id
                                            navigate(Screen.PLAYER)
                                        }
                                        .onFailure { accountError = "Lecture impossible : ${it.message ?: "lien indisponible"}" }
                                }
                            },
                            onFavorite = {
                                val item = selected
                                val current = session
                                if (item != null && current == null) navigate(Screen.AUTH)
                                else if (item != null && current != null) scope.launch {
                                    val wasFavorite = item.id in favoriteIds
                                    runCatching {
                                        if (wasFavorite) MoviesHubApi.deleteAuthorized("/me/favorites/${item.id}", current)
                                        else MoviesHubApi.putAuthorized("/me/favorites/${item.id}", current)
                                    }.onSuccess { updated ->
                                        session = updated
                                        SecureSessionStore.save(context, updated)
                                        favoriteIds = if (wasFavorite) favoriteIds - item.id else favoriteIds + item.id
                                    }.onFailure { accountError = it.message ?: "Action impossible" }
                                }
                            }
                        )
                        Screen.BULK_DOWNLOAD -> {
                            val selection = bulkDownloadSelection
                            if (selection != null) {
                                BulkEpisodeDownloadScreen(
                                    selection = selection,
                                    onBack = { goBack() },
                                    onDownload = { episode, version ->
                                        val title = "${selection.content.title} - Saison ${selection.season.number} - Épisode ${episode.number}"
                                        enqueuePrivateDownload(context, selection.content, version, title, episode.poster ?: selection.content.poster)
                                    }
                                )
                            } else {
                                EmptyMessage("Aucune saison sélectionnée.")
                            }
                        }
                        Screen.PLAYER -> PlayerScreen(
                            item = selected,
                            offlineFilePath = offlinePlaybackPath,
                            offlineTitle = offlinePlaybackTitle,
                            streamingUrl = streamingPlaybackUrl,
                            progressId = playbackProgressId,
                            onBack = leavePlayer
                        )
                        Screen.DOWNLOADS -> DownloadsScreen(
                            importedVideos = importedVideos,
                            transferNotice = transferNotice,
                            session = session,
                            onSessionUpdated = { updated -> session = updated; SecureSessionStore.save(context, updated) },
                            onLogin = { navigate(Screen.AUTH) },
                            onCloudReceived = { importedVideos = listSharedVideos(context); transferNotice = "Fichier reçu dans ta bibliothèque privée." },
                            onNoticeConsumed = { transferNotice = null },
                            onTransferError = { transferNotice = it },
                            onPlayOffline = { path, title ->
                                playbackProgressId = null
                                offlinePlaybackPath = path
                                streamingPlaybackUrl = null
                                offlinePlaybackTitle = title
                                selected = null
                                navigate(Screen.PLAYER)
                            },
                            onPlayStreaming = { versionId, title ->
                                scope.launch {
                                    runCatching { MoviesHubApi.publicDownloadUrl(versionId) }
                                        .onSuccess { url ->
                                            offlinePlaybackPath = null
                                            streamingPlaybackUrl = url
                                            offlinePlaybackTitle = title
                                            selected = null
                                            navigate(Screen.PLAYER)
                                        }
                                        .onFailure { transferNotice = "Lecture impossible : ${it.message ?: "lien indisponible"}" }
                                }
                            },
                            onDeleteImported = { video ->
                                video.file.delete()
                                importedVideos = listSharedVideos(context)
                            }
                        )
                        Screen.PROFILE -> ProfileScreen(
                            session = session,
                            onSessionUpdated = { updated -> session = updated; SecureSessionStore.save(context, updated) },
                            onLogin = { navigate(Screen.AUTH) },
                            onFavorites = {
                                if (session == null) navigate(Screen.AUTH) else {
                                    navigate(Screen.FAVORITES)
                                    accountLoading = true
                                    scope.launch {
                                        runCatching { MoviesHubApi.authorizedGet("/me/favorites", session!!) }
                                            .onSuccess { (updated, raw) ->
                                                session = updated
                                                SecureSessionStore.save(context, updated)
                                                accountItems = MoviesHubApi.parseAccountItems(raw)
                                                accountError = null
                                            }
                                            .onFailure { accountError = it.message ?: "Favoris indisponibles" }
                                        accountLoading = false
                                    }
                                }
                            },
                            onHistory = {
                                if (session == null) navigate(Screen.AUTH) else {
                                    navigate(Screen.HISTORY)
                                    accountLoading = true
                                    scope.launch {
                                        runCatching { MoviesHubApi.authorizedGet("/me/history", session!!) }
                                            .onSuccess { (updated, raw) ->
                                                session = updated
                                                SecureSessionStore.save(context, updated)
                                                val parsed = MoviesHubApi.parseHistory(raw)
                                                accountItems = parsed.map { it.content }
                                                historyIds = parsed.associate { it.content.id to it.id }
                                                historyProgress = parsed.associate { it.content.id to (it.positionSeconds to (it.durationSeconds ?: 0)) }
                                                accountError = null
                                            }
                                            .onFailure { accountError = it.message ?: "Historique indisponible" }
                                        accountLoading = false
                                    }
                                }
                            },
                            onLogout = {
                                val current = session
                                scope.launch {
                                    if (current != null) runCatching { MoviesHubApi.logout(current.refreshToken) }
                                    SecureSessionStore.clear(context)
                                    session = null
                                }
                            },
                            onSettings = { navigate(Screen.SETTINGS) }
                        )
                        Screen.FAVORITES -> AccountListScreen(
                            title = "Mes favoris", items = accountItems, loading = accountLoading, error = accountError,
                            onBack = { goBack() }, onSelect = { selected = it; navigate(Screen.DETAIL) },
                            onRemove = { item ->
                                val current = session
                                if (current != null) scope.launch {
                                    runCatching { MoviesHubApi.deleteAuthorized("/me/favorites/${item.id}", current) }
                                        .onSuccess { updated ->
                                            session = updated; SecureSessionStore.save(context, updated)
                                            accountItems = accountItems.filterNot { it.id == item.id }
                                        }
                                        .onFailure { accountError = it.message ?: "Suppression impossible" }
                                }
                            }
                        )
                        Screen.HISTORY -> AccountListScreen(
                            title = "Historique", items = accountItems, loading = accountLoading, error = accountError,
                            historyProgress = historyProgress,
                            onBack = { goBack() }, onSelect = { selected = it; navigate(Screen.DETAIL) },
                            onRemove = { item ->
                                val historyId = historyIds[item.id]
                                val current = session
                                if (historyId != null && current != null) scope.launch {
                                    runCatching { MoviesHubApi.deleteAuthorized("/me/history/$historyId", current) }
                                        .onSuccess { updated ->
                                            session = updated; SecureSessionStore.save(context, updated)
                                            accountItems = accountItems.filterNot { it.id == item.id }
                                            historyProgress = historyProgress - item.id
                                        }
                                        .onFailure { accountError = it.message ?: "Suppression impossible" }
                                }
                            }
                        )
                        Screen.AUTH -> AuthScreen(
                            error = authError,
                            onErrorConsumed = { authError = null },
                            onBack = { goBack() },
                            onGoogleSignIn = {
                                scope.launch {
                                    runCatching {
                                        val credentialManager = CredentialManager.create(context)
                                        // Flux explicite adapté au bouton « Continuer avec Google ».
                                        // Contrairement au flux de sélection silencieux, il ouvre le sélecteur de compte.
                                        val googleOption = GetSignInWithGoogleOption.Builder(
                                            context.getString(R.string.default_web_client_id)
                                        ).build()
                                        val request = GetCredentialRequest.Builder()
                                            .addCredentialOption(googleOption)
                                            .build()
                                        val response = credentialManager.getCredential(context, request)
                                        val credential = response.credential
                                        if (credential !is CustomCredential || credential.type != TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                                            error("Type de compte Google non reconnu.")
                                        }
                                        val googleCredential = GoogleIdTokenCredential.createFrom(credential.data)
                                        val firebaseCredential = GoogleAuthProvider.getCredential(googleCredential.idToken, null)
                                        val authResult = FirebaseAuth.getInstance().signInWithCredential(firebaseCredential).await()
                                        val firebaseUser = authResult.user ?: error("Compte Firebase introuvable.")
                                        val firebaseToken = firebaseUser.getIdToken(true).await().token
                                            ?: error("Jeton Firebase indisponible.")
                                        MoviesHubApi.authenticateWithGoogle(firebaseToken)
                                    }.onSuccess {
                                        SecureSessionStore.save(context, it)
                                        session = it
                                        goBack()
                                    }.onFailure {
                                        authError = if (it is NoCredentialException) {
                                            "Aucun compte Google proposé. Vérifie Google Play Services et réessaie."
                                        } else {
                                            it.message ?: "Connexion Google impossible"
                                        }
                                    }
                                }
                            },
                            onSubmit = { email, password, displayName, register ->
                                scope.launch {
                                    runCatching { MoviesHubApi.authenticate(email, password, displayName, register) }
                                        .onSuccess {
                                            SecureSessionStore.save(context, it)
                                            session = it
                                            goBack()
                                        }
                                        .onFailure { authError = it.message ?: "Connexion impossible" }
                                }
                            }
                        )
                        Screen.SETTINGS -> SettingsScreen(
                            themeMode = themeMode,
                            language = appLanguage ?: "fr",
                            onThemeChange = { themeMode = it },
                            onLanguageChange = { appLanguage = it },
                            onBack = { goBack() }
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun LanguageSelectionScreen(onSelect: (String) -> Unit) {
    Column(
        Modifier.fillMaxSize().background(UiColors.background).verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.moviehub_logo),
            contentDescription = "Movie X",
            modifier = Modifier.size(116.dp),
            contentScale = ContentScale.Fit
        )
        Spacer(Modifier.height(22.dp))
        MovieHubText("Choisis ta langue", color = UiColors.text, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(8.dp))
        MovieHubText(
            "La langue pourra être modifiée à tout moment dans les paramètres.",
            color = UiColors.muted,
            fontSize = 13.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        MovieHubLanguages.options.forEach { option ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 5.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(UiColors.panel)
                    .clickable { onSelect(option.code) }
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MovieHubText(option.nativeName, color = UiColors.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Icon(Icons.Default.ChevronRight, null, tint = UiColors.accent)
            }
        }
    }
}

@Composable
private fun SplashScreen() {
    Box(Modifier.fillMaxSize().background(
        Brush.verticalGradient(listOf(UiColors.background, UiColors.surfaceAlt, UiColors.background))
    ), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Image(
                painter = painterResource(id = R.drawable.moviehub_logo),
                contentDescription = "Logo MoviesHub",
                modifier = Modifier.size(132.dp),
                contentScale = ContentScale.Fit
            )
            MovieHubText("Tes films, séries et animés\nau même endroit", color = UiColors.text, fontSize = 14.sp, lineHeight = 21.sp)
            Spacer(Modifier.height(95.dp))
            LinearProgressIndicator(color = UiColors.accent, trackColor = UiColors.border, modifier = Modifier.width(170.dp))
            MovieHubText("Chargement…", color = UiColors.muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun BottomNavigationBar(screen: Screen, activeDownloadCount: Int, containerColor: Color, onNavigate: (Screen) -> Unit) {
    NavigationBar(containerColor = containerColor, contentColor = UiColors.accent) {
        val entries = listOf(
            Triple(Screen.HOME, "Accueil", Icons.Default.Home),
            Triple(Screen.CATEGORIES, "Catégories", Icons.Default.GridView),
            Triple(Screen.DOWNLOADS, "Téléchargements", Icons.Default.Download),
            Triple(Screen.PROFILE, "Profil", Icons.Default.Person)
        )
        entries.forEach { (destination, label, icon) ->
            NavigationBarItem(
                selected = screen == destination || (destination == Screen.HOME && screen in listOf(Screen.SEARCH, Screen.DETAIL, Screen.PLAYER)),
                onClick = { onNavigate(destination) },
                icon = {
                    if (destination == Screen.DOWNLOADS && activeDownloadCount > 0) {
                        BadgedBox(
                            badge = {
                                Badge(containerColor = Color(0xFFE53935), contentColor = Color.White) {
                                    Text(if (activeDownloadCount > 99) "99+" else activeDownloadCount.toString(), fontSize = 9.sp)
                                }
                            }
                        ) { Icon(icon, contentDescription = label) }
                    } else Icon(icon, contentDescription = label)
                },
                label = { MovieHubText(label, fontSize = 10.sp) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = UiColors.accent, selectedTextColor = UiColors.accent,
                    unselectedIconColor = UiColors.muted, unselectedTextColor = UiColors.muted,
                    indicatorColor = Color(0xFF30240E)
                )
            )
        }
    }
}

@Composable
private fun Header(title: String = "Movie X", onCategories: (() -> Unit)? = null, onSearch: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (title == "Movie X") {
            Image(painterResource(R.drawable.moviehub_logo), contentDescription = "Logo Movie X", modifier = Modifier.size(38.dp), contentScale = ContentScale.Fit)
            Spacer(Modifier.width(10.dp))
        }
        MovieHubText(title, color = UiColors.accent, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (onSearch != null) IconButton(onClick = onSearch) { Icon(Icons.Default.Search, "Recherche", tint = UiColors.text) }
    }
}

@Composable
private fun FilterChips(active: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Tous", "Films", "Séries", "Animes").forEach { label ->
            FilterChip(
                selected = active == label, onClick = { onSelect(label) }, label = { MovieHubText(label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = UiColors.accent, selectedLabelColor = UiColors.background,
                    containerColor = UiColors.panel, labelColor = UiColors.text
                ),
                border = null
            )
        }
    }
}

@Composable
private fun StartIoBannerAd(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    AndroidView(
        modifier = modifier.wrapContentHeight(),
        factory = {
            val preferences = AdPreferences().apply { setAdTag("home_banner") }
            Banner(it, preferences)
        }
    )
}

@Composable
private fun HomeScreen(
    media: List<MediaItem>, loading: Boolean, error: String?, showAds: Boolean, genreRows: List<HomeRow>, unread: Int, onNotifications: () -> Unit,
    onFilterChange: (String) -> Unit,
    onCategories: () -> Unit, onSearch: () -> Unit, onSelect: (MediaItem) -> Unit
) {
    var filter by remember { mutableStateOf("Tous") }
    val featured = media.firstOrNull()
    val remaining = media.drop(1)

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painterResource(R.drawable.moviehub_logo),
                    contentDescription = "Logo Movie X",
                    modifier = Modifier.size(42.dp),
                    contentScale = ContentScale.Fit
                )
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    MovieHubText("MOVIEHUB", color = UiColors.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp)
                    MovieHubText("Ton prochain univers commence ici", color = UiColors.muted, fontSize = 10.sp)
                }
                IconButton(onClick = onNotifications) {
                    Box {
                        Icon(Icons.Default.Notifications, "Notifications", tint = UiColors.text, modifier = Modifier.size(25.dp))
                        if (unread > 0) Box(Modifier.align(Alignment.TopEnd).size(9.dp).clip(RoundedCornerShape(50)).background(UiColors.accent))
                    }
                }
                IconButton(onClick = onSearch) {
                    Icon(Icons.Default.Search, "Rechercher", tint = UiColors.text, modifier = Modifier.size(25.dp))
                }
                IconButton(onClick = onCategories) {
                    Icon(Icons.Default.GridView, "Explorer", tint = UiColors.accent)
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(UiColors.panel)
                    .clickable(onClick = onSearch)
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = UiColors.muted, modifier = Modifier.size(19.dp))
                MovieHubText(
                    "Rechercher un film, une série...",
                    color = UiColors.muted,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                Icon(Icons.Default.ArrowForward, contentDescription = null, tint = UiColors.accent, modifier = Modifier.size(17.dp))
            }
        }
        item {
            MovieHubText(
                "À LA UNE",
                color = UiColors.accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
                modifier = Modifier.padding(start = 18.dp, top = 18.dp, bottom = 8.dp)
            )
        }
        item {
            if (featured != null) {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp)
                        .height(310.dp).clip(RoundedCornerShape(22.dp))
                        .background(UiColors.panel)
                ) {
                    if (!featured.poster.isNullOrBlank()) {
                        AsyncImage(
                            featured.poster,
                            contentDescription = featured.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                0.0f to Color(0x22000000),
                                0.35f to Color(0x44000000),
                                1.0f to Color(0xF5050608)
                            )
                        )
                    )
                    Column(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MovieHubText(
                            "SÉLECTION MOVIEHUB",
                            color = UiColors.accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.8.sp
                        )
                        MovieHubText(
                            featured.title,
                            color = Color.White,
                            fontSize = 27.sp,
                            lineHeight = 31.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        MovieHubText(
                            listOf(featured.type, featured.year).filter { it.isNotBlank() }.joinToString("  •  "),
                            color = Color.White.copy(alpha = .78f),
                            fontSize = 12.sp
                        )
                        MovieHubText(
                            featured.description.ifBlank { "Retrouve ce contenu dans le catalogue Movie X." },
                            color = Color.White.copy(alpha = .78f),
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Button(
                            onClick = { onSelect(featured) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = UiColors.accent,
                                contentColor = Color(0xFF100D07)
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Default.Info, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(7.dp))
                            MovieHubText("Voir les détails", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else if (loading) {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(250.dp)
                        .clip(RoundedCornerShape(22.dp)).background(UiColors.panel),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = UiColors.accent)
                }
            } else {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(220.dp)
                        .clip(RoundedCornerShape(22.dp)).background(UiColors.panel),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        Icon(Icons.Default.Movie, null, tint = UiColors.accent, modifier = Modifier.size(42.dp))
                        Spacer(Modifier.height(12.dp))
                        MovieHubText("Le cinéma, à portée de main.", color = UiColors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        MovieHubText(
                            error ?: "Les nouveautés apparaîtront ici dès leur publication.",
                            color = UiColors.muted, fontSize = 12.sp
                        )
                    }
                }
            }
        }
        if (showAds) {
            item {
                StartIoBannerAd(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp)
                )
            }
        }
        item {
            MovieHubText(
                "EXPLORER LE CATALOGUE",
                color = UiColors.muted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.6.sp,
                modifier = Modifier.padding(start = 18.dp, top = 22.dp, bottom = 8.dp)
            )
        }
        item {
            FilterChips(filter) {
                filter = it
                onFilterChange(it)
            }
        }
        item { SectionTitle("Tendances", "À découvrir") }
        if (loading && media.isEmpty()) {
            item { LinearProgressIndicator(color = UiColors.accent, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) }
        }
        if (error != null && media.isEmpty()) {
            item { EmptyMessage(error) }
        }
        if (media.isNotEmpty()) {
            item {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(13.dp)
                ) {
                    items(media.take(14), key = { it.id }) { item ->
                        Column(
                            Modifier.width(142.dp).clickable { onSelect(item) },
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(
                                Modifier.fillMaxWidth().height(204.dp)
                                    .clip(RoundedCornerShape(14.dp)).background(UiColors.panel)
                            ) {
                                if (!item.poster.isNullOrBlank()) {
                                    AsyncImage(item.poster, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                } else {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.Movie, null, tint = UiColors.accent, modifier = Modifier.size(38.dp))
                                    }
                                }
                                Box(
                                    Modifier.align(Alignment.TopStart).padding(8.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(UiColors.background.copy(alpha = 0.90f)).padding(horizontal = 7.dp, vertical = 4.dp)
                                ) {
                                    MovieHubText(item.type.uppercase(), color = UiColors.accent, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            MovieHubText(item.title, color = UiColors.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                            MovieHubText(item.year.ifBlank { "Découvrir" }, color = UiColors.muted, fontSize = 11.sp)
                        }
                    }
                }
            }
        } else if (!loading && error == null) {
            item { EmptyMessage("Le catalogue apparaîtra ici dès que des contenus seront publiés.") }
        }
        genreRows.forEach { genre ->
            item { SectionTitle(genre.title, "Par genre") }
            item {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(genre.items, key = { it.id }) { entry ->
                        Column(Modifier.width(140.dp).clickable { onSelect(entry) }) {
                            Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(14.dp)).background(UiColors.panel)) {
                                if (!entry.poster.isNullOrBlank()) AsyncImage(entry.poster, entry.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Default.Movie, null, tint = UiColors.accent) }
                            }
                            MovieHubText(entry.title, color = UiColors.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (remaining.isNotEmpty()) {
            item { SectionTitle("À explorer", "Catalogue") }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    remaining.take(6).forEach { item ->
                        MediaPoster(item) { onSelect(item) }
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = onCategories, modifier = Modifier.fillMaxWidth()) {
                MovieHubText("Explorer toutes les catégories", color = UiColors.accent, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Default.ArrowForward, null, tint = UiColors.accent)
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, action: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        MovieHubText(title, color = UiColors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        MovieHubText(action, color = UiColors.accent, fontSize = 12.sp)
    }
}

@Composable
private fun MediaPoster(item: MediaItem, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(UiColors.panel)
            .clickable(onClick = onClick)
            .padding(9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(76.dp, 104.dp).clip(RoundedCornerShape(10.dp))
                .background(UiColors.surfaceAlt)
        ) {
            if (!item.poster.isNullOrBlank()) {
                AsyncImage(item.poster, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Movie, null, tint = UiColors.accent, modifier = Modifier.size(30.dp))
                }
            }
        }
        Column(
            Modifier.weight(1f).padding(start = 13.dp, end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            MovieHubText(item.title, color = UiColors.text, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            MovieHubText(
                listOf(item.type, item.year).filter { it.isNotBlank() }.joinToString("  •  "),
                color = UiColors.accent, fontSize = 11.sp, fontWeight = FontWeight.Medium
            )
            if (item.description.isNotBlank()) {
                MovieHubText(item.description, color = UiColors.muted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            MovieHubText("Voir la fiche", color = UiColors.text.copy(alpha = .75f), fontSize = 10.sp)
        }
        Icon(Icons.Default.ChevronRight, null, tint = UiColors.accent)
    }
}

@Composable
private fun CategoriesScreen(
    active: String,
    genres: List<Genre>,
    media: List<MediaItem>,
    loading: Boolean,
    onFilter: (Genre) -> Unit,
    onClearFilter: () -> Unit,
    onBack: () -> Unit,
    onSelect: (MediaItem) -> Unit
) {
    val typeCategories = listOf(
        Genre("type:MOVIE", "Films"),
        Genre("type:SERIES", "Séries"),
        Genre("type:ANIME", "Animés")
    )
    val allCategories = typeCategories + genres
    val activeName = allCategories.firstOrNull { it.slug == active }?.name ?: active
    var categoryPosters by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    LaunchedEffect(genres) {
        val posters = mutableMapOf<String, String>()
        typeCategories.forEach { category ->
            runCatching {
                MoviesHubApi.contents(type = category.slug.substringAfter("type:"))
                    .firstOrNull { !it.poster.isNullOrBlank() }?.poster
            }.getOrNull()?.let { posters[category.slug] = it }
        }
        genres.forEach { category ->
            runCatching {
                MoviesHubApi.contents(genre = category.slug)
                    .firstOrNull { !it.poster.isNullOrBlank() }?.poster
            }.getOrNull()?.let { posters[category.slug] = it }
        }
        categoryPosters = posters
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            MovieHubText("Explorer", color = UiColors.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Retour", tint = UiColors.text) }
        }
        if (active == "Tous") {
            MovieHubText("Choisis un univers", color = UiColors.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp))
            if (allCategories.isEmpty()) {
                EmptyMessage("Les catégories apparaîtront ici dès qu'elles seront disponibles dans le catalogue.")
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(allCategories.size) { index ->
                        val category = allCategories[index]
                        val poster = categoryPosters[category.slug]
                        Box(
                            Modifier.fillMaxWidth().height(142.dp).clip(RoundedCornerShape(17.dp))
                                .background(UiColors.panel)
                                .clickable { onFilter(category) }
                        ) {
                            if (!poster.isNullOrBlank()) {
                                AsyncImage(
                                    model = poster,
                                    contentDescription = "Image de catégorie",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(UiColors.surfaceAlt, UiColors.panel))))
                            }
                            Box(
                                Modifier.fillMaxSize().background(
                                    Brush.verticalGradient(listOf(Color(0x18000000), Color(0xCC050608)))
                                )
                            )
                            val categoryIcon = when (category.name.lowercase()) {
                                "films", "film" -> Icons.Default.Movie
                                "séries", "series" -> Icons.Default.LiveTv
                                "animés", "animes", "anime" -> Icons.Default.Animation
                                "action" -> Icons.Default.Bolt
                                "aventure" -> Icons.Default.Explore
                                "comédie", "comedie" -> Icons.Default.TheaterComedy
                                "drame" -> Icons.Default.Theaters
                                "horreur" -> Icons.Default.DarkMode
                                "science-fiction", "science fiction" -> Icons.Default.RocketLaunch
                                "fantastique" -> Icons.Default.AutoAwesome
                                "romance" -> Icons.Default.Favorite
                                "historique" -> Icons.Default.History
                                "surnaturel" -> Icons.Default.Visibility
                                else -> Icons.Default.Movie
                            }
                            Column(
                                Modifier.fillMaxSize().padding(13.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Icon(categoryIcon, contentDescription = null, tint = UiColors.accent, modifier = Modifier.size(27.dp))
                                MovieHubText(category.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                        }
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                MovieHubText(activeName, color = UiColors.text, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onClearFilter) { MovieHubText("Toutes", color = UiColors.accent) }
            }
            if (loading) LinearProgressIndicator(color = UiColors.accent, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            if (!loading && media.isEmpty()) EmptyMessage("Aucun résultat pour cette catégorie pour le moment.", showSocialLinks = true)
            LazyColumn(contentPadding = PaddingValues(bottom = 20.dp)) {
                items(media) { item -> MediaPoster(item) { onSelect(item) } }
            }
        }
    }
}

@Composable
private fun SearchScreen(query: String, onQuery: (String) -> Unit, onSelect: (MediaItem) -> Unit) {
    var results by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(query) {
        val term = query.trim()
        results = emptyList()
        error = null
        if (term.length < 2) {
            loading = false
        } else {
            loading = true
            delay(350)
            runCatching { MoviesHubApi.search(term) }
                .onSuccess { results = it }
                .onFailure { error = "La recherche est momentanément indisponible." }
            loading = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        Header("Recherche")
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            placeholder = { MovieHubText("Film, série, anime…", color = UiColors.muted) },
            singleLine = true,
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQuery("") }) {
                        Icon(Icons.Default.Close, "Effacer la recherche", tint = UiColors.muted)
                    }
                } else {
                    Icon(Icons.Default.Search, null, tint = UiColors.accent)
                }
            },
            colors = movieHubTextFieldColors()
        )

        when {
            query.trim().length < 2 -> {
                Column(
                    Modifier.fillMaxWidth().weight(1f).padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.Search, null, tint = UiColors.accent, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(12.dp))
                    MovieHubText("Que veux-tu regarder ?", color = UiColors.text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    MovieHubText("Saisis au moins deux caractères pour rechercher dans le catalogue.", color = UiColors.muted, fontSize = 13.sp)
                }
            }
            loading -> {
                LinearProgressIndicator(color = UiColors.accent, modifier = Modifier.fillMaxWidth().padding(16.dp))
                MovieHubText("Recherche en cours…", color = UiColors.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
            }
            error != null -> {
                EmptyMessage(error!!)
            }
            results.isEmpty() -> {
                EmptyMessage("Aucun résultat pour « ${query.trim()} ». Essaie un autre titre.", showSocialLinks = true)
            }
            else -> {
                MovieHubText(
                    "${results.size} résultat(s)",
                    color = UiColors.accent,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
                LazyColumn(contentPadding = PaddingValues(bottom = 20.dp)) {
                    items(results, key = { it.id }) { item ->
                        MediaPoster(item) { onSelect(item) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailScreen(
    item: MediaItem?,
    loading: Boolean,
    isFavorite: Boolean,
    isFollowed: Boolean, followError: String?, onFollow: () -> Unit,
    onBack: () -> Unit,
    onDownload: (VideoVersion, String) -> Unit,
    onBulkDownload: (MediaItem, SeasonItem, List<EpisodeItem>) -> Unit,
    onOpenDownloads: () -> Unit,
    onPlayEpisode: (VideoVersion, String) -> Unit,
    onFavorite: () -> Unit
) {
    var showDownloadPrompt by remember(item?.id) { mutableStateOf(false) }
    fun queueDownload(version: VideoVersion, title: String) {
        onDownload(version, title)
        showDownloadPrompt = true
    }
    var episodesBySeason by remember(item?.id) { mutableStateOf<Map<String, List<EpisodeItem>>>(emptyMap()) }
    val selectedEpisodeVersions = remember(item?.id) { mutableStateMapOf<String, Pair<VideoVersion, String>>() }
    var episodesLoading by remember(item?.id) { mutableStateOf(false) }
    var episodesError by remember(item?.id) { mutableStateOf<String?>(null) }
    val episodeContext = LocalContext.current
    val episodeProgressPrefs = remember(episodeContext) { episodeContext.getSharedPreferences("moviehub_offline_progress", Context.MODE_PRIVATE) }
    LaunchedEffect(item?.id, item?.seasons) {
        val seasons = item?.seasons.orEmpty()
        episodesBySeason = emptyMap()
        episodesError = null
        if (seasons.isNotEmpty()) {
            episodesLoading = true
            try {
                val loaded = linkedMapOf<String, List<EpisodeItem>>()
                for (season in seasons) loaded[season.id] = MoviesHubApi.seasonEpisodes(season.id)
                episodesBySeason = loaded
            } catch (error: Exception) {
                episodesError = error.message ?: "Impossible de charger les épisodes."
            } finally {
                episodesLoading = false
            }
        } else episodesLoading = false
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(
            Modifier.fillMaxWidth().height(390.dp)
                .background(UiColors.panel)
        ) {
            if (!item?.poster.isNullOrBlank()) {
                AsyncImage(
                    item?.poster,
                    item?.title,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Movie, null, tint = UiColors.accent, modifier = Modifier.size(70.dp))
                }
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.0f to Color(0x55000000),
                        0.45f to Color(0x33000000),
                        1.0f to Color(0xFF050608)
                    )
                )
            )
            IconButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                    .clip(RoundedCornerShape(50)).background(UiColors.background.copy(alpha = 0.78f))
            ) {
                Icon(Icons.Default.ArrowBack, "Retour", tint = Color.White)
            }
            IconButton(
                onClick = onFavorite,
                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                    .clip(RoundedCornerShape(50)).background(Color(0x99090B0F))
            ) {
                Icon(
                    if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = if (isFavorite) "Retirer des favoris" else "Ajouter aux favoris",
                    tint = if (isFavorite) UiColors.accent else Color.White
                )
            }
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                MovieHubText("FICHE DU CONTENU", color = UiColors.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                MovieHubText(item?.title ?: "Détails", color = Color.White, fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold)
                MovieHubText(
                    listOf(item?.type ?: "Film", item?.year ?: "").filter { it.isNotBlank() }.joinToString("  •  "),
                    color = Color.White.copy(alpha = .8f), fontSize = 12.sp
                )
            }
        }
        Column(Modifier.padding(horizontal = 18.dp, vertical = 18.dp)) {
            if (loading) LinearProgressIndicator(color = UiColors.accent, modifier = Modifier.fillMaxWidth())
            if (item != null && item.type.uppercase() in listOf("SERIES", "ANIME")) {
                Button(onClick = onFollow) { MovieHubText(if (isFollowed) "Ne plus suivre" else "Suivre la série") }
                MovieHubText("Recevoir les nouveaux épisodes et saisons", color = UiColors.muted, fontSize = 12.sp)
                followError?.let { MovieHubText(it, color = UiColors.muted, fontSize = 12.sp) }
                Spacer(Modifier.height(12.dp))
            }
            MovieHubText("Synopsis", color = UiColors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            MovieHubText(
                item?.description?.ifBlank { "La description sera affichée à partir des métadonnées du catalogue." }
                    ?: "Les informations du contenu seront chargées depuis Movie X.",
                color = UiColors.muted, fontSize = 13.sp, lineHeight = 20.sp
            )
            Spacer(Modifier.height(22.dp))
            if (!item?.seasons.isNullOrEmpty()) {
                MovieHubText("SAISONS ET ÉPISODES", color = UiColors.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Spacer(Modifier.height(10.dp))
                if (episodesLoading) {
                    LinearProgressIndicator(color = UiColors.accent, modifier = Modifier.fillMaxWidth())
                    MovieHubText("Chargement des épisodes…", color = UiColors.muted, fontSize = 12.sp)
                }
                episodesError?.let { message ->
                    MovieHubText("Épisodes indisponibles : $message", color = UiColors.muted, fontSize = 12.sp)
                }
                item?.seasons.orEmpty().forEach { season ->
                    Spacer(Modifier.height(12.dp))
                    val seasonEpisodes = episodesBySeason[season.id].orEmpty()
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            MovieHubText(season.title?.takeIf { it.isNotBlank() } ?: "Saison ${season.number}", color = UiColors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            MovieHubText("${seasonEpisodes.size} épisode(s) disponible(s)", color = UiColors.muted, fontSize = 11.sp)
                        }
                        Button(
                            onClick = {
                                item?.let { content -> onBulkDownload(content, season, seasonEpisodes) }
                            },
                            enabled = seasonEpisodes.any { it.versions.isNotEmpty() },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = UiColors.accent, contentColor = Color.Black)
                        ) {
                            Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            MovieHubText("Télécharger la saison", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (!episodesLoading && episodesError == null && seasonEpisodes.isEmpty()) {
                        MovieHubText("Aucun épisode publié pour cette saison.", color = UiColors.muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
                    }
                    seasonEpisodes.forEach { episode ->
                        val progressVersion = episode.versions.firstOrNull()
                        val progressKey = progressVersion?.id?.let { "position_${it.hashCode()}" }
                        val savedPosition = progressKey?.let { episodeProgressPrefs.getLong(it, 0L) } ?: 0L
                        val savedDuration = progressKey?.let { episodeProgressPrefs.getLong("${it}_duration", 0L) } ?: 0L
                        val progressFraction = if (savedDuration > 0L) (savedPosition.toFloat() / savedDuration).coerceIn(0f, 1f) else 0f
                        Row(
                            Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(12.dp))
                                .background(UiColors.panel)
                                .clickable(enabled = progressVersion != null) {
                                    onPlayEpisode(progressVersion!!, "${item?.title ?: "Série"} - Saison ${season.number} - Épisode ${episode.number}")
                                }
                                .padding(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            val episodePoster = episode.poster ?: item?.poster
                            if (!episodePoster.isNullOrBlank()) {
                                AsyncImage(
                                    model = episodePoster,
                                    contentDescription = "Couverture épisode ${episode.number}",
                                    modifier = Modifier.width(76.dp).height(108.dp).clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Box(
                                    Modifier.width(76.dp).height(108.dp).clip(RoundedCornerShape(8.dp))
                                        .background(UiColors.surfaceAlt),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Movie, null, tint = UiColors.accent, modifier = Modifier.size(30.dp))
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                MovieHubText("Saison ${season.number} • Épisode ${episode.number}", color = UiColors.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                episode.title?.takeIf { it.isNotBlank() }?.let {
                                    MovieHubText(it, color = UiColors.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 2.dp))
                                }
                                episode.description?.takeIf { it.isNotBlank() }?.let { MovieHubText(it, color = UiColors.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp), maxLines = 3) }
                                episode.durationSeconds?.let { MovieHubText("${it / 60} min", color = UiColors.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp)) }
                                if (progressFraction > 0f && progressFraction < 0.98f) {
                                    Spacer(Modifier.height(5.dp))
                                    Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(4.dp)).background(UiColors.border)) {
                                        Box(Modifier.fillMaxWidth(progressFraction).fillMaxHeight().background(UiColors.accent))
                                    }
                                    MovieHubText("Reprendre • ${(progressFraction * 100).toInt()} %", color = UiColors.accent, fontSize = 10.sp)
                                } else if (progressFraction >= 0.98f) {
                                    MovieHubText("Épisode terminé", color = UiColors.accent, fontSize = 10.sp)
                                }
                                if (episode.versions.isEmpty()) {
                                    MovieHubText("Aucune version vidéo publiée.", color = UiColors.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                                } else episode.versions.forEach { version ->
                                    val selectionKey = version.id
                                    val downloadTitle = "${item?.title ?: "Contenu"} - Saison ${season.number} - Épisode ${episode.number}"
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(
                                            checked = selectedEpisodeVersions.containsKey(selectionKey),
                                            onCheckedChange = { checked ->
                                                if (checked) selectedEpisodeVersions[selectionKey] = version to downloadTitle
                                                else selectedEpisodeVersions.remove(selectionKey)
                                            },
                                            colors = CheckboxDefaults.colors(checkedColor = UiColors.accent)
                                        )
                                        MovieHubText(version.label, color = UiColors.muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                        TextButton(onClick = { onDownload(version, downloadTitle) }) {
                                            Icon(Icons.Default.Download, null)
                                            Spacer(Modifier.width(5.dp))
                                            MovieHubText("Télécharger", color = UiColors.accent)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (selectedEpisodeVersions.isNotEmpty()) {
                    Button(
                        onClick = {
                            selectedEpisodeVersions.values.toList().forEach { (version, title) -> onDownload(version, title) }
                            selectedEpisodeVersions.clear()
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = UiColors.accent, contentColor = Color.Black)
                    ) {
                        Icon(Icons.Default.Download, null)
                        Spacer(Modifier.width(8.dp))
                        MovieHubText("Télécharger la sélection (${selectedEpisodeVersions.size})", fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
            if (!item?.versions.isNullOrEmpty()) {
                MovieHubText("Télécharge une version pour la regarder hors connexion.", color = UiColors.muted, fontSize = 12.sp)
            }
            if (!item?.versions.isNullOrEmpty()) {
                Spacer(Modifier.height(12.dp))
                MovieHubText("TÉLÉCHARGER POUR REGARDER HORS CONNEXION", color = UiColors.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                item?.versions.orEmpty().forEach { version ->
                    OutlinedButton(
                        onClick = { onDownload(version, item?.title ?: "Film MovieHub") },
                        modifier = Modifier.fillMaxWidth().padding(top = 7.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = UiColors.accent)
                    ) {
                        Icon(Icons.Default.Download, null)
                        Spacer(Modifier.width(8.dp))
                        MovieHubText("Télécharger ${version.label}")
                    }
                }
            }
            Spacer(Modifier.height(9.dp))
            MovieHubText(
                "Télécharge une version pour la regarder hors connexion.",
                color = UiColors.muted, fontSize = 11.sp, lineHeight = 16.sp
            )
            Spacer(Modifier.height(22.dp))
        }
    }
    if (showDownloadPrompt) {
        AlertDialog(
            onDismissRequest = { showDownloadPrompt = false },
            title = { Text("Téléchargement ajouté") },
            text = { Text("Tu veux ouvrir ta bibliothèque de téléchargements maintenant ?") },
            confirmButton = {
                TextButton(onClick = {
                    showDownloadPrompt = false
                    onOpenDownloads()
                }) { Text("Voir les téléchargements") }
            },
            dismissButton = {
                TextButton(onClick = { showDownloadPrompt = false }) { Text("Plus tard") }
            }
        )
    }
}

@Composable
private fun BulkEpisodeDownloadScreen(
    selection: BulkDownloadSelection,
    onBack: () -> Unit,
    onDownload: (EpisodeItem, VideoVersion) -> Unit
) {
    val available = selection.episodes.filter { it.versions.isNotEmpty() }.sortedBy { it.number }
    var selectedIds by remember(selection.season.id) { mutableStateOf(available.map { it.id }.toSet()) }
    val selectedCount = available.count { it.id in selectedIds }

    Column(Modifier.fillMaxSize().background(UiColors.background).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Retour", tint = UiColors.text) }
            Column(Modifier.weight(1f)) {
                MovieHubText("Téléchargement groupé", color = UiColors.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                MovieHubText("${selection.content.title} • Saison ${selection.season.number}", color = UiColors.muted, fontSize = 12.sp, maxLines = 1)
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                MovieHubText("Épisodes", color = UiColors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                MovieHubText("${available.size} épisode(s) téléchargeable(s)", color = UiColors.muted, fontSize = 11.sp)
            }
            TextButton(onClick = { selectedIds = if (selectedIds.size == available.size) emptySet() else available.map { it.id }.toSet() }) {
                MovieHubText(if (selectedIds.size == available.size) "Tout retirer" else "Tout sélectionner", color = UiColors.accent, fontSize = 12.sp)
            }
        }
        if (available.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyMessage("Aucun épisode avec une version vidéo disponible.")
            }
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                items(available, key = { it.id }) { episode ->
                    val poster = episode.poster ?: selection.content.poster
                    val version = episode.versions.first()
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(UiColors.panel)
                            .clickable { selectedIds = if (episode.id in selectedIds) selectedIds - episode.id else selectedIds + episode.id }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (!poster.isNullOrBlank()) {
                            AsyncImage(model = poster, contentDescription = "Épisode ${episode.number}",
                                modifier = Modifier.width(88.dp).height(116.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                        } else {
                            Box(Modifier.width(88.dp).height(116.dp).clip(RoundedCornerShape(9.dp)).background(UiColors.surfaceAlt), contentAlignment = Alignment.Center) {
                                MovieHubText("E${episode.number.toString().padStart(2, '0')}", color = UiColors.accent, fontWeight = FontWeight.Bold)
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            MovieHubText("Épisode ${episode.number}", color = UiColors.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            episode.title?.takeIf { it.isNotBlank() }?.let { MovieHubText(it, color = UiColors.muted, fontSize = 12.sp, maxLines = 2) }
                            MovieHubText(version.label, color = UiColors.accent, fontSize = 11.sp)
                            episode.durationSeconds?.let { MovieHubText("${it / 60} min", color = UiColors.muted, fontSize = 10.sp) }
                        }
                        Checkbox(checked = episode.id in selectedIds,
                            onCheckedChange = { checked -> selectedIds = if (checked) selectedIds + episode.id else selectedIds - episode.id },
                            colors = CheckboxDefaults.colors(checkedColor = UiColors.accent))
                    }
                }
            }
        }
        Button(
            onClick = {
                available.filter { it.id in selectedIds }.forEach { episode -> episode.versions.firstOrNull()?.let { onDownload(episode, it) } }
                onBack()
            },
            enabled = selectedCount > 0,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp).height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = UiColors.accent, contentColor = Color.Black)
        ) {
            Icon(Icons.Default.Download, null)
            Spacer(Modifier.width(8.dp))
            MovieHubText("Télécharger $selectedCount épisode(s)", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PlayerScreen(
    item: MediaItem?,
    offlineFilePath: String?,
    offlineTitle: String?,
    streamingUrl: String?,
    progressId: String?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val file = remember(offlineFilePath) { offlineFilePath?.let(::File) }
    val playableFile = remember(file) { file?.takeIf { it.isFile && it.canRead() } }
    val prefs = remember(context) { context.getSharedPreferences("moviehub_offline_progress", Context.MODE_PRIVATE) }
    val key = remember(file, progressId) {
        progressId?.let { "position_${it.hashCode()}" } ?: file?.absolutePath?.hashCode()?.let { "position_$it" }
    }
    var resumeMs by remember(key) { mutableLongStateOf(key?.let { prefs.getLong(it, 0L) } ?: 0L) }
    val videoUri = remember(playableFile, streamingUrl) { streamingUrl ?: playableFile?.toURI()?.toString() }
    val error = when {
        videoUri != null -> null
        offlineFilePath == null -> "Télécharge d’abord cette vidéo ou lance sa lecture pendant le téléchargement."
        playableFile == null -> "Fichier hors connexion introuvable."
        else -> null
    }

    val aspectModes = listOf("Meilleur ajustement", "Ajuster à l’écran", "Remplir", "Étirer", "16:9", "4:3", "Centrer", "Original")
    var aspectMode by remember(videoUri) {
        mutableStateOf(prefs.getString("player_aspect_mode", "Meilleur ajustement") ?: "Meilleur ajustement")
    }
    var speed by remember(videoUri) { mutableFloatStateOf(1f) }
    var timerMinutes by remember(videoUri) { mutableIntStateOf(0) }
    var locked by remember(videoUri) { mutableStateOf(false) }
    var showAspectMenu by remember { mutableStateOf(false) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var showTimerMenu by remember { mutableStateOf(false) }
    var playerView by remember(videoUri) { mutableStateOf<PlayerView?>(null) }

    DisposableEffect(activity) {
        val previousOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        (activity as? MainActivity)?.playerScreenVisible = true
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        onDispose {
            (activity as? MainActivity)?.playerScreenVisible = false
            activity?.requestedOrientation = previousOrientation
        }
    }

    fun saveProgress(position: Long, duration: Long) {
        val progressKey = key ?: return
        prefs.edit()
            .putLong(progressKey, position.coerceAtLeast(0L))
            .putLong("${progressKey}_duration", duration.coerceAtLeast(0L))
            .apply()
        resumeMs = position.coerceAtLeast(0L)
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (videoUri == null) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Default.DownloadForOffline, null, tint = UiColors.accent, modifier = Modifier.size(48.dp))
                MovieHubText(error ?: "Vidéo indisponible", color = Color.White)
                TextButton(onClick = onBack) { Text("Retour", color = UiColors.accent) }
            }
        } else {
            val player = remember(videoUri) {
                ExoPlayer.Builder(context)
                    .setSeekBackIncrementMs(10_000L)
                    .setSeekForwardIncrementMs(10_000L)
                    .build().apply {
                    setMediaItem(PlayerMediaItem.fromUri(videoUri))
                    if (resumeMs > 5_000L) seekTo(resumeMs)
                    prepare()
                    playWhenReady = true
                }
            }

            LaunchedEffect(player, key) {
                while (true) {
                    delay(5_000)
                    saveProgress(player.currentPosition, player.duration)
                }
            }

            LaunchedEffect(player, timerMinutes) {
                if (timerMinutes > 0) {
                    delay(timerMinutes * 60_000L)
                    player.pause()
                    timerMinutes = 0
                }
            }

            LaunchedEffect(playerView, aspectMode) {
                val view = playerView ?: return@LaunchedEffect
                val frame = view.findViewById<androidx.media3.ui.AspectRatioFrameLayout>(
                    androidx.media3.ui.R.id.exo_content_frame
                )
                when (aspectMode) {
                    "Remplir" -> {
                        view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        frame?.setAspectRatio(0f)
                    }
                    "Étirer" -> {
                        view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                        frame?.setAspectRatio(0f)
                    }
                    "16:9" -> {
                        view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                        frame?.setAspectRatio(16f / 9f)
                    }
                    "4:3" -> {
                        view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                        frame?.setAspectRatio(4f / 3f)
                    }
                    else -> {
                        view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                        frame?.setAspectRatio(0f)
                    }
                }
                prefs.edit().putString("player_aspect_mode", aspectMode).apply()
            }

            DisposableEffect(player, lifecycleOwner, key) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_PAUSE -> {
                            saveProgress(player.currentPosition, player.duration)
                            if (activity?.isInPictureInPictureMode != true) player.pause()
                        }
                        Lifecycle.Event.ON_RESUME -> if (player.playbackState != androidx.media3.common.Player.STATE_ENDED) player.play()
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    saveProgress(player.currentPosition, player.duration)
                    player.release()
                }
            }

            AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        playerView = this
                        this.player = player
                        useController = true
                        controllerAutoShow = true
                        resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                update = {
                    it.player = player
                    playerView = it
                },
                modifier = Modifier.fillMaxSize()
            )

            if (!locked) {
                Row(
                    Modifier.align(Alignment.TopEnd).padding(8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xCC090B0F))
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        TextButton(onClick = { showAspectMenu = true }) {
                            Icon(Icons.Default.AspectRatio, null, tint = UiColors.accent)
                            Spacer(Modifier.width(4.dp))
                            Text("Image", color = Color.White)
                        }
                        DropdownMenu(expanded = showAspectMenu, onDismissRequest = { showAspectMenu = false }) {
                            aspectModes.forEach { mode ->
                                DropdownMenuItem(
                                    text = { Text(if (mode == aspectMode) "✓  $mode" else mode) },
                                    onClick = { aspectMode = mode; showAspectMenu = false }
                                )
                            }
                        }
                    }
                    Box {
                        TextButton(onClick = { showSpeedMenu = true }) {
                            Icon(Icons.Default.Speed, null, tint = UiColors.accent)
                            Text("${speed}x", color = Color.White)
                        }
                        DropdownMenu(expanded = showSpeedMenu, onDismissRequest = { showSpeedMenu = false }) {
                            listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f).forEach { value ->
                                DropdownMenuItem(
                                    text = { Text(if (value == speed) "✓  ${value}x" else "${value}x") },
                                    onClick = {
                                        speed = value
                                        player.setPlaybackParameters(androidx.media3.common.PlaybackParameters(value))
                                        showSpeedMenu = false
                                    }
                                )
                            }
                        }
                    }
                    Box {
                        TextButton(onClick = { showTimerMenu = true }) {
                            Icon(Icons.Default.Timer, null, tint = UiColors.accent)
                            Text(if (timerMinutes == 0) "Minuterie" else "$timerMinutes min", color = Color.White)
                        }
                        DropdownMenu(expanded = showTimerMenu, onDismissRequest = { showTimerMenu = false }) {
                            listOf(0, 15, 30, 45, 60, 90).forEach { value ->
                                DropdownMenuItem(
                                    text = { Text(if (value == 0) "Désactivée" else "$value minutes") },
                                    onClick = { timerMinutes = value; showTimerMenu = false }
                                )
                            }
                        }
                    }
                    IconButton(onClick = {
                        locked = true
                        playerView?.hideController()
                    }) {
                        Icon(Icons.Default.LockOpen, "Verrouiller les commandes", tint = UiColors.accent)
                    }
                }
            } else {
                Box(
                    Modifier.fillMaxSize().background(Color(0x22000000)).clickable { locked = false },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xCC090B0F)).padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Lock, null, tint = UiColors.accent)
                        Spacer(Modifier.width(8.dp))
                        Text("Écran verrouillé • toucher pour déverrouiller", color = Color.White)
                    }
                }
            }

            IconButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                    .clip(RoundedCornerShape(50)).background(Color(0x99090B0F))
            ) {
                Icon(Icons.Default.ArrowBack, "Retour", tint = Color.White)
            }
            if (streamingUrl != null) {
                MovieHubText(
                    "Lecture pendant le téléchargement",
                    color = Color.White,
                    fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp)
                        .clip(RoundedCornerShape(8.dp)).background(Color(0x99090B0F)).padding(8.dp)
                )
            }
        }
    }
}
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private data class SeriesDownloadEntry(
    val info: WorkInfo,
    val seriesTitle: String,
    val seasonNumber: Int,
    val episodeNumber: Int
)

private fun WorkInfo.downloadTitle(): String =
    outputData.getString("title") ?: progress.getString("title") ?: tagValue("title:") ?: "Téléchargement Movie X"

private fun formatDownloadBytes(bytes: Long): String {
    val value = bytes.coerceAtLeast(0L)
    val kib = 1024.0
    val mib = kib * 1024.0
    val gib = mib * 1024.0
    return when {
        value >= gib -> String.format(java.util.Locale.FRANCE, "%.1f Go", value / gib)
        value >= mib -> String.format(java.util.Locale.FRANCE, "%.1f Mo", value / mib)
        value >= kib -> String.format(java.util.Locale.FRANCE, "%.0f Ko", value / kib)
        else -> "$value o"
    }
}

private fun WorkInfo.seriesDownloadEntry(): SeriesDownloadEntry? {
    val match = Regex("^(.+?)\\s*-\\s*Saison\\s+(\\d+)\\s*-\\s*Épisode\\s+(\\d+)$", RegexOption.IGNORE_CASE)
        .find(downloadTitle()) ?: return null
    return SeriesDownloadEntry(
        info = this,
        seriesTitle = match.groupValues[1].trim(),
        seasonNumber = match.groupValues[2].toIntOrNull() ?: return null,
        episodeNumber = match.groupValues[3].toIntOrNull() ?: return null
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SeriesDownloadGroup(
    seriesTitle: String,
    seasonNumber: Int,
    episodes: List<SeriesDownloadEntry>,
    expanded: Boolean,
    onToggle: () -> Unit,
    context: Context,
    onPlayOffline: (String, String) -> Unit,
    onPlayStreaming: (String, String) -> Unit,
    onShareOffline: (File, String) -> Unit,
    showHeader: Boolean = true
) {
    val ordered = episodes.sortedBy { it.episodeNumber }
    val completed = ordered.count { it.info.state == WorkInfo.State.SUCCEEDED }
    val firstPoster = ordered.firstNotNullOfOrNull { entry ->
        entry.info.progress.getString("posterUrl") ?: entry.info.tagValue("posterUrl:")
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = UiColors.panel),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp)) {
            if (showHeader) Row(
                Modifier.fillMaxWidth().clickable(onClick = onToggle),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!firstPoster.isNullOrBlank()) {
                    AsyncImage(
                        model = firstPoster,
                        contentDescription = "Affiche de $seriesTitle",
                        modifier = Modifier.width(66.dp).height(92.dp).clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        Modifier.width(66.dp).height(92.dp).clip(RoundedCornerShape(8.dp))
                            .background(UiColors.surfaceAlt),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Default.Movie, null, tint = UiColors.accent, modifier = Modifier.size(28.dp)) }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MovieHubText(seriesTitle, color = UiColors.text, fontWeight = FontWeight.Bold, maxLines = 2)
                    MovieHubText("Saison $seasonNumber", color = UiColors.muted, fontSize = 12.sp)
                    MovieHubText("$completed / ${ordered.size} épisode(s) téléchargé(s)", color = UiColors.accent, fontSize = 11.sp)
                }
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Réduire la saison" else "Afficher les épisodes",
                    tint = UiColors.accent
                )
            }
            if (expanded) {
                if (showHeader) HorizontalDivider(color = UiColors.border, modifier = Modifier.padding(vertical = 10.dp))
                ordered.forEach { entry ->
                    val info = entry.info
                    val title = info.downloadTitle()
                    val label = (info.outputData.getString("versionLabel")
                        ?: info.progress.getString("versionLabel")
                        ?: info.tagValue("versionLabel:"))
                        ?.takeIf { it.isNotBlank() && it != "null" } ?: "Vidéo"
                    val posterUrl = info.progress.getString("posterUrl") ?: info.tagValue("posterUrl:")
                    val percent = info.progress.getInt(
                        "progressPercent",
                        if (info.state == WorkInfo.State.SUCCEEDED) 100 else 0
                    )
                    val downloadedBytes = info.progress.getLong("downloadedBytes", 0L)
                    val totalBytes = info.progress.getLong("totalBytes", 0L)
                    val transferSize = if (totalBytes > 0L) {
                        "${formatDownloadBytes(downloadedBytes)} / ${formatDownloadBytes(totalBytes)}"
                    } else {
                        "${formatDownloadBytes(downloadedBytes)} téléchargés"
                    }
                    val savedFile = info.outputData.getString("filePath")?.let(::File)
                    val isReady = info.state == WorkInfo.State.SUCCEEDED && savedFile?.isFile == true
                    var actionsExpanded by remember(info.id) { mutableStateOf(false) }
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(UiColors.surfaceAlt, UiColors.panel)
                                )
                            )
                            .then(
                                if (isReady) Modifier.combinedClickable(
                                    onClick = { onPlayOffline(savedFile!!.absolutePath, title) },
                                    onLongClick = { actionsExpanded = true }
                                ) else Modifier
                            )
                            .padding(horizontal = 9.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            Modifier.width(66.dp).height(92.dp).clip(RoundedCornerShape(8.dp)).background(UiColors.surfaceAlt),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!posterUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = posterUrl,
                                    contentDescription = "Couverture de l’épisode ${entry.episodeNumber}",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                MovieHubText(
                                    "E${entry.episodeNumber.toString().padStart(2, '0')}",
                                    color = UiColors.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            MovieHubText("Épisode ${entry.episodeNumber}", color = UiColors.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            MovieHubText(label, color = UiColors.muted, fontSize = 10.sp)
                            when (info.state) {
                                WorkInfo.State.RUNNING -> {
                                    MovieHubText("Téléchargement • $percent %", color = UiColors.accent, fontSize = 10.sp)
                                    MovieHubText(transferSize, color = UiColors.muted, fontSize = 10.sp)
                                    LinearProgressIndicator(progress = { percent / 100f }, color = UiColors.accent, trackColor = UiColors.border, modifier = Modifier.fillMaxWidth())
                                }
                                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED ->
                                    MovieHubText("En attente du réseau", color = UiColors.muted, fontSize = 10.sp)
                                WorkInfo.State.SUCCEEDED ->
                                    MovieHubText("✓ Disponible hors connexion", color = UiColors.accent, fontSize = 10.sp)
                                WorkInfo.State.CANCELLED ->
                                    MovieHubText("En pause", color = UiColors.muted, fontSize = 10.sp)
                                WorkInfo.State.FAILED ->
                                    MovieHubText("Échec du téléchargement", color = MaterialTheme.colorScheme.error, fontSize = 10.sp)
                            }
                        }
                        when (info.state) {
                            WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> {
                                val versionId = info.progress.getString("versionId") ?: info.tagValue("versionId:")
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (info.state == WorkInfo.State.RUNNING && versionId != null) {
                                        IconButton(onClick = { onPlayStreaming(versionId, title) }) {
                                            Icon(Icons.Default.PlayArrow, "Regarder maintenant", tint = UiColors.accent)
                                        }
                                    }
                                    IconButton(onClick = { pausePrivateDownload(context, versionId) }) {
                                        Icon(Icons.Default.Pause, "Pause", tint = UiColors.accent)
                                    }
                                }
                            }
                            WorkInfo.State.SUCCEEDED -> {
                                Box {
                                    IconButton(
                                        onClick = { actionsExpanded = true },
                                        enabled = savedFile?.isFile == true
                                    ) { Icon(Icons.Default.MoreVert, "Plus d’options", tint = UiColors.text) }
                                    DropdownMenu(
                                        expanded = actionsExpanded,
                                        onDismissRequest = { actionsExpanded = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Partager") },
                                            leadingIcon = { Icon(Icons.Default.Share, null) },
                                            onClick = {
                                                actionsExpanded = false
                                                savedFile?.let { onShareOffline(it, title) }
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Supprimer") },
                                            leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                                            onClick = {
                                                actionsExpanded = false
                                                savedFile?.delete()
                                                WorkManager.getInstance(context).pruneWork()
                                            }
                                        )
                                    }
                                }
                            }
                            WorkInfo.State.CANCELLED, WorkInfo.State.FAILED -> {
                                val versionId = info.progress.getString("versionId") ?: info.tagValue("versionId:")
                                if (versionId != null) {
                                    IconButton(onClick = {
                                        enqueuePrivateDownload(context, null, VideoVersion(versionId, label, null, null), title, posterUrl, replaceExisting = true)
                                    }) { Icon(Icons.Default.PlayArrow, "Reprendre le téléchargement", tint = UiColors.accent) }
                                }
                            }
                        }
                    }
                    if (entry != ordered.last()) HorizontalDivider(color = UiColors.border)
                }
            }
        }
    }
}

@Composable
private fun SeriesLibraryCard(
    seriesTitle: String,
    episodes: List<SeriesDownloadEntry>,
    onClick: () -> Unit
) {
    val ordered = episodes.sortedWith(compareBy<SeriesDownloadEntry> { it.seasonNumber }.thenBy { it.episodeNumber })
    val downloaded = ordered.count { it.info.state == WorkInfo.State.SUCCEEDED }
    val totalBytes = ordered.sumOf { entry ->
        val path = entry.info.outputData.getString("filePath")
        path?.let { File(it).takeIf { file -> file.isFile }?.length() } ?: 0L
    }
    val sizeLabel = if (totalBytes >= 1024L * 1024L * 1024L) {
        String.format(java.util.Locale.US, "%.1f GB", totalBytes / (1024.0 * 1024.0 * 1024.0))
    } else {
        "${totalBytes / (1024L * 1024L)} MB"
    }
    val poster = ordered.firstNotNullOfOrNull { entry ->
        entry.info.progress.getString("posterUrl") ?: entry.info.tagValue("posterUrl:")
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = UiColors.panel),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            if (!poster.isNullOrBlank()) {
                AsyncImage(
                    model = poster,
                    contentDescription = "Affiche de $seriesTitle",
                    modifier = Modifier.width(104.dp).height(82.dp).clip(RoundedCornerShape(9.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    Modifier.width(104.dp).height(82.dp).clip(RoundedCornerShape(9.dp)).background(UiColors.surfaceAlt),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.LiveTv, null, tint = UiColors.accent, modifier = Modifier.size(30.dp)) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                MovieHubText(seriesTitle, color = UiColors.text, fontWeight = FontWeight.Bold, maxLines = 2)
                MovieHubText(
                    "${ordered.size} épisode(s) • $downloaded terminé(s)",
                    color = UiColors.muted,
                    fontSize = 12.sp
                )
                MovieHubText(sizeLabel, color = UiColors.muted, fontSize = 12.sp)
            }
            Icon(Icons.Default.ChevronRight, null, tint = UiColors.text, modifier = Modifier.size(25.dp))
        }
    }
}

private fun WorkInfo.tagValue(prefix: String): String? = tags.firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.takeIf { it.isNotBlank() }

private fun pausePrivateDownload(context: Context, versionId: String?) {
    if (versionId.isNullOrBlank()) return
    WorkManager.getInstance(context).cancelUniqueWork("moviehub-download-$versionId")
}

private fun completedPrivateDownload(context: Context, versionId: String): File? = runCatching {
    val directory = File(context.filesDir, "downloads")
    val metadata = File(directory, "$versionId.json")
    if (!metadata.isFile) return@runCatching null
    val json = JSONObject(metadata.readText())
    if (!json.optBoolean("completed", false)) return@runCatching null
    val filename = json.optString("filename").takeIf { it.isNotBlank() } ?: return@runCatching null
    val file = File(directory, filename)
    val expectedSize = json.optLong("sizeBytes", 0L)
    file.takeIf { it.isFile && (expectedSize <= 0L || it.length() == expectedSize) }
}.getOrNull()

private fun enqueuePrivateDownload(context: Context, item: MediaItem?, version: VideoVersion, titleOverride: String? = null, posterUrl: String? = item?.poster, replaceExisting: Boolean = false) {
    val title = titleOverride ?: item?.title ?: "Film Movie X"
    if (!replaceExisting && completedPrivateDownload(context, version.id) != null) {
        Toast.makeText(context, "Ce fichier est déjà téléchargé.", Toast.LENGTH_SHORT).show()
        return
    }
    val activity = context.findActivity()
    if (android.os.Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
        activity != null
    ) {
        ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4108)
    }
    val request = OneTimeWorkRequestBuilder<PrivateDownloadWorker>()
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
        .setInputData(
            Data.Builder()
                .putString("versionId", version.id)
                .putString("title", title)
                .putString("versionLabel", version.label)
                .putString("posterUrl", posterUrl)
                .build()
        )
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setExpedited(androidx.work.OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        .addTag(PrivateDownloadWorker.TAG)
        .addTag("versionId:${version.id}")
        .addTag("title:$title")
        .addTag("versionLabel:${version.label}")
        .apply { if (!posterUrl.isNullOrBlank()) addTag("posterUrl:$posterUrl") }
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(
        "moviehub-download-${version.id}",
        if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
        request
    )
}

@Composable
private fun DownloadsScreen(
    importedVideos: List<SharedVideo>,
    transferNotice: String?,
    session: AuthSessionData?,
    onSessionUpdated: (AuthSessionData) -> Unit,
    onLogin: () -> Unit,
    onCloudReceived: () -> Unit,
    onNoticeConsumed: () -> Unit,
    onTransferError: (String) -> Unit,
    onPlayOffline: (String, String) -> Unit,
    onPlayStreaming: (String, String) -> Unit,
    onDeleteImported: (SharedVideo) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val workInfos by WorkManager.getInstance(context).getWorkInfosByTagLiveData(PrivateDownloadWorker.TAG).observeAsState(emptyList())
    var transferMode by remember { mutableStateOf<String?>(null) }
    var localTransferMode by remember { mutableStateOf<String?>(null) }
    var localTransferFile by remember { mutableStateOf<SharedVideo?>(null) }
    var showCloudTransfer by remember { mutableStateOf(false) }
    var expandedSeries by remember { mutableStateOf(setOf<String>()) }
    var selectedSeriesTitle by remember { mutableStateOf<String?>(null) }
    val seriesEntries = workInfos.mapNotNull { it.seriesDownloadEntry() }
    val seriesGroups = seriesEntries.groupBy { it.seriesTitle.lowercase() }.toSortedMap()
    val seriesWorkIds = seriesEntries.map { it.info.id }.toSet()
    val standaloneWorkInfos = workInfos.filterNot { it.id in seriesWorkIds }
    val activeDownloadCount = workInfos.count {
        it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED
    }
    val completedDownloadCount = workInfos.count { it.state == WorkInfo.State.SUCCEEDED }
    val pausedDownloadCount = workInfos.count { it.state == WorkInfo.State.CANCELLED }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        if (selectedSeriesTitle == null) {
            Header("Téléchargements")
            MovieHubText("Ta bibliothèque hors connexion", color = UiColors.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp))
            Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable
                fun DownloadMetric(value: Int, label: String, tint: Color, modifier: Modifier = Modifier) {
                    Card(
                        modifier = modifier,
                        colors = CardDefaults.cardColors(containerColor = UiColors.panel),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            MovieHubText(value.toString(), color = tint, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                            MovieHubText(label, color = UiColors.muted, fontSize = 10.sp, maxLines = 1)
                        }
                    }
                }
                DownloadMetric(activeDownloadCount, "En cours", UiColors.accent, Modifier.weight(1f))
                DownloadMetric(completedDownloadCount, "Terminés", UiColors.text, Modifier.weight(1f))
                DownloadMetric(pausedDownloadCount, "Arrêtés", UiColors.muted, Modifier.weight(1f))
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { selectedSeriesTitle = null }) {
                    Icon(Icons.Default.ArrowBack, "Retour aux téléchargements", tint = UiColors.text)
                }
                MovieHubText(selectedSeriesTitle!!, color = UiColors.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            listOf("Partager", "Recevoir").forEach { action ->
                OutlinedButton(onClick = { if (action == "Recevoir") { localTransferMode = "Recevoir"; transferMode = null } else transferMode = action }, modifier = Modifier.weight(1f), colors = ButtonDefaults.outlinedButtonColors(contentColor = UiColors.accent)) {
                    Icon(if (action == "Partager") Icons.Default.Share else Icons.Default.Download, null)
                    Spacer(Modifier.width(6.dp)); MovieHubText(action)
                }
            }
        }
        OutlinedButton(
            onClick = { showCloudTransfer = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = UiColors.accent)
        ) { Icon(Icons.Default.CloudUpload, null); Spacer(Modifier.width(6.dp)); MovieHubText("Transfert cloud (test)") }
        Spacer(Modifier.height(18.dp))
        transferNotice?.let { notice ->
            Card(colors = CardDefaults.cardColors(containerColor = UiColors.panel), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    MovieHubText(notice, color = UiColors.accent, modifier = Modifier.weight(1f), fontSize = 12.sp)
                    IconButton(onClick = onNoticeConsumed) { Icon(Icons.Default.Close, "Fermer", tint = UiColors.muted) }
                }
            }
        }
        if (workInfos.isEmpty() && importedVideos.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.DownloadForOffline, null, tint = UiColors.accent, modifier = Modifier.size(62.dp))
                    Spacer(Modifier.height(14.dp))
                    MovieHubText("Aucun téléchargement", color = UiColors.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    MovieHubText("Les vidéos enregistrées apparaîtront ici.", color = UiColors.muted, fontSize = 13.sp)
                    MovieHubText("Les fichiers terminés restent dans l’espace privé de Movie X, invisibles dans la galerie publique.", color = UiColors.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (selectedSeriesTitle == null) {
                    seriesGroups.values.forEach { episodes ->
                        val first = episodes.first()
                        item(key = "series-${first.seriesTitle.lowercase()}") {
                            SeriesLibraryCard(
                                seriesTitle = first.seriesTitle,
                                episodes = episodes,
                                onClick = { selectedSeriesTitle = first.seriesTitle }
                            )
                        }
                    }
                } else {
                    val selectedEpisodes = seriesGroups[selectedSeriesTitle!!.lowercase()].orEmpty()
                    selectedEpisodes.groupBy { it.seasonNumber }.toSortedMap().forEach { (seasonNumber, episodes) ->
                        item(key = "season-${selectedSeriesTitle!!.lowercase()}-$seasonNumber") {
                            MovieHubText(
                                "Saison $seasonNumber",
                                color = UiColors.text,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                            )
                            SeriesDownloadGroup(
                                seriesTitle = selectedSeriesTitle!!,
                                seasonNumber = seasonNumber,
                                episodes = episodes,
                                expanded = true,
                                onToggle = {},
                                context = context,
                                onPlayOffline = onPlayOffline,
                                onPlayStreaming = onPlayStreaming,
                                onShareOffline = { file, title ->
                                    localTransferFile = SharedVideo(file, title)
                                    localTransferMode = "Partager"
                                },
                                showHeader = false
                            )
                        }
                    }
                }
                items(importedVideos, key = { "shared-${it.file.absolutePath}" }) { video ->
                    Card(colors = CardDefaults.cardColors(containerColor = UiColors.panel), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            MovieHubText(video.title, color = UiColors.text, fontWeight = FontWeight.Bold)
                            MovieHubText("Reçu depuis un autre appareil • stocké en privé", color = UiColors.muted, fontSize = 11.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onPlayOffline(video.file.absolutePath, video.title) },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = UiColors.accent)
                                ) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(5.dp)); MovieHubText("Lire") }
                                OutlinedButton(
                                    onClick = { localTransferFile = video; localTransferMode = "Partager" },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = UiColors.accent)
                                ) { Icon(Icons.Default.Share, null); Spacer(Modifier.width(5.dp)); MovieHubText("Partager") }
                                IconButton(onClick = { onDeleteImported(video) }) {
                                    Icon(Icons.Default.DeleteOutline, "Supprimer", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
                items(standaloneWorkInfos, key = { it.id }) { info ->
                    val title = info.outputData.getString("title") ?: info.progress.getString("title") ?: info.tagValue("title:") ?: "Téléchargement Movie X"
                    val label = info.outputData.getString("versionLabel") ?: info.progress.getString("versionLabel") ?: info.tagValue("versionLabel:") ?: "Vidéo"
                    val percent = info.progress.getInt("progressPercent", if (info.state == WorkInfo.State.SUCCEEDED) 100 else 0)
                    val downloadedBytes = info.progress.getLong("downloadedBytes", 0L)
                    val totalBytes = info.progress.getLong("totalBytes", 0L)
                    val transferSize = if (totalBytes > 0L) {
                        "${formatDownloadBytes(downloadedBytes)} / ${formatDownloadBytes(totalBytes)}"
                    } else {
                        "${formatDownloadBytes(downloadedBytes)} téléchargés"
                    }
                    val posterUrl = info.progress.getString("posterUrl") ?: info.tagValue("posterUrl:")
                    Card(colors = CardDefaults.cardColors(containerColor = UiColors.panel), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (!posterUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = posterUrl,
                                        contentDescription = title,
                                        modifier = Modifier.width(88.dp).height(124.dp).clip(RoundedCornerShape(10.dp)),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Box(Modifier.width(88.dp).height(124.dp).clip(RoundedCornerShape(10.dp)).background(UiColors.surfaceAlt), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.Movie, null, tint = UiColors.accent, modifier = Modifier.size(30.dp))
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    MovieHubText(title, color = UiColors.text, fontWeight = FontWeight.Bold, maxLines = 2)
                                    MovieHubText(label, color = UiColors.muted, fontSize = 12.sp)
                                    if (info.state == WorkInfo.State.RUNNING || info.state == WorkInfo.State.ENQUEUED || info.state == WorkInfo.State.BLOCKED) {
                                        MovieHubText(if (info.state == WorkInfo.State.RUNNING) "Téléchargement en cours" else "En attente du réseau", color = UiColors.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                        MovieHubText("$percent %", color = UiColors.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                        MovieHubText(transferSize, color = UiColors.muted, fontSize = 11.sp)
                                    } else if (info.state == WorkInfo.State.CANCELLED) {
                                        MovieHubText("En pause • $percent % conservés", color = UiColors.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            when (info.state) {
                                WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> {
                                    LinearProgressIndicator(progress = { percent / 100f }, color = UiColors.accent, trackColor = UiColors.border, modifier = Modifier.fillMaxWidth())
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        MovieHubText(if (info.state == WorkInfo.State.RUNNING) "Progression" else "En attente du réseau…", color = UiColors.muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                        val versionId = info.progress.getString("versionId") ?: info.tagValue("versionId:")
                                        if (info.state == WorkInfo.State.RUNNING && versionId != null) {
                                            TextButton(onClick = { onPlayStreaming(versionId, title) }) {
                                                Icon(Icons.Default.PlayArrow, null, tint = UiColors.accent)
                                                MovieHubText("Regarder", color = UiColors.accent)
                                            }
                                        }
                                        TextButton(onClick = { pausePrivateDownload(context, versionId) }) { Icon(Icons.Default.Pause, null, tint = UiColors.accent); Spacer(Modifier.width(4.dp)); MovieHubText("Pause", color = UiColors.accent) }
                                    }
                                }
                                WorkInfo.State.SUCCEEDED -> {
                                    MovieHubText("Téléchargement terminé • enregistré en privé", color = UiColors.accent, fontSize = 12.sp)
                                    val filePath = info.outputData.getString("filePath")
                                    val savedFile = filePath?.let { File(it) }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { if (savedFile?.isFile == true) onPlayOffline(savedFile.absolutePath, title) },
                                            enabled = savedFile?.isFile == true,
                                            modifier = Modifier.weight(1f),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = UiColors.accent)
                                        ) {
                                            Icon(Icons.Default.PlayArrow, null)
                                            Spacer(Modifier.width(5.dp))
                                            MovieHubText("Lire hors connexion")
                                        }
                                        OutlinedButton(
                                            onClick = { savedFile?.let { file -> localTransferFile = SharedVideo(file, title); localTransferMode = "Partager" } },
                                            modifier = Modifier.weight(1f),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = UiColors.accent)
                                        ) {
                                            Icon(Icons.Default.Share, null)
                                            Spacer(Modifier.width(5.dp))
                                            MovieHubText("Partager")
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    savedFile?.delete()
                                                    info.progress.getString("versionId")?.let { File(context.filesDir, "downloads/$it.json").delete() }
                                                    info.tags.firstOrNull { it.startsWith("versionId:") }?.removePrefix("versionId:")?.let { File(context.filesDir, "downloads/$it.json").delete() }
                                                    WorkManager.getInstance(context).pruneWork()
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                                        ) {
                                            Icon(Icons.Default.DeleteOutline, null)
                                            Spacer(Modifier.width(5.dp))
                                            MovieHubText("Supprimer")
                                        }
                                    }
                                }
                                WorkInfo.State.CANCELLED -> {
                                    MovieHubText("En pause — " + percent.coerceIn(0, 99) + " % conservés", color = UiColors.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    if (percent > 0) LinearProgressIndicator(progress = { percent.coerceIn(0, 99) / 100f }, color = UiColors.accent, trackColor = UiColors.border, modifier = Modifier.fillMaxWidth())
                                    val versionId = info.progress.getString("versionId") ?: info.tagValue("versionId:")
                                    if (versionId != null) {
                                        Button(onClick = { enqueuePrivateDownload(context, null, VideoVersion(versionId, label, null, null), title, posterUrl, replaceExisting = true) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = UiColors.accent, contentColor = UiColors.background)) {
                                            Icon(Icons.Default.PlayArrow, null)
                                            Spacer(Modifier.width(7.dp))
                                            MovieHubText("Reprendre le téléchargement", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                WorkInfo.State.FAILED -> {
                                    MovieHubText(info.outputData.getString("error") ?: "Échec du téléchargement", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                                    val versionId = info.progress.getString("versionId") ?: info.tagValue("versionId:")
                                    if (versionId != null) {
                                        TextButton(onClick = { enqueuePrivateDownload(context, null, VideoVersion(versionId, label, null, null), title, posterUrl, replaceExisting = true) }) {
                                            MovieHubText("Réessayer", color = UiColors.accent)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (transferMode != null) {
            Card(colors = CardDefaults.cardColors(containerColor = UiColors.panel), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    MovieHubText(if (transferMode == "Partager") "Envoyer un téléchargement" else "Recevoir un fichier", color = UiColors.text, fontWeight = FontWeight.Bold)
                    MovieHubText(
                        "Choisis une vidéo dans ta bibliothèque puis appuie sur Partager pour afficher un QR code. Les deux téléphones doivent être sur le même réseau Wi-Fi.",
                        color = UiColors.muted, fontSize = 12.sp
                    )
                    TextButton(onClick = { transferMode = null }) { MovieHubText("Fermer", color = UiColors.accent) }
                }
            }
        }
        if (localTransferMode != null) {
            LocalTransferDialog(
                mode = localTransferMode!!,
                file = localTransferFile,
                onReceived = { onCloudReceived() },
                onDismiss = { localTransferMode = null; localTransferFile = null }
            )
        }
        if (showCloudTransfer) {
            CloudTransferDialog(
                session = session,
                onSessionUpdated = onSessionUpdated,
                onLogin = onLogin,
                onReceived = onCloudReceived,
                onError = onTransferError,
                onDismiss = { showCloudTransfer = false },
            )
        }
    }
}

@Composable
private fun ShareScreen() {
    var mode by remember { mutableStateOf("Envoyer") }
    Column(Modifier.fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Header("Partage")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Envoyer", "Recevoir").forEach { option ->
                FilterChip(selected = mode == option, onClick = { mode = option }, label = { MovieHubText(option) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = UiColors.accent, selectedLabelColor = UiColors.background, labelColor = UiColors.text),
                    border = null)
            }
        }
        Spacer(Modifier.height(35.dp))
        Icon(Icons.Default.Devices, null, tint = UiColors.accent, modifier = Modifier.size(72.dp))
        Spacer(Modifier.height(18.dp))
        MovieHubText(if (mode == "Envoyer") "Partager tes fichiers" else "Recevoir des fichiers", color = UiColors.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        MovieHubText("Transfert local entre appareils, sans passer par le stockage cloud.", color = UiColors.muted, fontSize = 13.sp)
        Spacer(Modifier.height(24.dp))
        Button(onClick = {}, colors = ButtonDefaults.buttonColors(containerColor = UiColors.accent, contentColor = UiColors.background)) {
            MovieHubText(if (mode == "Envoyer") "Choisir un fichier" else "Rechercher un appareil")
        }
        MovieHubText("Le transfert Wi-Fi direct et l’appairage QR seront implémentés dans une étape dédiée.", color = UiColors.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 22.dp))
    }
}

private fun Boolean?.orFalse(): Boolean = this ?: false

private data class ProfileDeviceOption(val id: String, val name: String, val platform: String, val current: Boolean)

@Composable
private fun ProfileScreen(session: AuthSessionData?, onSessionUpdated: (AuthSessionData) -> Unit, onLogin: () -> Unit, onFavorites: () -> Unit, onHistory: () -> Unit, onLogout: () -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var uid by remember { mutableStateOf<String?>(null) }
    var uidError by remember { mutableStateOf<String?>(null) }
    var uidReload by remember { mutableIntStateOf(0) }
    var deviceDialog by remember { mutableStateOf(false) }
    var deviceBusy by remember { mutableStateOf(false) }
    var deviceOptions by remember { mutableStateOf<List<ProfileDeviceOption>>(emptyList()) }
    var deviceSelectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var deviceMax by remember { mutableIntStateOf(1) }
    var hasSubscription by remember { mutableStateOf(false) }
    var deviceMessage by remember { mutableStateOf<String?>(null) }
    var profileInfoDialog by remember { mutableStateOf<String?>(null) }
    var purchaseDialog by remember { mutableStateOf(false) }
    var purchasePlan by remember { mutableStateOf("BASIC") }
    var paymentMethod by remember { mutableStateOf("moncash") }
    var recipientUid by remember { mutableStateOf("") }
    var purchaseBusy by remember { mutableStateOf(false) }
    var purchaseMessage by remember { mutableStateOf<String?>(null) }
    var purchaseReference by remember { mutableStateOf<String?>(null) }
    var purchaseUrl by remember { mutableStateOf<String?>(null) }
    var purchaseForGift by remember { mutableStateOf(false) }
    var exchangeRates by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    LaunchedEffect(purchaseDialog) {
        if (purchaseDialog) {
            exchangeRates = withContext(Dispatchers.IO) {
                runCatching {
                    val connection = (URL("https://open.er-api.com/v6/latest/HTG").openConnection() as HttpURLConnection).apply {
                        connectTimeout = 7000
                        readTimeout = 7000
                        requestMethod = "GET"
                    }
                    try {
                        val raw = connection.inputStream.bufferedReader().use { it.readText() }
                        val root = JSONObject(raw)
                        check(root.optString("result") == "success")
                        val rates = root.getJSONObject("rates")
                        val usd = rates.optDouble("USD", 0.0)
                        val eur = rates.optDouble("EUR", 0.0)
                        if (usd > 0.0 && eur > 0.0) usd to eur else null
                    } finally { connection.disconnect() }
                }.getOrNull()
            }
        }
    }
    val scope = rememberCoroutineScope()
    LaunchedEffect(session?.user?.id, uidReload) {
        uid = null
        uidError = null
        val current = session ?: return@LaunchedEffect
        runCatching {
            val (updated, raw) = MoviesHubApi.authorizedGet("/me/uid", current)
            onSessionUpdated(updated)
            JSONObject(raw).optString("uid").trim().takeIf { it.isNotBlank() && it != "null" }
                ?: error("Le serveur n’a pas renvoyé l’identifiant du compte.")
        }.onSuccess { uid = it }
            .onFailure { uidError = it.message ?: "Identifiant indisponible." }
    }
    LaunchedEffect(session?.user?.id) {
        val current = session ?: run {
            hasSubscription = false
            deviceMax = 1
            return@LaunchedEffect
        }
        runCatching {
            val (updated, raw) = MoviesHubApi.authorizedGet("/me/subscription", current)
            onSessionUpdated(updated)
            JSONObject(raw).optJSONObject("subscription")
        }.onSuccess { subscription ->
            hasSubscription = subscription != null
            deviceMax = subscription?.optInt("maxDevices", 1) ?: 1
        }
    }
    Column(
        Modifier.fillMaxSize().background(Color(0xFF090A0E))
            .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                MovieHubText("MOVIESHUB", color = Color(0xFFD2B477), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                MovieHubText("Mon profil", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold)
            }
            IconButton(onClick = onSettings) {
                Icon(Icons.Default.Settings, contentDescription = "Paramètres", tint = Color(0xFFD2B477))
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFF171920),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF34343D))
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val photoUrl = FirebaseAuth.getInstance().currentUser?.photoUrl?.toString()
                if (!photoUrl.isNullOrBlank()) {
                    AsyncImage(model = photoUrl, contentDescription = "Photo de profil", contentScale = ContentScale.Crop,
                        modifier = Modifier.size(86.dp).clip(RoundedCornerShape(50)))
                } else {
                    Box(Modifier.size(86.dp).clip(RoundedCornerShape(50)).background(Color(0xFF29251D)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.AccountCircle, null, tint = Color(0xFFD2B477), modifier = Modifier.size(66.dp))
                    }
                }
                MovieHubText(session?.user?.displayName ?: "Bienvenue sur MoviesHub", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                MovieHubText(session?.user?.email ?: "Connecte-toi pour retrouver tes contenus.", color = Color(0xFFAAAAB3), fontSize = 12.sp)
                if (session == null) {
                    Button(onClick = onLogin, modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD2B477), contentColor = Color(0xFF17140E)),
                        shape = RoundedCornerShape(12.dp)) {
                        MovieHubText("Se connecter / Créer un compte", color = Color(0xFF17140E), fontWeight = FontWeight.Bold)
                    }
                } else {
                    Surface(shape = RoundedCornerShape(30.dp), color = if (hasSubscription) Color(0xFF3A3324) else Color(0xFF25262D)) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(if (hasSubscription) Icons.Default.Verified else Icons.Default.PersonOutline, null,
                                tint = if (hasSubscription) Color(0xFFE0C58B) else Color(0xFFAAAAB3), modifier = Modifier.size(15.dp))
                            MovieHubText(if (hasSubscription) "MEMBRE PREMIUM" else "COMPTE STANDARD",
                                color = if (hasSubscription) Color(0xFFE0C58B) else Color(0xFFCACAD0), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
                        }
                    }
                }
            }
        }
        if (session != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF15161C),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF30313A))
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Fingerprint, null, tint = Color(0xFFD2B477))
                        Spacer(Modifier.width(9.dp))
                        MovieHubText("IDENTIFIANT MOVIESHUB", color = Color(0xFFD2B477), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { uid?.let { clipboard.setText(AnnotatedString(it)) } }, enabled = uid != null, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copier l'UID", tint = if (uid != null) Color(0xFFD2B477) else Color(0xFF666872), modifier = Modifier.size(17.dp))
                        }
                    }
                    MovieHubText(uid ?: if (uidError == null) "Chargement…" else "Identifiant indisponible",
                        color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    if (uidError != null) TextButton(onClick = { uidReload++ }, contentPadding = PaddingValues(0.dp)) {
                        MovieHubText("Réessayer", color = Color(0xFFE0C58B), fontSize = 11.sp)
                    }
                    MovieHubText("Utilise cet UID pour recevoir un cadeau Premium.", color = Color(0xFFAAAAB3), fontSize = 11.sp)
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth().clickable {
                    if (purchaseMessage?.contains("activé", true) == true) {
                        purchaseReference = null
                        purchaseUrl = null
                        purchaseMessage = null
                    } else if (purchaseReference == null) purchaseMessage = null
                    purchaseDialog = true
                },
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF211E18),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF75613B))
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)).background(Color(0xFF39301F)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.WorkspacePremium, null, tint = Color(0xFFE0C58B), modifier = Modifier.size(25.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        MovieHubText("MOVIESHUB PREMIUM", color = Color(0xFFE0C58B), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        MovieHubText(if (hasSubscription) "Gérer ou offrir un abonnement" else "Découvre les forfaits et avantages", color = Color(0xFFC4C0B8), fontSize = 11.sp)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = Color(0xFFE0C58B))
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable {
                    deviceDialog = true
                    deviceBusy = true
                    deviceMessage = null
                    scope.launch {
                        runCatching { MoviesHubApi.authorizedGet("/me/subscription", session) }
                            .onSuccess { (updated, raw) ->
                                onSessionUpdated(updated)
                                val root = JSONObject(raw)
                                val subscription = root.optJSONObject("subscription")
                                hasSubscription = subscription != null
                                deviceMax = subscription?.optInt("maxDevices", 1) ?: 1
                                val array = root.optJSONArray("devices")
                                val options = mutableListOf<ProfileDeviceOption>()
                                val selected = mutableSetOf<String>()
                                if (array != null) for (i in 0 until array.length()) {
                                    val item = array.optJSONObject(i) ?: continue
                                    val id = item.optString("id")
                                    options += ProfileDeviceOption(id, item.optString("deviceName").takeIf { it.isNotBlank() && it != "null" } ?: "Appareil", item.optString("platform"), item.optBoolean("current"))
                                    if (item.optBoolean("selected")) selected += id
                                }
                                deviceOptions = options
                                deviceSelectedIds = selected
                            }
                            .onFailure { deviceMessage = "Impossible de charger les appareils." }
                        deviceBusy = false
                    }
                },
                shape = RoundedCornerShape(16.dp), color = Color(0xFF15161C),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF30313A))
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Devices, null, tint = Color(0xFFD2B477))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        MovieHubText("Gestion des appareils", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        MovieHubText(if (hasSubscription) "Appareils sélectionnés : limite de $deviceMax" else "Consulter les appareils associés au compte", color = Color(0xFFAAAAB3), fontSize = 10.sp)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = Color(0xFFAAAAB3))
                }
            }
        }
        MovieHubText("MA BIBLIOTHÈQUE", color = Color(0xFFD2B477), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
        listOf(
            Triple("Mes favoris", Icons.Default.FavoriteBorder, onFavorites),
            Triple("Historique de visionnage", Icons.Default.History, onHistory),
            Triple("Paramètres", Icons.Default.Settings, onSettings)
        ).forEach { (label, icon, action) ->
            Surface(modifier = Modifier.fillMaxWidth().clickable(onClick = action), shape = RoundedCornerShape(14.dp), color = Color(0xFF15161C)) {
                Row(Modifier.padding(horizontal = 15.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = Color(0xFFD2B477), modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    MovieHubText(label, color = Color.White, modifier = Modifier.weight(1f), fontSize = 13.sp)
                    Icon(Icons.Default.ChevronRight, null, tint = Color(0xFF85858E))
                }
            }
        }
        MovieHubText("INFORMATIONS", color = Color(0xFFD2B477), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
        listOf("Aide & support", "À propos").forEach { label ->
            Row(Modifier.fillMaxWidth().clickable { profileInfoDialog = label }.padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (label == "Aide & support") Icons.Default.HelpOutline else Icons.Default.Info, null, tint = Color(0xFFD2B477))
                Spacer(Modifier.width(12.dp))
                MovieHubText(label, color = Color.White, modifier = Modifier.weight(1f), fontSize = 13.sp)
                Icon(Icons.Default.ChevronRight, null, tint = Color(0xFF85858E))
            }
            HorizontalDivider(color = Color(0xFF30313A))
        }
        SocialLinksSection()
        if (session != null) {
            OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFD2B477)),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF625338)),
                shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Default.Logout, null)
                Spacer(Modifier.width(8.dp))
                MovieHubText("Se déconnecter", color = Color(0xFFD2B477))
            }
        }
        Spacer(Modifier.height(20.dp))
    }
    if (purchaseDialog) {
        Dialog(
            onDismissRequest = { if (!purchaseBusy) purchaseDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            BoxWithConstraints(
                Modifier.fillMaxSize().background(Color(0xB8000000)).padding(horizontal = 10.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight * 0.96f),
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xFF101116),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF34343C))
                ) {
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                MovieHubText("MOVIESHUB", color = Color(0xFFD5B978), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                                MovieHubText("PREMIUM", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            IconButton(onClick = { if (!purchaseBusy) purchaseDialog = false }) {
                                Icon(Icons.Default.Close, contentDescription = "Fermer", tint = Color.White)
                            }
                        }
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                                .background(Brush.linearGradient(listOf(Color(0xFF29251C), Color(0xFF17181E))))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MovieHubText("TON DIVERTISSEMENT. SANS LIMITES.", color = Color(0xFFE5CD98), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                            MovieHubText("Choisis ton expérience.", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                            MovieHubText("Profite de fonctionnalités Premium avec 100 Gdes de réduction sur chaque forfait.", color = Color(0xFFC2C0C5), fontSize = 12.sp)
                        }
                        MovieHubText("FORFAITS · 30 JOURS", color = Color(0xFFC5A96F), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                        listOf(
                            Triple("BASIC", "Basic", 500),
                            Triple("INTERMEDIATE", "Intermédiaire", 850),
                            Triple("ULTRA", "Ultra", 1000)
                        ).forEach { (code, name, price) ->
                            val selected = purchasePlan == code
                            val oldPrice = price + 100
                            val usd = exchangeRates?.first
                            val eur = exchangeRates?.second
                            val features = when (code) {
                                "BASIC" -> listOf("Publicités supprimées", "1 appareil autorisé")
                                "INTERMEDIATE" -> listOf("Tous les avantages Basic", "Téléchargements simultanés", "1 appareil autorisé")
                                else -> listOf("Tous les avantages Intermediate", "Jusqu’à 2 appareils sélectionnés")
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).clickable { purchasePlan = code },
                                shape = RoundedCornerShape(17.dp),
                                color = if (selected) Color(0xFF24221D) else Color(0xFF191A20),
                                border = androidx.compose.foundation.BorderStroke(
                                    if (selected) 1.7.dp else 1.dp,
                                    if (selected) Color(0xFFD0B477) else Color(0xFF383941)
                                )
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            MovieHubText(name.uppercase(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                            MovieHubText("30 jours", color = Color(0xFFAAAAB3), fontSize = 10.sp)
                                        }
                                        Surface(shape = RoundedCornerShape(20.dp), color = Color(0xFF473B25)) {
                                            MovieHubText("−100 Gdes", color = Color(0xFFE8CE96), fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                                        }
                                        RadioButton(selected = selected, onClick = { purchasePlan = code }, colors = RadioButtonDefaults.colors(selectedColor = Color(0xFFD0B477)))
                                    }
                                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                        MovieHubText(
                                            String.format(java.util.Locale.US, "%,d Gdes", oldPrice).replace(',', ' '),
                                            color = Color(0xFF92929B), fontSize = 11.sp,
                                            modifier = Modifier.padding(bottom = 4.dp)
                                        )
                                        MovieHubText(
                                            String.format(java.util.Locale.US, "%,d Gdes", price).replace(',', ' '),
                                            color = Color(0xFFF0D7A0), fontSize = 23.sp, fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                    if (usd != null && eur != null) {
                                        MovieHubText(
                                            String.format(java.util.Locale.US, "$%.2f  ·  %.2f €", price * usd, price * eur),
                                            color = Color(0xFFD1D0D5), fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                                        )
                                    } else {
                                        MovieHubText("Conversion USD / EUR momentanément indisponible", color = Color(0xFF92929B), fontSize = 10.sp)
                                    }
                                    HorizontalDivider(color = Color(0xFF3A3940))
                                    features.forEach { feature ->
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.CheckCircle, null, tint = Color(0xFFD0B477), modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(7.dp))
                                            MovieHubText(feature, color = Color(0xFFD6D5DA), fontSize = 11.sp)
                                        }
                                    }
                                    if (selected) MovieHubText("SÉLECTIONNÉ", color = Color(0xFFE2C78E), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }
                        MovieHubText(
                            if (exchangeRates != null) "Équivalents calculés avec un taux de change en ligne. Le montant débité reste celui en gourdes affiché par le prestataire."
                            else "Les conversions en devises seront affichées dès que le taux de change sera disponible. Le tarif officiel reste en gourdes.",
                            color = Color(0xFF9999A2), fontSize = 10.sp
                        )
                        HorizontalDivider(color = Color(0xFF393A42))
                        MovieHubText("MÉTHODE DE PAIEMENT", color = Color(0xFFC5A96F), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        listOf("moncash" to "MonCash", "natcash" to "NatCash", "card" to "Visa / Mastercard").forEach { (code, label) ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(if (paymentMethod == code) Color(0xFF24221D) else Color.Transparent)
                                    .clickable { paymentMethod = code }.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = paymentMethod == code, onClick = { paymentMethod = code }, colors = RadioButtonDefaults.colors(selectedColor = Color(0xFFD0B477)))
                                MovieHubText(label, color = Color.White, fontSize = 13.sp)
                            }
                        }
                        HorizontalDivider(color = Color(0xFF393A42))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = purchaseForGift, onCheckedChange = { purchaseForGift = it }, colors = CheckboxDefaults.colors(checkedColor = Color(0xFFD0B477)))
                            MovieHubText("Offrir cet abonnement", color = Color.White, fontSize = 13.sp)
                        }
                        if (purchaseForGift) {
                            OutlinedTextField(
                                value = recipientUid,
                                onValueChange = { recipientUid = it.trim() },
                                label = { Text("UID du bénéficiaire") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                colors = movieHubTextFieldColors()
                            )
                        }
                        if (purchaseReference != null) MovieHubText("Référence : " + purchaseReference, color = Color(0xFFE2C78E), fontSize = 11.sp)
                        if (purchaseMessage != null) {
                            MovieHubText(
                                purchaseMessage!!,
                                color = if (purchaseMessage!!.contains("activé", true)) Color(0xFFD0B477) else MaterialTheme.colorScheme.error,
                                fontSize = 12.sp
                            )
                        }
                        if (purchaseBusy) LinearProgressIndicator(color = Color(0xFFD0B477), modifier = Modifier.fillMaxWidth())
                        MovieHubText("Activation uniquement après confirmation du paiement par Tranzak.", color = Color(0xFF9999A2), fontSize = 10.sp)
                        Button(
                            enabled = !purchaseBusy && purchaseReference == null,
                            onClick = {
                                val current = session ?: return@Button
                                purchaseBusy = true
                                purchaseMessage = null
                                scope.launch {
                                    runCatching {
                                        val body = JSONObject().put("plan", purchasePlan).put("paymentMethod", paymentMethod)
                                        if (purchaseForGift) {
                                            if (recipientUid.isBlank()) error("Saisis l’UID du bénéficiaire.")
                                            body.put("recipientUid", recipientUid)
                                        }
                                        val (updated, raw) = MoviesHubApi.authorizedPost("/me/subscription/purchases", current, body)
                                        onSessionUpdated(updated)
                                        val response = JSONObject(raw)
                                        val url = response.optString("paymentUrl").takeIf { it.startsWith("https://") }
                                            ?: error("Tranzak n’a pas fourni de lien de paiement sécurisé.")
                                        val reference = response.optString("reference").takeIf { it.isNotBlank() }
                                            ?: error("Référence de paiement manquante.")
                                        purchaseReference = reference
                                        purchaseUrl = url
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    }.onFailure { purchaseMessage = it.message ?: "Impossible de démarrer le paiement." }
                                    purchaseBusy = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD0B477), contentColor = Color(0xFF17140E)),
                            shape = RoundedCornerShape(13.dp)
                        ) {
                            MovieHubText("Continuer vers le paiement", color = Color(0xFF17140E), fontWeight = FontWeight.Bold)
                        }
                        if (purchaseUrl != null) {
                            TextButton(
                                enabled = !purchaseBusy,
                                onClick = {
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(purchaseUrl))) }
                                        .onFailure { purchaseMessage = "Impossible d’ouvrir le lien de paiement." }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { MovieHubText("Rouvrir la page de paiement", color = Color(0xFFE2C78E), fontSize = 12.sp) }
                        }
                        TextButton(
                            enabled = !purchaseBusy && purchaseReference != null,
                            onClick = {
                                val current = session ?: return@TextButton
                                val reference = purchaseReference ?: return@TextButton
                                purchaseBusy = true
                                purchaseMessage = null
                                scope.launch {
                                    runCatching {
                                        val (updated, raw) = MoviesHubApi.authorizedGet("/me/subscription/purchases/" + Uri.encode(reference), current)
                                        onSessionUpdated(updated)
                                        JSONObject(raw).optString("status").uppercase()
                                    }.onSuccess { status ->
                                        when (status) {
                                            "SUCCEEDED" -> {
                                                purchaseMessage = if (purchaseForGift) "Cadeau Premium activé pour le bénéficiaire." else "Abonnement activé avec succès."
                                                if (!purchaseForGift) {
                                                    runCatching {
                                                        val (subscriptionSession, subscriptionRaw) = MoviesHubApi.authorizedGet("/me/subscription", current)
                                                        onSessionUpdated(subscriptionSession)
                                                        val subscription = JSONObject(subscriptionRaw).optJSONObject("subscription")
                                                        hasSubscription = subscription != null
                                                        deviceMax = subscription?.optInt("maxDevices", 1) ?: 1
                                                    }.onFailure { hasSubscription = true }
                                                }
                                            }
                                            "FAILED", "REFUNDED" -> {
                                                purchaseMessage = "Le paiement n’a pas été validé. Vérifie auprès de ton opérateur avant de recommencer."
                                                purchaseReference = null
                                                purchaseUrl = null
                                            }
                                            else -> purchaseMessage = "Paiement encore en attente. Attends la confirmation puis vérifie à nouveau."
                                        }
                                    }.onFailure { purchaseMessage = it.message ?: "Impossible de vérifier le paiement." }
                                    purchaseBusy = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { MovieHubText("Vérifier le paiement", color = Color(0xFFE2C78E), fontSize = 12.sp) }
                        TextButton(
                            enabled = !purchaseBusy,
                            onClick = { purchaseDialog = false },
                            modifier = Modifier.fillMaxWidth()
                        ) { MovieHubText("Fermer", color = Color(0xFF9999A2)) }
                    }
                }
            }
        }
    }
    if (profileInfoDialog != null) {
        val isSupport = profileInfoDialog == "Aide & support"
        AlertDialog(
            onDismissRequest = { profileInfoDialog = null },
            title = { MovieHubText(profileInfoDialog!!, color = UiColors.text, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isSupport) {
                        MovieHubText("Besoin d'aide avec un téléchargement, ton compte ou un abonnement ?", color = UiColors.muted, fontSize = 13.sp)
                        MovieHubText("• Téléchargement bloqué : vérifie ta connexion puis utilise Reprendre dans Téléchargements.", color = UiColors.text, fontSize = 12.sp)
                        MovieHubText("• Compte ou abonnement : garde ton UID à portée de main.", color = UiColors.text, fontSize = 12.sp)
                        MovieHubText("• Assistance directe : écris-nous sur Instagram.", color = UiColors.text, fontSize = 12.sp)
                    } else {
                        MovieHubText("Movie X / MoviesHub", color = UiColors.accent, fontWeight = FontWeight.SemiBold)
                        MovieHubText("Films, séries et animes avec téléchargements privés pour regarder hors connexion.", color = UiColors.muted, fontSize = 13.sp)
                    }
                }
            },
            confirmButton = {
                if (isSupport) TextButton(onClick = {
                    profileInfoDialog = null
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/movie_x199?hvrq=dmp3bDJyZmd0dXll"))) }
                }) { MovieHubText("Contacter le support", color = UiColors.accent) }
                else TextButton(onClick = { profileInfoDialog = null }) { MovieHubText("Fermer", color = UiColors.accent) }
            },
            dismissButton = { TextButton(onClick = { profileInfoDialog = null }) { MovieHubText("Fermer", color = UiColors.muted) } },
            containerColor = UiColors.panel
        )
    }
    if (deviceDialog) {
        AlertDialog(
            onDismissRequest = { deviceDialog = false },
            title = { MovieHubText("Gestion des appareils", color = UiColors.text, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    if (deviceBusy) LinearProgressIndicator(color = UiColors.accent, modifier = Modifier.fillMaxWidth())
                    if (deviceMessage != null) MovieHubText(deviceMessage!!, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    if (!hasSubscription && !deviceBusy) MovieHubText("Aucun abonnement actif. Les appareils sont visibles, mais leur sélection nécessite un abonnement.", color = UiColors.muted, fontSize = 12.sp)
                    if (hasSubscription) MovieHubText("Sélectionne jusqu'à " + deviceMax + " appareil(s). Garde cet appareil sélectionné.", color = UiColors.muted, fontSize = 12.sp)
                    deviceOptions.forEach { item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = deviceSelectedIds.contains(item.id),
                                enabled = hasSubscription && !item.current && (deviceSelectedIds.contains(item.id) || deviceSelectedIds.size < deviceMax),
                                onCheckedChange = { checked ->
                                    deviceSelectedIds = if (checked) deviceSelectedIds + item.id else deviceSelectedIds - item.id
                                },
                                colors = CheckboxDefaults.colors(checkedColor = UiColors.accent)
                            )
                            Column(Modifier.weight(1f)) {
                                MovieHubText(item.name + if (item.current) " • Cet appareil" else "", color = UiColors.text, fontSize = 13.sp)
                                MovieHubText(item.platform, color = UiColors.muted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (hasSubscription) TextButton(enabled = !deviceBusy && deviceSelectedIds.isNotEmpty(), onClick = {
                    val current = session ?: return@TextButton
                    deviceBusy = true
                    scope.launch {
                        runCatching {
                            MoviesHubApi.authorizedPutRaw("/me/subscription/devices", current, JSONObject().put("sessionIds", org.json.JSONArray(deviceSelectedIds.toList())))
                        }.onSuccess { (updated, _) ->
                            onSessionUpdated(updated)
                            deviceDialog = false
                        }.onFailure { deviceMessage = "Impossible d'enregistrer la sélection." }
                        deviceBusy = false
                    }
                }) { MovieHubText("Enregistrer", color = UiColors.accent) }
            },
            dismissButton = { TextButton(onClick = { deviceDialog = false }) { MovieHubText("Fermer", color = UiColors.muted) } },
            containerColor = UiColors.panel
        )
    }
}

private fun formatPlaybackTime(seconds: Int): String {
    val total = seconds.coerceAtLeast(0)
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val remainingSeconds = total % 60
    return if (hours > 0) "${hours}:${minutes.toString().padStart(2, '0')}:${remainingSeconds.toString().padStart(2, '0')}"
    else "${minutes}:${remainingSeconds.toString().padStart(2, '0')}"
}

@Composable
private fun AccountListScreen(
    title: String,
    items: List<MediaItem>,
    loading: Boolean,
    error: String?,
    onBack: () -> Unit,
    onSelect: (MediaItem) -> Unit,
    onRemove: (MediaItem) -> Unit,
    historyProgress: Map<String, Pair<Int, Int>> = emptyMap()
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Retour", tint = UiColors.text) }
            MovieHubText(title, color = UiColors.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        if (loading) LinearProgressIndicator(color = UiColors.accent, modifier = Modifier.fillMaxWidth())
        if (error != null) MovieHubText(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
        if (!loading && items.isEmpty()) EmptyMessage("Aucun contenu pour le moment.")
        LazyColumn(contentPadding = PaddingValues(bottom = 20.dp)) {
            items(items, key = { it.id }) { item ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        MediaPoster(item) { onSelect(item) }
                        val progress = historyProgress[item.id]
                        if (progress != null && progress.second > 0 && progress.first > 0) {
                            val ratio = (progress.first.toFloat() / progress.second.toFloat()).coerceIn(0f, 1f)
                            LinearProgressIndicator(progress = { ratio }, color = UiColors.accent, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                            MovieHubText(
                                "Reprise : ${formatPlaybackTime(progress.first)} / ${formatPlaybackTime(progress.second)}",
                                color = UiColors.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp)
                            )
                        }
                    }
                    IconButton(onClick = { onRemove(item) }) {
                        Icon(Icons.Default.DeleteOutline, "Retirer", tint = UiColors.accent)
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthScreen(
    error: String?,
    onErrorConsumed: () -> Unit,
    onBack: () -> Unit,
    onGoogleSignIn: () -> Unit,
    onSubmit: (String, String, String, Boolean) -> Unit
) {
    var register by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    LaunchedEffect(error) { if (error != null) submitting = false }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Retour", tint = UiColors.text) }
        Spacer(Modifier.height(18.dp))
        MovieHubText(if (register) "Créer un compte" else "Bienvenue", color = UiColors.text, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
        MovieHubText(if (register) "Rejoins Movie X pour retrouver tes contenus." else "Connecte-toi pour synchroniser ton profil.", color = UiColors.muted, fontSize = 13.sp)
        Spacer(Modifier.height(24.dp))
        OutlinedButton(
            onClick = {
                onErrorConsumed()
                submitting = true
                onGoogleSignIn()
            },
            enabled = !submitting,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.AccountCircle, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            MovieHubText("Continuer avec Google")
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            HorizontalDivider(Modifier.weight(1f), color = UiColors.muted.copy(alpha = 0.35f))
            MovieHubText("  OU  ", color = UiColors.muted, fontSize = 11.sp)
            HorizontalDivider(Modifier.weight(1f), color = UiColors.muted.copy(alpha = 0.35f))
        }
        Spacer(Modifier.height(18.dp))
        if (register) {
            OutlinedTextField(value = displayName, onValueChange = { displayName = it }, label = { MovieHubText("Nom affiché") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = movieHubTextFieldColors())
            Spacer(Modifier.height(10.dp))
        }
        OutlinedTextField(value = email, onValueChange = { email = it }, label = { MovieHubText("Adresse e-mail") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = movieHubTextFieldColors())
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(value = password, onValueChange = { password = it }, label = { MovieHubText("Mot de passe") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(), colors = movieHubTextFieldColors())
        if (register) MovieHubText("8 caractères minimum.", color = UiColors.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
        if (error != null) MovieHubText(error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = {
                onErrorConsumed()
                submitting = true
                onSubmit(email, password, displayName, register)
            },
            enabled = !submitting && email.contains("@") && password.isNotBlank() && (!register || displayName.trim().length >= 2 && password.length >= 8),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = UiColors.accent, contentColor = UiColors.background)
        ) {
            if (submitting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else MovieHubText(if (register) "Créer mon compte" else "Se connecter")
        }
        TextButton(onClick = { register = !register; onErrorConsumed() }, modifier = Modifier.fillMaxWidth()) {
            MovieHubText(if (register) "J’ai déjà un compte" else "Créer un compte", color = UiColors.accent)
        }
    }
}

@Composable
private fun EmptyMessage(message: String, showSocialLinks: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MovieHubText(message, color = UiColors.muted, fontSize = 13.sp)
        if (showSocialLinks) {
            MovieHubText("Tu ne trouves pas le titre recherché ? Propose-le-nous sur nos réseaux sociaux.", color = UiColors.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            SocialLinksSection(compact = true)
        }
    }
}

@Composable
private fun InstagramBrandMark(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = 3.2.dp.toPx()
        drawRoundRect(Color.White, topLeft = Offset(size.width * 0.12f, size.height * 0.12f),
            size = Size(size.width * 0.76f, size.height * 0.76f),
            cornerRadius = CornerRadius(size.width * 0.22f), style = Stroke(stroke))
        drawCircle(Color.White, radius = size.width * 0.19f, center = Offset(size.width * 0.5f, size.height * 0.52f), style = Stroke(stroke))
        drawCircle(Color.White, radius = size.width * 0.045f, center = Offset(size.width * 0.73f, size.height * 0.29f))
    }
}

@Composable
private fun TikTokBrandMark(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = 4.dp.toPx()
        fun glyph(dx: Float, color: Color) {
            val p = Path().apply {
                moveTo(size.width * 0.58f + dx, size.height * 0.12f)
                lineTo(size.width * 0.58f + dx, size.height * 0.66f)
                cubicTo(size.width * 0.58f + dx, size.height * 0.91f, size.width * 0.20f + dx, size.height * 0.91f, size.width * 0.20f + dx, size.height * 0.67f)
                cubicTo(size.width * 0.20f + dx, size.height * 0.45f, size.width * 0.43f + dx, size.height * 0.40f, size.width * 0.58f + dx, size.height * 0.49f)
                moveTo(size.width * 0.58f + dx, size.height * 0.12f)
                cubicTo(size.width * 0.63f + dx, size.height * 0.28f, size.width * 0.72f + dx, size.height * 0.34f, size.width * 0.86f + dx, size.height * 0.35f)
            }
            drawPath(p, color, style = Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
        glyph(-size.width * 0.045f, Color(0xFF25F4EE))
        glyph(size.width * 0.045f, Color(0xFFFE2C55))
        glyph(0f, Color.White)
    }
}

@Composable
private fun SocialLinksSection(compact: Boolean = false) {
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = UiColors.panel),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.padding(if (compact) 10.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MovieHubText("Nos réseaux sociaux", color = UiColors.text, fontWeight = FontWeight.SemiBold)
            if (!compact) {
                MovieHubText("Suis Movie X pour les actualités et pour nous proposer des films ou des séries.", color = UiColors.muted, fontSize = 12.sp)
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Surface(
                        modifier = Modifier.size(54.dp).clickable {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/movie_x199?hvrq=dmp3bDJyZmd0dXll"))) }
                        },
                        shape = RoundedCornerShape(50),
                        color = Color(0xFF7B2C66).copy(alpha = 0.2f)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            InstagramBrandMark(Modifier.size(30.dp))
                        }
                    }
                    MovieHubText("Instagram", color = UiColors.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Surface(
                        modifier = Modifier.size(54.dp).clickable {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.tiktok.com/@movie.x1990?_r=1&_t=ZS-9BeIX3GV2Gn"))) }
                        },
                        shape = RoundedCornerShape(50),
                        color = Color(0xFF20D5D2).copy(alpha = 0.16f)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            TikTokBrandMark(Modifier.size(30.dp))
                        }
                    }
                    MovieHubText("TikTok", color = UiColors.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    themeMode: String,
    language: String,
    onThemeChange: (String) -> Unit,
    onLanguageChange: (String) -> Unit,
    onBack: () -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null, tint = UiColors.text) }
            MovieHubText("Paramètres", color = UiColors.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(20.dp))
        MovieHubText("LANGUE", color = UiColors.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
        MovieHubText("Langue de l’application", color = UiColors.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        MovieHubText("Choisis la langue de toute l’interface Movie X.", color = UiColors.muted, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        MovieHubLanguages.options.forEach { option ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (language == option.code) UiColors.accent.copy(alpha = 0.14f) else UiColors.panel)
                    .clickable { onLanguageChange(option.code) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MovieHubText(option.nativeName, color = UiColors.text, modifier = Modifier.weight(1f))
                RadioButton(selected = language == option.code, onClick = { onLanguageChange(option.code) }, colors = RadioButtonDefaults.colors(selectedColor = UiColors.accent))
            }
            Spacer(Modifier.height(7.dp))
        }
        Spacer(Modifier.height(18.dp))
        MovieHubText("APPARENCE", color = UiColors.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
        Spacer(Modifier.height(8.dp))
        MovieHubText("Thème de l’application", color = UiColors.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        MovieHubText("Choisis l’apparence de Movie X.", color = UiColors.muted, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
        listOf("Sombre", "Clair", "Système").forEach { option ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (themeMode == option) UiColors.selected else UiColors.panel)
                    .clickable { onThemeChange(option) }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    when (option) {
                        "Sombre" -> Icons.Default.DarkMode
                        "Clair" -> Icons.Default.LightMode
                        else -> Icons.Default.SettingsSuggest
                    }, null, tint = UiColors.accent
                )
                Spacer(Modifier.width(12.dp))
                MovieHubText(option, color = UiColors.text, modifier = Modifier.weight(1f))
                RadioButton(selected = themeMode == option, onClick = { onThemeChange(option) }, colors = RadioButtonDefaults.colors(selectedColor = UiColors.accent))
            }
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(18.dp))
        SocialLinksSection()
        Spacer(Modifier.height(18.dp))
        MovieHubText("Les préférences sont enregistrées sur cet appareil.", color = UiColors.muted, fontSize = 11.sp)
    }
}

@Composable
private fun InboxScreen(messages: List<InboxMessage>, error: String?, onBack: () -> Unit, onRead: (InboxMessage) -> Unit, onReadAll: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Retour", tint = UiColors.text) }
            MovieHubText("Notifications", color = UiColors.text, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        }
        TextButton(onClick = onReadAll) { MovieHubText("Tout marquer comme lu", color = UiColors.accent) }
        error?.let { MovieHubText(it, color = UiColors.muted) }
        if (messages.isEmpty() && error == null) MovieHubText("Aucune notification pour le moment.", color = UiColors.muted)
        messages.forEach { msg ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(UiColors.panel).clickable { onRead(msg) }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                MovieHubText((if (msg.unread) "●  " else "") + msg.title, color = if (msg.unread) UiColors.accent else UiColors.text, fontWeight = FontWeight.Bold)
                MovieHubText(msg.body, color = UiColors.muted, fontSize = 14.sp)
            }
        }
    }
}
