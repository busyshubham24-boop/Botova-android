package com.botova.browser

import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Image (visual) search engines offered by the Visual Search sheet.
 *
 * Engines with an [uploadEndpoint] accept a direct image upload. Botova uploads the
 * sanitized image and opens the results URL the engine returns, so the search runs
 * right away. Other engines open their [pageUrl] and receive the staged image through
 * the page's own file picker.
 */
enum class ImageSearchEngine(
    val id: String,
    val displayName: String,
    val description: String,
    val pageUrl: String,
    val uploadEndpoint: String? = null
) {
    GOOGLE(
        "google",
        "Google",
        "Search the image with Google Lens",
        "https://lens.google.com/upload",
        "https://lens.google.com/v3/upload"
    ),
    BING("bing", "Bing Visual Search", "Object, landmark & product lookup", "https://www.bing.com/visualsearch"),
    TINEYE("tineye", "TinEye", "Reverse image matching", "https://tineye.com/"),
    YANDEX("yandex", "Yandex Visual", "Visual matching", "https://yandex.com/images/");

    companion object {
        const val DEFAULT_ID = "google"

        fun fromId(id: String?): ImageSearchEngine = values().firstOrNull { it.id == id } ?: default()

        fun default(): ImageSearchEngine = values().first { it.id == DEFAULT_ID }
    }
}

/** Pure, JVM-testable helpers for the direct image upload flow. */
object ImageSearchPolicy {
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 20_000

    /** Builds the multipart form body accepted by Lens-style upload endpoints. */
    fun multipartBody(
        filename: String,
        mimeType: String,
        imageBytes: ByteArray,
        boundary: String
    ): ByteArray {
        val safeName = filename.replace("\"", "").replace("\r", "").replace("\n", "")
            .ifBlank { "botova_visual_search.jpg" }
        val safeType = mimeType.takeIf { it.startsWith("image/") } ?: "image/jpeg"
        val head = "--$boundary\r\n" +
            "Content-Disposition: form-data; name=\"encoded_image\"; filename=\"$safeName\"\r\n" +
            "Content-Type: $safeType\r\n\r\n"
        val tail = "\r\n--$boundary\r\n" +
            "Content-Disposition: form-data; name=\"image_content\"\r\n\r\n\r\n" +
            "--$boundary--\r\n"
        return ByteArrayOutputStream(head.length + imageBytes.size + tail.length).apply {
            write(head.toByteArray(Charsets.UTF_8))
            write(imageBytes)
            write(tail.toByteArray(Charsets.UTF_8))
        }.toByteArray()
    }

    /** Resolves the redirect target against [endpoint]. Only HTTPS result URLs are accepted. */
    fun resolveResultUrl(endpoint: String, location: String?): String? {
        val raw = location?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return try {
            val resolved = URL(URL(endpoint), raw).toString()
            if (resolved.startsWith("https://")) resolved else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Uploads [imageFile] to [endpoint] and returns the engine's results URL.
     * Returns null on any failure so the caller can fall back to the engine page.
     */
    fun uploadForResults(endpoint: String, imageFile: File, userAgent: String): String? {
        if (!imageFile.exists()) return null
        val bytes = try {
            imageFile.readBytes()
        } catch (_: Exception) {
            return null
        }
        if (bytes.isEmpty()) return null
        val boundary = "botova-${UUID.randomUUID()}"
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                setRequestProperty("Accept", "*/*")
                setRequestProperty("User-Agent", userAgent)
            }
            val body = multipartBody(imageFile.name, "image/jpeg", bytes, boundary)
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            if (code in 300..399) resolveResultUrl(endpoint, conn.getHeaderField("Location")) else null
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
