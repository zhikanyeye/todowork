package com.yangshizi.todo

import com.yangshizi.todo.data.sync.BackupCloudTransport
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Timeout
import org.junit.Assert.*
import org.junit.Test

/** All responses are synthetic; these tests cannot upload anything or open a socket. */
class BackupCloudTransportTest {
    private val payload = """{"version":1,"tasks":[],"logs":[]}"""
    private data class Reply(val status: Int, val body: String = "", val location: String? = null,
        val contentType: String = "text/plain", val responseBody: ResponseBody? = null)

    private class FakeCalls(vararg replies: Reply) : Call.Factory {
        private val replies = replies.toList()
        val requests = mutableListOf<Request>()
        override fun newCall(request: Request): Call {
            requests.add(request)
            val reply = replies.getOrElse(requests.size - 1) { error("Unexpected request") }
            return object : Call {
                override fun request() = request
                override fun execute(): Response = Response.Builder().request(request)
                    .protocol(Protocol.HTTP_1_1).code(reply.status).message("synthetic")
                    .header("Content-Type", reply.contentType)
                    .apply { reply.location?.let { header("Location", it) } }
                    .body(reply.responseBody ?: reply.body.toResponseBody(reply.contentType.toMediaType())).build()
                override fun enqueue(responseCallback: Callback) = error("Synchronous fake only")
                override fun cancel() = Unit
                override fun isExecuted() = false
                override fun isCanceled() = false
                override fun timeout() = Timeout.NONE
                override fun clone(): Call = error("No retries in fake")
            }
        }
    }

    @Test
    fun `references must be provider qualified or supported exact https URLs`() {
        listOf("abc", "http://paste.rs/abc", "https://evil.test/abc", "https://paste.rs.evil.test/abc",
            "https://user@paste.rs/abc", "https://paste.rs:444/abc", "https://paste.rs/a/b",
            "https://paste.rs/abc?q=x", "https://paste.rs/abc#x", "https://paste.rs/",
            "cnet:..", "cnet:a/b", "cnet:a\nb", "https://paste.rs/a%2Fb").forEach {
            assertNull(it, BackupCloudTransport.parseReference(it))
        }
        assertEquals("cnet:AbCd", BackupCloudTransport.parseReference("https://paste.c-net.org/AbCd")!!.qualified)
        assertEquals("paste.rs:AbCd", BackupCloudTransport.parseReference("paste.rs:AbCd")!!.qualified)
        assertEquals("jsonblob:123", BackupCloudTransport.parseReference("https://jsonblob.com/api/jsonBlob/123")!!.qualified)
        assertEquals("jsonblob:123", BackupCloudTransport.parseReference("https://jsonblob.com/123")!!.qualified)
    }

    @Test
    fun `reference codes are encoded as one path segment`() {
        val url = BackupCloudTransport.parseReference("cnet:a?b#c%")!!.downloadUrls().single()
        assertEquals(listOf("a?b#c%"), url.pathSegments)
        assertNull(url.query)
        assertNull(url.fragment)
        assertTrue(url.toString().contains("%3F"))
        assertTrue(url.toString().contains("%23"))
    }

    @Test
    fun `upload accepts only 200 or 201 and returns provider identity`() {
        (199..205).forEach { status ->
            assertEquals(status == 200 || status == 201, BackupCloudTransport.isUploadSuccess(status))
        }
        val calls = FakeCalls(Reply(202, "https://paste.c-net.org/wrong"),
            Reply(201, "https://paste.rs/right"))
        assertEquals("paste.rs:right", BackupCloudTransport(calls).upload(payload) { true })
        assertEquals(2, calls.requests.size)
    }

    @Test
    fun `upload rejects html and wrong provider reference before fallback`() {
        val calls = FakeCalls(Reply(200, "https://paste.c-net.org/bad", contentType = "text/html"),
            Reply(200, "https://paste.c-net.org/wrong-provider"),
            Reply(201, location = "https://jsonblob.com/api/jsonBlob/good"))
        assertEquals("jsonblob:good", BackupCloudTransport(calls).upload(payload) { true })
        val html = FakeCalls(Reply(200, "<html>challenge</html>"), Reply(200, "https://paste.rs/good"))
        assertEquals("paste.rs:good", BackupCloudTransport(html).upload(payload) { true })
    }

    @Test
    fun `download validates content before stopping same provider fallback`() {
        val calls = FakeCalls(Reply(200, "{}", contentType = "application/json"),
            Reply(200, payload, contentType = "application/json"))
        assertEquals(payload, BackupCloudTransport(calls).download("jsonblob:abc") { it == payload })
        assertEquals("https://jsonblob.com/api/jsonBlob/abc", calls.requests[0].url.toString())
        assertEquals("https://jsonblob.com/abc", calls.requests[1].url.toString())
    }

    @Test
    fun `invalid input and invalid upload data never create requests`() {
        val calls = FakeCalls()
        val transport = BackupCloudTransport(calls)
        assertNull(transport.download("bare-code") { true })
        assertNull(transport.download("https://untrusted.test/a") { true })
        assertNull(transport.upload(payload) { false })
        assertEquals(0, calls.requests.size)
    }

    @Test
    fun `download rejects html redirects partial status and truncated responses`() {
        val truncated = object : ResponseBody() {
            override fun contentType() = "application/json".toMediaType()
            override fun contentLength() = payload.length.toLong() + 10
            override fun source(): BufferedSource = Buffer().writeUtf8(payload)
        }
        listOf(Reply(200, payload, contentType = "text/html"), Reply(302, payload),
            Reply(206, payload), Reply(200, responseBody = truncated), Reply(200, "<html>oops</html>"))
            .forEach { reply ->
                assertNull(BackupCloudTransport(FakeCalls(reply)).download("cnet:abc") { true })
            }
    }

    @Test
    fun `upload truncated reference and oversized streaming payload are rejected`() {
        val truncated = object : ResponseBody() {
            override fun contentType() = "text/plain".toMediaType()
            override fun contentLength() = 100L
            override fun source(): BufferedSource = Buffer().writeUtf8("https://paste.c-net.org/incomplete")
        }
        val calls = FakeCalls(Reply(200, responseBody = truncated), Reply(200, "https://paste.rs/good"))
        assertEquals("paste.rs:good", BackupCloudTransport(calls).upload(payload) { true })
        val huge = object : ResponseBody() {
            override fun contentType() = "text/plain".toMediaType()
            override fun contentLength() = -1L
            override fun source(): BufferedSource = Buffer().write(ByteArray(BackupCloudTransport.MAX_BACKUP_BYTES + 1) { 32 })
        }
        assertNull(BackupCloudTransport(FakeCalls(Reply(200, responseBody = huge))).download("cnet:abc") { true })
    }
}
