package com.yangshizi.todo.data.update

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE)
class UpdateCheckerTest {
    @Test
    fun `numeric comparison is overflow safe at any component length`() {
        assertTrue(UpdateChecker.compareVersions("2147483648.0.0", "2147483647.0.0") > 0)
        assertTrue(UpdateChecker.compareVersions("0.0.1", "0.0.4294967295") < 0)
        assertTrue(UpdateChecker.compareVersions("1.999999999999999999999999.0", "1.2.0") > 0)
        assertTrue(UpdateChecker.compareVersions("10.0.0", "9.999.999") > 0)
    }

    @Test
    fun `semver prerelease ordering and build metadata follow specification`() {
        val ordered = listOf(
            "1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta", "1.0.0-beta",
            "1.0.0-beta.2", "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0"
        )
        ordered.zipWithNext().forEach { (left, right) ->
            assertTrue("$left < $right", UpdateChecker.compareVersions(left, right) < 0)
            assertTrue("$right > $left", UpdateChecker.compareVersions(right, left) > 0)
        }
        assertTrue(UpdateChecker.compareVersions(
            "1.0.0-999999999999999999999999", "1.0.0-99999999999999999999999"
        ) > 0)
        assertEquals(0, UpdateChecker.compareVersions("v1.2.3+build.001", "1.2.3+other"))
        assertEquals(0, UpdateChecker.compareVersions("1.2.3", "1.2.3"))
    }

    @Test
    fun `invalid comparison input never produces an update`() {
        val invalid = listOf(
            "", "1", "1.2", "1.2.3.4", "01.2.3", "1.02.3", "1.2.03", "-1.2.3",
            "1.2.x", "1.2.3-01", "1.2.3-", "1.2.3+", "1.2.3-a..b", "1.2.3+build_1",
            "V1.2.3", "r1.2.3", "vv1.2.3", " 1.2.3", "1.2.3\n", "١.٢.٣"
        )
        invalid.forEach { value ->
            assertEquals(value, 0, UpdateChecker.compareVersions(value, "1.0.0"))
            assertEquals(value, 0, UpdateChecker.compareVersions("99.0.0", value))
        }
    }

    @Test
    fun `highest eligible stable version wins rather than list order or dates`() {
        val releases = JSONArray()
            .put(release("v1.9.0").put("published_at", "2099-01-01T00:00:00Z"))
            .put(release("v2.0.0"))
            .put(release("v99.0.0").put("draft", true))
            .put(release("v98.0.0").put("prerelease", true))
            .put(release("v97.0.0-rc.1"))
            .put(release("v01.0.0").put("name", "v100.0.0"))
            .put(release("v1.10.0"))
            .put(release("v96.0.0").also { it.remove("draft") })
            .put(release("v95.0.0").put("draft", "false"))
            .put(JSONObject.NULL)
        assertEquals("2.0.0", UpdateChecker.parseReleases(releases.toString())?.versionName)
    }

    @Test
    fun `tags are strict and release titles cannot substitute for invalid tags`() {
        listOf("1.2.3", "V1.2.3", "r1.2.3", "v1.2", "v1.2.3.4", "v1.2.3-rc.1",
            "v1.02.3", "v1.2.3 ", "v1.2.3\n", "vv1.2.3", "").forEach { tag ->
            val input = release(tag).put("name", "v9.9.9")
            assertNull(tag, UpdateChecker.parseReleases(JSONArray().put(input).toString()))
        }
        assertEquals("1.2.3+build.01", parse(release("v1.2.3+build.01"))?.versionName)
    }

    @Test
    fun `malformed and empty payloads return null without network access`() {
        listOf("", "not json", "{}", "[]", "[null, 1, {}]").forEach {
            assertNull(UpdateChecker.parseReleases(it))
        }
    }

