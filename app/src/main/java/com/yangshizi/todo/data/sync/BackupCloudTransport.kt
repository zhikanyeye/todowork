package com.yangshizi.todo.data.sync

import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.concurrent.TimeUnit

/** No Android dependencies. Inject a fake Call.Factory for tests; never contact public providers. */
internal class BackupCloudTransport(private val calls: Call.Factory = boundedClient()) {
    enum class Provider(val prefix: String, val uploadUrl: String) {
        CNET("cnet", "https://paste.c-net.org/"),
        PASTE_RS("paste.rs", "https://paste.rs/"),
        JSONBLOB("jsonblob", "https://jsonblob.com/api/jsonBlob")
    }

    data class Reference(val provider: Provider, val code: String) {
        val qualified: String get() = "${provider.prefix}:$code"
        fun downloadUrls(): List<HttpUrl> {
            val url = provider.uploadUrl.toHttpUrl().newBuilder().addPathSegment(code).build()
            return if (provider == Provider.JSONBLOB) listOf(
                url, "https://jsonblob.com/".toHttpUrl().newBuilder().addPathSegment(code).build()
            ) else listOf(url)
        }
    }

    fun upload(payload: String, validate: (String) -> Boolean): String? {
        if (payload.toByteArray(Charsets.UTF_8).size > MAX_BACKUP_BYTES || !validate(payload)) return null
        for (provider in Provider.values()) {
            val reference = runCatching {
                val mediaType = if (provider == Provider.JSONBLOB) "application/json" else "text/plain"
                val request = Request.Builder().url(provider.uploadUrl)
                    .post(payload.toRequestBody("$mediaType; charset=utf-8".toMediaType())).build()
                calls.newCall(request).execute().use { response ->
                    if (!isUploadSuccess(response.code) || isHtml(response)) return@use null
                    // Consume even Location responses to detect truncated/oversized bodies.
                    val body = readBounded(response, MAX_REFERENCE_BYTES) ?: return@use null
                    if (body.trimStart().startsWith("<")) return@use null
                    val raw = if (provider == Provider.JSONBLOB) response.header("Location") else body
                    val parsed = parseReference(raw ?: return@use null) ?: return@use null
                    parsed.takeIf { it.provider == provider && raw.trim().startsWith("https://") }
                }
            }.getOrNull()
            if (reference != null) return reference.qualified
        }
        return null
    }

    fun download(input: String, validate: (String) -> Boolean): String? {
        val reference = parseReference(input) ?: return null
        for (url in reference.downloadUrls()) {
            val payload = runCatching {
                val request = Request.Builder().url(url).get().build()
                calls.newCall(request).execute().use { response ->
                    if (response.code != 200 || isHtml(response)) return@use null
                    val text = readBounded(response, MAX_BACKUP_BYTES) ?: return@use null
                    text.takeIf { it.isNotBlank() && !it.trimStart().startsWith("<") && validate(it) }
                }
            }.getOrNull()
            if (payload != null) return payload
        }
        return null
    }

    companion object {
        const val MAX_BACKUP_BYTES = 8 * 1024 * 1024
        private const val MAX_REFERENCE_BYTES = 4096

        private fun boundedClient() = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build()

        fun isUploadSuccess(status: Int): Boolean = status == 200 || status == 201

        fun parseReference(input: String): Reference? {
            val text = input.trim()
            if (text.isEmpty() || text.length > MAX_REFERENCE_BYTES) return null
            if (text.startsWith("https://")) {
                val url = text.toHttpUrlOrNull() ?: return null
                if (url.scheme != "https" || url.port != 443 || url.username.isNotEmpty() ||
                    url.password.isNotEmpty() || url.query != null || url.fragment != null) return null
                val provider = when (url.host) {
                    "paste.c-net.org" -> Provider.CNET
                    "paste.rs" -> Provider.PASTE_RS
                    "jsonblob.com" -> Provider.JSONBLOB
                    else -> return null
                }
                val parts = url.pathSegments
                val code = when {
                    parts.size == 1 -> parts[0]
                    provider == Provider.JSONBLOB && parts.size == 3 &&
                        parts[0] == "api" && parts[1] == "jsonBlob" -> parts[2]
                    else -> return null
                }
                return code.takeIf(::validCode)?.let { Reference(provider, it) }
            }
            val prefix = text.substringBefore(':', "")
            val provider = when (prefix) {
                "cnet", "paste.c-net.org" -> Provider.CNET
                "paste.rs" -> Provider.PASTE_RS
                "jsonblob", "jsonblob.com" -> Provider.JSONBLOB
                else -> return null
            }
            val code = text.substringAfter(':')
            return code.takeIf(::validCode)?.let { Reference(provider, it) }
        }

        private fun validCode(code: String): Boolean = code.isNotEmpty() && code.length <= 256 &&
            code != "." && code != ".." && code.none { it.isWhitespace() || it.isISOControl() || it == '/' || it == '\\' }

        private fun isHtml(response: Response): Boolean = response.header("Content-Type")
            ?.substringBefore(';')?.trim()?.lowercase() in listOf("text/html", "application/xhtml+xml")

        private fun readBounded(response: Response, maxBytes: Int): String? {
            val body = response.body ?: return "" // A Location-only 201 may have no response body.
            val declared = body.contentLength()
            if (declared > maxBytes) return null
            val bytes = ByteArrayOutputStream()
            body.byteStream().use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer, 0, minOf(buffer.size, maxBytes + 1 - bytes.size()))
                    if (count == -1) break
                    bytes.write(buffer, 0, count)
                    if (bytes.size() > maxBytes) return null
                }
            }
            if (declared >= 0 && bytes.size().toLong() != declared) return null
            return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
        }
    }
}
