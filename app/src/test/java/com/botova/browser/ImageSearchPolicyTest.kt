package com.botova.browser

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files

class ImageSearchPolicyTest {

    @Test
    fun defaultImageSearchEngineIsGoogle() {
        assertEquals(ImageSearchEngine.GOOGLE, ImageSearchEngine.default())
        assertEquals(ImageSearchEngine.GOOGLE, ImageSearchEngine.fromId(null))
        assertEquals(ImageSearchEngine.GOOGLE, ImageSearchEngine.fromId("unknown"))
        assertEquals(ImageSearchEngine.BING, ImageSearchEngine.fromId("bing"))
        assertEquals("google", ImageSearchEngine.DEFAULT_ID)
    }

    @Test
    fun googleUsesDirectLensUploadEndpointWhileOthersUsePages() {
        assertEquals("https://lens.google.com/v3/upload", ImageSearchEngine.GOOGLE.uploadEndpoint)
        assertNull(ImageSearchEngine.BING.uploadEndpoint)
        assertNull(ImageSearchEngine.TINEYE.uploadEndpoint)
        assertNull(ImageSearchEngine.YANDEX.uploadEndpoint)
    }

    @Test
    fun multipartBodyContainsImageBytesAndRequiredFields() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        val body = ImageSearchPolicy.multipartBody("photo.jpg", "image/jpeg", bytes, "BOUNDARY")
        val text = String(body, Charsets.ISO_8859_1)
        assertTrue(text.contains("name=\"encoded_image\"; filename=\"photo.jpg\""))
        assertTrue(text.contains("Content-Type: image/jpeg"))
        assertTrue(text.contains("name=\"image_content\""))
        assertTrue(text.contains("--BOUNDARY--\r\n"))
        assertTrue("Image bytes must be present", text.contains(String(bytes, Charsets.ISO_8859_1)))
    }

    @Test
    fun resolveResultUrlAcceptsOnlyHttpsTargets() {
        assertEquals(
            "https://lens.google.com/search?p=abc",
            ImageSearchPolicy.resolveResultUrl("https://lens.google.com/v3/upload", "/search?p=abc")
        )
        assertEquals(
            "https://lens.google.com/search?p=abc",
            ImageSearchPolicy.resolveResultUrl("https://lens.google.com/v3/upload", "https://lens.google.com/search?p=abc")
        )
        assertNull(ImageSearchPolicy.resolveResultUrl("https://lens.google.com/v3/upload", "http://insecure.example.com/x"))
        assertNull(ImageSearchPolicy.resolveResultUrl("https://lens.google.com/v3/upload", null))
        assertNull(ImageSearchPolicy.resolveResultUrl("https://lens.google.com/v3/upload", "  "))
    }

    @Test
    fun uploadForResultsFollowsRedirectLocation() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v3/upload") { exchange ->
            exchange.requestBody.readBytes()
            exchange.responseHeaders.add("Location", "https://lens.google.com/search?p=ok")
            exchange.sendResponseHeaders(303, -1)
            exchange.close()
        }
        server.start()
        val file = Files.createTempFile("botova-visual", ".jpg").toFile()
        try {
            file.writeBytes(byteArrayOf(9, 8, 7))
            val result = ImageSearchPolicy.uploadForResults(
                "http://127.0.0.1:${server.address.port}/v3/upload",
                file,
                "BotovaTest/1.0"
            )
            assertEquals("https://lens.google.com/search?p=ok", result)
        } finally {
            server.stop(0)
            file.delete()
        }
    }

    @Test
    fun uploadForResultsReturnsNullWithoutRedirect() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v3/upload") { exchange ->
            exchange.requestBody.readBytes()
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.start()
        val file = File.createTempFile("botova-visual", ".jpg")
        try {
            file.writeBytes(byteArrayOf(1))
            assertNull(
                ImageSearchPolicy.uploadForResults(
                    "http://127.0.0.1:${server.address.port}/v3/upload",
                    file,
                    "BotovaTest/1.0"
                )
            )
        } finally {
            server.stop(0)
            file.delete()
        }
    }
}