    @Test
    fun `universal then release then canonical APK are ranked independent of order`() {
        val generic = asset("app.apk")
        val canonical = asset("YangshiziToDo-v2.0.0.apk")
        val releaseApk = asset("app-release.apk")
        val universal = asset("app-universal.apk")
        val debug = asset("app-universal-debug.apk")
        val unsigned = asset("app-universal-unsigned.apk")
        val abi = asset("app-arm64-v8a-release.apk")
        listOf(
            listOf(debug, abi, generic, canonical, releaseApk, universal, unsigned),
            listOf(unsigned, universal, releaseApk, canonical, generic, abi, debug)
        ).forEach { assets ->
            assertEquals(url("app-universal.apk"), parse(release(assets = assets))?.apkUrl)
        }
        assertEquals(url("app-release.apk"), parse(release(assets = listOf(generic, canonical, releaseApk)))?.apkUrl)
        assertEquals(url("YangshiziToDo-v2.0.0.apk"), parse(release(assets = listOf(generic, canonical)))?.apkUrl)
        assertEquals(url("APP-RELEASE.APK"), parse(release(assets = listOf(asset("APP-RELEASE.APK"))))?.apkUrl)
    }

    @Test
    fun `APK URLs must be trusted HTTPS assets at this repository and exact tag`() {
        val untrusted = listOf(
            "http://github.com/zhikanyeye/todowork/releases/download/v2.0.0/app.apk",
            "https://github.com.evil.test/zhikanyeye/todowork/releases/download/v2.0.0/app.apk",
            "https://evil.test/app.apk",
            "https://github.com/another/repo/releases/download/v2.0.0/app.apk",
            "https://github.com/zhikanyeye/todowork/releases/download/v1.0.0/app.apk",
            "https://user@github.com/zhikanyeye/todowork/releases/download/v2.0.0/app.apk",
            "https://github.com:444/zhikanyeye/todowork/releases/download/v2.0.0/app.apk",
            url("app.apk") + "?redirect=evil",
            url("app.apk") + "#fragment",
            url("different.apk")
        )
        untrusted.forEach { address ->
            val result = parse(release(assets = listOf(asset("app.apk", address))))
            assertNotNull(result)
            assertNull(address, result?.apkUrl)
        }
    }

    @Test
    fun `only debug unsigned or ABI specific assets leave a safe release page fallback`() {
        val input = release(assets = listOf(
            asset("app-debug.apk"), asset("app-unsigned.apk"), asset("app-x86_64-release.apk"),
            asset("app-armeabi-v7a.apk"), asset("app.apk.sha256")
        )).put("html_url", "javascript:alert(1)")
        val result = parse(input)!!
        assertNull(result.apkUrl)
        assertEquals("https://github.com/zhikanyeye/todowork/releases/tag/v2.0.0", result.pageUrl)
    }

    @Test
    fun `valid release data and historical Unicode assets remain compatible`() {
        val input = release().put("body", "  Release notes\n ").put("assets", JSONArray())
        val result = parse(input)!!
        assertEquals("Release notes", result.changelog)
        assertEquals("2.0.0", result.versionName)
        assertNull(result.apkUrl)
        val unicodeAsset = asset("洋柿子ToDo-v2.0.0.apk")
        assertNotNull(parse(release(assets = listOf(unicodeAsset)))?.apkUrl)
    }

    private fun parse(release: JSONObject): UpdateChecker.ReleaseInfo? =
        UpdateChecker.parseReleases(JSONArray().put(release).toString())

    private fun release(tag: String = "v2.0.0", assets: List<JSONObject> = emptyList()): JSONObject =
        JSONObject().put("tag_name", tag).put("draft", false).put("prerelease", false)
            .put("html_url", "https://github.com/zhikanyeye/todowork/releases/tag/$tag")
            .put("assets", JSONArray(assets))

    private fun asset(name: String, address: String = url(name)): JSONObject =
        JSONObject().put("name", name).put("browser_download_url", address)

    private fun url(name: String): String =
        "https://github.com/zhikanyeye/todowork/releases/download/v2.0.0/$name"
}
