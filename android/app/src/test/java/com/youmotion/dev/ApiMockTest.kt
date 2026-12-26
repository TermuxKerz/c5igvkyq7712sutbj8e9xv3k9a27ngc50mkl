package com.youmotion.dev

import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * Mock kontrak Finder/ForYou. CATATAN JUJUR: Api() meng-hardcode Secret.base()
 * (tidak bisa di-inject tanpa edit Core.kt, di luar lane QA), jadi mock ini
 * menguji stack OkHttp+JSON dan bentuk payload yang sama persis dengan yang
 * dikonsumsi Api.feed/ping, bukan Api itu sendiri. Live smoke: tools/qa_audit.py api-smoke.
 */
class ApiMockTest {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()

    private fun getJson(server: MockWebServer, path: String): JSONObject {
        val req = Request.Builder().url(server.url(path)).header("Accept", "application/json").build()
        client.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            assertTrue("body kosong (${r.code})", body.isNotBlank())
            return JSONObject(body)
        }
    }

    @Test fun feedMockMapsToFeedItemFields() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(
                """{"ok":true,"page":1,"nextPage":2,"total":1,"items":[{"id":"a1","title":"Preset A",
                   "description":"d","creator":"kreator","thumb":"th","previewUrl":"pv","duration":"0:15",
                   "tiktokUrl":"tt","presetLink":"pl","source":"db","raw":{"x":1}}]}"""))
            val j = getJson(server, "/api/feed?q=&page=1&limit=24")
            val o = j.getJSONArray("items").getJSONObject(0)
            val item = FeedItem(o.optString("id"), o.optString("title", "Preset"), o.optString("description"),
                o.optString("creator"), o.optString("thumb"), o.optString("previewUrl"), o.optString("duration"),
                o.optString("tiktokUrl"), o.optString("presetLink"), o.optString("source"),
                o.optJSONObject("raw")?.toString().orEmpty())
            assertEquals("a1", item.id); assertEquals("Preset A", item.title)
            assertEquals(2, j.getInt("nextPage"))
            val recorded = server.takeRequest()
            assertTrue(recorded.path!!.contains("limit=24"))
            assertEquals("application/json", recorded.getHeader("Accept"))
        }
    }

    @Test fun pingMockAndErrorShapes() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"ok":true,"version":"1.0.2"}"""))
            assertTrue(getJson(server, "/api/ping").getBoolean("ok"))
            // error payload: Api.feed melempar bila error + items kosong
            server.enqueue(MockResponse().setResponseCode(500)
                .setBody("""{"error":"upstream mati","items":[]}"""))
            val j = getJson(server, "/api/feed?q=x&page=1&limit=24")
            assertTrue(j.has("error") && j.getJSONArray("items").length() == 0)
            // 403 (auth/UA ditolak) harus terbaca sbg error, bukan crash parse
            server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"forbidden"}"""))
            assertEquals("forbidden", getJson(server, "/api/feed").optString("error"))
        }
    }

    @Test fun usePayloadShape() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(
                """{"xml":"<scene title=\"X\"/>","media":{"a.jpg":"/media/a.jpg"},"presetLink":"pl"}"""))
            val item = FeedItem("a1", "T", "", "c", "", "", "", "tt", "pl", "db", "")
            val req = Request.Builder().url(server.url("/api/use"))
                .post(item.toJson().toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().use { r ->
                val j = JSONObject(r.body!!.string())
                assertTrue(j.getString("xml").contains("<scene"))
                assertEquals("/media/a.jpg", j.getJSONObject("media").getString("a.jpg"))
            }
            val sent = JSONObject(server.takeRequest().body.readUtf8())
            assertEquals("a1", sent.getString("id")); assertEquals("pl", sent.getString("presetLink"))
        }
    }
}
