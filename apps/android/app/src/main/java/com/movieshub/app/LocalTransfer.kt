package com.movieshub.app

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.net.wifi.WifiManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID

private class LocalVideoServer(
    private val video: File,
    private val secret: String
) : NanoHTTPD("0.0.0.0", 0) {
    override fun serve(session: IHTTPSession): Response {
        if (session.method != Method.GET || session.uri != "/video") {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not found")
        }
        if (session.parms["token"] != secret) {
            return newFixedLengthResponse(Response.Status.FORBIDDEN, "text/plain", "Invalid transfer code")
        }
        if (!video.isFile || !video.canRead()) {
            return newFixedLengthResponse(Response.Status.GONE, "text/plain", "File unavailable")
        }
        val safeName = video.name.replace("\"", "_").replace("\r", "_").replace("\n", "_")
        return newFixedLengthResponse(
            Response.Status.OK,
            "application/octet-stream",
            video.inputStream(),
            video.length()
        ).apply {
            addHeader("Content-Disposition", "attachment; filename=\"$safeName\"")
            addHeader("Cache-Control", "no-store")
        }
    }
}

@Composable
fun LocalTransferDialog(
    mode: String,
    file: SharedVideo? = null,
    onReceived: (SharedVideo) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf<LocalVideoServer?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember {
        mutableStateOf(
            if (mode == "Partager") "Prépare le partage sur le même réseau Wi-Fi que l’autre téléphone."
            else "Scanne le QR code affiché sur le téléphone qui envoie."
        )
    }

    DisposableEffect(server) {
        onDispose { server?.stop() }
    }

    val close = {
        server?.stop()
        server = null
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text(if (mode == "Partager") "Partager en local" else "Recevoir en local") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (mode == "Partager") {
                    Text(file?.title ?: "Aucun fichier sélectionné")
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap!!.asImageBitmap(),
                            contentDescription = "QR code de transfert local",
                            modifier = Modifier.size(240.dp)
                        )
                        Text("Fais scanner ce code par l’autre téléphone. Garde cet écran ouvert pendant le transfert.")
                    } else {
                        Button(
                            onClick = {
                                val selected = file
                                if (selected == null) {
                                    status = "Choisis d’abord une vidéo à partager."
                                } else {
                                    scope.launch {
                                        busy = true
                                        runCatching {
                                            val ip = withContext(Dispatchers.IO) { wifiIpv4(context) }
                                            val token = UUID.randomUUID().toString()
                                            val activeServer = LocalVideoServer(selected.file, token)
                                            withContext(Dispatchers.IO) {
                                                activeServer.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
                                            }
                                            val payload = Uri.Builder()
                                                .scheme("moviehub")
                                                .authority("transfer")
                                                .appendQueryParameter("host", ip)
                                                .appendQueryParameter("port", activeServer.listeningPort.toString())
                                                .appendQueryParameter("token", token)
                                                .appendQueryParameter("name", selected.file.name)
                                                .build()
                                                .toString()
                                            val bitmap = withContext(Dispatchers.Default) { makeQr(payload) }
                                            server = activeServer
                                            qrBitmap = bitmap
                                            status = "En attente du téléphone destinataire…"
                                        }.onFailure {
                                            status = it.message ?: "Impossible de démarrer le partage."
                                        }
                                        busy = false
                                    }
                                }
                            },
                            enabled = !busy && file != null
                        ) { Text("Créer le QR code") }
                    }
                } else {
                    Button(
                        onClick = {
                            busy = true
                            GmsBarcodeScanning.getClient(context).startScan()
                                .addOnSuccessListener { barcode ->
                                    val raw = barcode.rawValue
                                    scope.launch {
                                        runCatching {
                                            require(!raw.isNullOrBlank()) { "QR code vide." }
                                            val received = receiveLocalVideo(context, raw) { receivedBytes ->
                                                status = "Réception : ${formatBytes(receivedBytes)}"
                                            }
                                            onReceived(received)
                                            status = "Fichier reçu : ${received.title}"
                                        }.onFailure {
                                            status = it.message ?: "Réception impossible."
                                        }
                                        busy = false
                                    }
                                }
                                .addOnCanceledListener {
                                    busy = false
                                    status = "Scan annulé."
                                }
                                .addOnFailureListener { error ->
                                    busy = false
                                    status = error.message ?: "Scanner QR indisponible."
                                }
                        },
                        enabled = !busy
                    ) { Text("Scanner le QR code") }
                    Text("Le téléphone doit être connecté au même réseau Wi-Fi que l’appareil expéditeur.")
                }
                if (busy) Text("Préparation en cours…")
                Text(status)
                if (mode == "Partager" && qrBitmap != null) {
                    OutlinedButton(
                        onClick = {
                            server?.stop()
                            server = null
                            qrBitmap = null
                            status = "Partage arrêté."
                        }
                    ) { Text("Arrêter le partage") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (!busy) close() }, enabled = !busy) { Text("Fermer") }
        }
    )
}

