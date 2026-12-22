package com.movieshub.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.app.PendingIntent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Télécharge les vidéos dans filesDir : elles ne sont ni indexées par MediaStore,
 * ni visibles dans la galerie publique. Le fichier .part est conservé
 * pour reprendre un téléchargement mis en pause, sans compte.
 */
class PrivateDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val TAG = "moviehub-downloads"
        private const val CHANNEL_ID = "moviehub_downloads"
    }

    private val notificationId = 4107 + (id.hashCode() and 0x7fffffff) % 100000
    private val completionNotificationId = notificationId + 100000

    private data class ApiResult(val code: Int, val body: String)
    private data class DownloadLink(val url: String, val filename: String, val sizeBytes: Long)

    private fun api(method: String, path: String, body: JSONObject? = null): ApiResult {
        val base = BuildConfig.API_BASE_URL.trimEnd('/')
        val connection = (URL(base + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            ApiResult(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally {
            connection.disconnect()
        }
    }

    private fun publicDownloadLink(versionId: String): DownloadLink {
        val response = api("POST", "/public/versions/$versionId/download")
        if (response.code !in 200..299) {
            val message = runCatching { JSONObject(response.body).optString("message") }.getOrNull()
            error(message?.takeIf { it.isNotBlank() } ?: "Erreur API HTTP ${response.code}")
        }
        val json = JSONObject(response.body)
        return DownloadLink(json.getString("url"), json.getString("filename"), json.optLong("sizeBytes"))
    }

    private fun downloadDirectory(): File = File(applicationContext.filesDir, "downloads").apply { mkdirs() }

    private fun downloadsIntent(): PendingIntent {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_downloads", true)
        }
        return PendingIntent.getActivity(
            applicationContext,
            completionNotificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun notification(percent: Int): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val language = applicationContext.getSharedPreferences("moviehub_preferences", Context.MODE_PRIVATE)
            .getString("language", "fr") ?: "fr"
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    translateMovieHubText("Téléchargements MovieHub", language),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        val title = inputData.getString("title") ?: "Téléchargement MovieHub"
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(translateMovieHubText("Téléchargement : $percent %", language))
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(downloadsIntent())
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private fun postCompletionNotification(title: String) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val language = applicationContext.getSharedPreferences("moviehub_preferences", Context.MODE_PRIVATE)
            .getString("language", "fr") ?: "fr"
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(translateMovieHubText("Téléchargement terminé", language))
            .setContentText(title)
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(downloadsIntent())
            .build()
        runCatching { manager.notify(completionNotificationId, notification) }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = notification(0)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val versionId = inputData.getString("versionId") ?: return@withContext Result.failure()
        val title = inputData.getString("title") ?: "Film MovieHub"
        val label = inputData.getString("versionLabel") ?: "Vidéo"
        val dir = downloadDirectory()
        val partial = File(dir, "$versionId.part")
        val metadata = File(dir, "$versionId.json")

        try {
            setProgress(Data.Builder()
                .putString("title", title)
                .putString("versionLabel", label)
                .putString("versionId", versionId)
                .putString("posterUrl", inputData.getString("posterUrl"))
                .build())
            // Foreground WorkManager keeps the download alive when the app leaves the screen.
            setForeground(notification(0))
            var activeLink = publicDownloadLink(versionId)
            metadata.writeText(JSONObject()
                .put("filename", activeLink.filename)
                .put("sizeBytes", activeLink.sizeBytes)
                .toString())

            val safeName = activeLink.filename.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[^A-Za-z0-9._ -]"), "_").take(150)
            val output = File(dir, safeName.ifBlank { "$versionId.video" })
            var offset = if (partial.exists()) partial.length() else 0L
            val initialPercent = if (activeLink.sizeBytes > 0L) ((offset * 100) / activeLink.sizeBytes).toInt().coerceIn(0, 99) else 0
            setProgress(Data.Builder()
                .putString("title", title)
                .putString("versionLabel", label)
                .putString("versionId", versionId)
                .putString("posterUrl", inputData.getString("posterUrl"))
                .putInt("progressPercent", initialPercent)
                .putLong("downloadedBytes", offset)
                .putLong("totalBytes", activeLink.sizeBytes)
                .build())
            setForeground(notification(initialPercent))
            var downloadUrl = activeLink.url
            var connection = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                if (offset > 0L) setRequestProperty("Range", "bytes=$offset-")
            }
            var code = connection.responseCode
            if (code == 401 || code == 403) {
                connection.disconnect()
                val refreshed = publicDownloadLink(versionId)
                activeLink = refreshed
                downloadUrl = refreshed.url
                connection = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 60_000
                    if (offset > 0L) setRequestProperty("Range", "bytes=$offset-")
                }
                code = connection.responseCode
            }
            // A 206 response is usable only if Content-Range starts at the
            // exact requested offset. If a resume range is rejected, retry once
            // from byte zero and validate that response too.
            fun contentRangeStart(response: HttpURLConnection): Long? =
                Regex("^bytes\\s+(\\d+)-", RegexOption.IGNORE_CASE)
                    .find(response.getHeaderField("Content-Range").orEmpty())
                    ?.groupValues?.getOrNull(1)?.toLongOrNull()

            if (code == 206 && contentRangeStart(connection) != offset) {
                if (offset <= 0L) {
                    connection.disconnect()
                    error("Le serveur a renvoyé une plage de fichier invalide.")
                }
                connection.disconnect()
                partial.delete()
                offset = 0L
                connection = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 60_000
                }
                code = connection.responseCode
                if (code == 206 && contentRangeStart(connection) != 0L) {
                    connection.disconnect()
                    error("Le serveur a renvoyé une plage invalide après le redémarrage.")
                }
            }
            if (code !in listOf(200, 206)) {
                connection.disconnect()
                error("Le serveur de fichiers a répondu HTTP $code.")
            }

            val append = offset > 0L && code == 206
            if (offset > 0L && !append) partial.delete()
            val startingBytes = if (append) offset else 0L
            val totalBytes = activeLink.sizeBytes.takeIf { it > 0L } ?: connection.getHeaderFieldLong("Content-Length", -1L).let { if (it > 0) it + startingBytes else -1L }
            connection.inputStream.use { input ->
                FileOutputStream(partial, append).use { outputStream ->
                        val buffer = ByteArray(256 * 1024)
                        var downloaded = startingBytes
                        var lastPercent = -1
                        var lastProgressBytes = startingBytes
                        while (true) {
                            if (isStopped) throw CancellationException("Téléchargement mis en pause")
                            val count = input.read(buffer)
                            if (count < 0) break
                            outputStream.write(buffer, 0, count)
                            downloaded += count
                            val percent = if (totalBytes > 0) ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 100) else 0
                            if (percent != lastPercent || downloaded - lastProgressBytes >= 1024L * 1024L) {
                                setProgress(Data.Builder()
                                    .putString("title", title)
                                    .putString("versionLabel", label)
                                    .putString("versionId", versionId)
                                    .putString("posterUrl", inputData.getString("posterUrl"))
                                    .putInt("progressPercent", percent)
                                    .putLong("downloadedBytes", downloaded)
                                    .putLong("totalBytes", totalBytes)
                                    .build())
                                if (percent % 5 == 0) setForeground(notification(percent))
                                lastPercent = percent
                                lastProgressBytes = downloaded
                            }
                        }
                    }
            }
            connection.disconnect()

            if (activeLink.sizeBytes > 0 && partial.length() != activeLink.sizeBytes) error("Fichier incomplet : ${partial.length()} / ${activeLink.sizeBytes} octets.")
            if (output.exists()) output.delete()
            if (!partial.renameTo(output)) error("Impossible d’enregistrer le fichier dans l’espace privé.")
            metadata.writeText(JSONObject()
                .put("filename", output.name)
                .put("sizeBytes", output.length())
                .put("completed", true)
                .toString())
            postCompletionNotification(title)
            Result.success(Data.Builder().putString("title", title).putString("versionLabel", label).putString("versionId", versionId).putString("filePath", output.absolutePath).putString("posterUrl", inputData.getString("posterUrl")).putLong("sizeBytes", output.length()).build())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            // Keep the .part file: WorkManager retries when connectivity is restored.
            metadata.delete()
            Result.retry()
        } catch (error: Throwable) {
            metadata.delete()
            Result.failure(Data.Builder()
                .putString("error", error.message ?: "Téléchargement impossible")
                .putString("title", title)
                .putString("versionLabel", label)
                .putString("versionId", versionId)
                .build())
        }
    }
}
