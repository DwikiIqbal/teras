package id.dwiki.pusatpribadi.remote

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit

@Serializable
data class RemoteFileEntry(
    val name: String,
    val path: String,
    @SerialName("is_dir") val isDir: Boolean = false,
    val size: Long = 0,
    val mtime: Long = 0,
)

@Serializable
data class RemoteDirListing(
    val path: String = "",
    val parent: String? = null,
    val entries: List<RemoteFileEntry> = emptyList(),
)

@Serializable
data class RemoteUploadOut(
    val ok: Boolean = false,
    @SerialName("saved_path") val savedPath: String = "",
    val size: Long = 0,
)

@Serializable
private data class RemoteClipboardDto(val text: String = "")

class RemoteLaptopClient(
    private val client: OkHttpClient = defaultHttpClient(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun getClipboard(baseUrl: String, token: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/clipboard")
            .header("X-Teras-Vnc-Token", token)
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Clipboard error HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            json.decodeFromString(RemoteClipboardDto.serializer(), body).text
        }
    }

    suspend fun setClipboard(baseUrl: String, token: String, text: String) = withContext(Dispatchers.IO) {
        val payload = json.encodeToString(RemoteClipboardDto.serializer(), RemoteClipboardDto(text))
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/clipboard")
            .header("X-Teras-Vnc-Token", token)
            .post(payload)
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Kirim clipboard gagal (HTTP ${resp.code})")
        }
    }

    suspend fun listFiles(baseUrl: String, token: String, relPath: String = ""): RemoteDirListing =
        withContext(Dispatchers.IO) {
            val url = "${baseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
                .apply { if (relPath.isNotEmpty()) addQueryParameter("path", relPath) }
                .build()
            val req = Request.Builder()
                .url(url)
                .header("X-Teras-Vnc-Token", token)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Gagal buka folder (HTTP ${resp.code})")
                val body = resp.body?.string().orEmpty()
                json.decodeFromString(RemoteDirListing.serializer(), body)
            }
        }

    suspend fun downloadFile(
        baseUrl: String,
        token: String,
        relPath: String,
        dest: OutputStream,
    ): Long = withContext(Dispatchers.IO) {
        val url = "${baseUrl.trimEnd('/')}/files/download".toHttpUrl().newBuilder()
            .addQueryParameter("path", relPath)
            .build()
        val req = Request.Builder()
            .url(url)
            .header("X-Teras-Vnc-Token", token)
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Gagal unduh file (HTTP ${resp.code})")
            val input = resp.body?.byteStream() ?: throw IOException("Respons kosong")
            input.use { it.copyTo(dest) }
        }
    }

    suspend fun uploadFile(
        baseUrl: String,
        token: String,
        filename: String,
        inputStream: InputStream,
        contentLength: Long = -1L,
    ): RemoteUploadOut = withContext(Dispatchers.IO) {
        val url = "${baseUrl.trimEnd('/')}/files/upload".toHttpUrl().newBuilder()
            .addQueryParameter("filename", filename)
            .build()
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength(): Long = contentLength
            override fun writeTo(sink: BufferedSink) {
                inputStream.source().use { src -> sink.writeAll(src) }
            }
        }
        val req = Request.Builder()
            .url(url)
            .header("X-Teras-Vnc-Token", token)
            .post(body)
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Upload gagal (HTTP ${resp.code})")
            val txt = resp.body?.string().orEmpty()
            json.decodeFromString(RemoteUploadOut.serializer(), txt)
        }
    }

    suspend fun lockWorkstation(baseUrl: String, token: String) = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/actions/lock")
            .header("X-Teras-Vnc-Token", token)
            .post("{}".toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Gagal kunci layar (HTTP ${resp.code})")
        }
    }

    companion object {
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .build()

        fun httpBaseFromWsUrl(wsUrl: String): String {
            val trimmed = wsUrl.trim()
            val schemeReplaced = when {
                trimmed.startsWith("wss://", ignoreCase = true) -> "https://" + trimmed.substring(6)
                trimmed.startsWith("ws://", ignoreCase = true) -> "http://" + trimmed.substring(5)
                else -> trimmed
            }
            val parsed = runCatching { schemeReplaced.toHttpUrl() }.getOrNull() ?: return schemeReplaced.trimEnd('/')
            val defaultPort = (parsed.scheme == "https" && parsed.port == 443) ||
                (parsed.scheme == "http" && parsed.port == 80)
            val portPart = if (defaultPort) "" else ":${parsed.port}"
            return "${parsed.scheme}://${parsed.host}$portPart"
        }

        fun saveScreenshotToGallery(context: Context, base64Png: String): String? {
            val bytes = runCatching { Base64.decode(base64Png, Base64.DEFAULT) }.getOrNull() ?: return null
            val name = "teras_remote_${System.currentTimeMillis()}.png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/TerasRemote")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            return runCatching {
                resolver.openOutputStream(uri)?.use { it.write(bytes) }
                name
            }.getOrNull()
        }

        suspend fun saveDownloadToPublicDownloads(
            context: Context,
            filename: String,
            writer: suspend (OutputStream) -> Long,
        ): String {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/TerasRemote")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Tidak bisa membuat file di Downloads/TerasRemote")
            try {
                val out = resolver.openOutputStream(uri) ?: throw IOException("Tidak bisa menulis file")
                out.use { writer(it) }
                return "Downloads/TerasRemote/$filename"
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        }
    }
}