private fun wifiIpv4(context: Context): String {
    val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    @Suppress("DEPRECATION")
    val address = wifi.connectionInfo.ipAddress
    require(address != 0) { "Connecte les deux téléphones au même réseau Wi-Fi avant de partager." }
    val ip = String.format(
        Locale.US,
        "%d.%d.%d.%d",
        address and 0xff,
        (address shr 8) and 0xff,
        (address shr 16) and 0xff,
        (address shr 24) and 0xff
    )
    require(isPrivateIpv4(ip)) { "Adresse Wi-Fi locale invalide. Vérifie ta connexion Wi-Fi." }
    return ip
}

private fun isPrivateIpv4(ip: String): Boolean {
    val parts = ip.split(".").mapNotNull { it.toIntOrNull() }
    if (parts.size != 4 || parts.any { it !in 0..255 }) return false
    return parts[0] == 10 ||
        (parts[0] == 172 && parts[1] in 16..31) ||
        (parts[0] == 192 && parts[1] == 168)
}

private fun makeQr(value: String): Bitmap {
    val size = 720
    val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, size, size)
    return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
        for (x in 0 until size) {
            for (y in 0 until size) {
                bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
            }
        }
    }
}

private suspend fun receiveLocalVideo(
    context: Context,
    rawQr: String,
    onProgress: (Long) -> Unit
): SharedVideo = withContext(Dispatchers.IO) {
    val qr = Uri.parse(rawQr)
    require(qr.scheme == "moviehub" && qr.host == "transfer") { "Ce QR code n’est pas un transfert MovieHub." }
    val host = qr.getQueryParameter("host") ?: error("Adresse de l’expéditeur absente.")
    require(isPrivateIpv4(host)) { "L’adresse du QR code n’est pas une adresse locale valide." }
    val port = qr.getQueryParameter("port")?.toIntOrNull() ?: error("Port de transfert invalide.")
    require(port in 1..65535) { "Port de transfert invalide." }
    val token = qr.getQueryParameter("token") ?: error("Code de transfert absent.")
    require(token.matches(Regex("[a-fA-F0-9-]{30,40}"))) { "Code de transfert invalide." }
    val encodedToken = URLEncoder.encode(token, "UTF-8")
    val connection = (URL("http://$host:$port/video?token=$encodedToken").openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 15_000
        readTimeout = 60_000
        setRequestProperty("Connection", "close")
    }
    val directory = File(context.filesDir, "downloads/shared").apply { mkdirs() }
    var target: File? = null
    try {
        val code = connection.responseCode
        require(code == 200) { "L’expéditeur est inaccessible (HTTP $code)." }
        val rawName = qr.getQueryParameter("name") ?: "video.mp4"
        val extension = rawName.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.take(8)
        require(extension in setOf("mp4", "mkv", "webm", "mov", "m4v", "avi")) {
            "Le fichier envoyé n’est pas une vidéo prise en charge."
        }
        val safeName = rawName.substringBeforeLast('.', rawName)
            .replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().take(70).ifBlank { "MovieHub video" }
        val destination = File(directory, "${safeName}_${UUID.randomUUID().toString().take(8)}.$extension")
        target = destination
        connection.inputStream.use { input ->
            destination.outputStream().buffered().use { output ->
                val buffer = ByteArray(128 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    output.write(buffer, 0, count)
                    onProgress(total)
                }
            }
        }
        require(destination.isFile && destination.length() > 0L) { "Le fichier reçu est vide." }
        SharedVideo(destination, safeName)
    } catch (error: Throwable) {
        target?.delete()
        throw error
    } finally {
        connection.disconnect()
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes o"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.getDefault(), "%.1f Ko", kb)
    return String.format(Locale.getDefault(), "%.1f Mio", kb / 1024.0)
}
