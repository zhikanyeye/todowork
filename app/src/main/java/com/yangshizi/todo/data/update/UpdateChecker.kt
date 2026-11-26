package com.yangshizi.todo.data.update

import android.util.Log
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

/** GitHub Releases 更新检测；仅提示有严格 SemVer tag 的正式版本。 */
object UpdateChecker {
    private const val TAG = "UpdateChecker"
    private const val RELEASES_API = "https://api.github.com/repos/zhikanyeye/todowork/releases"
    private const val RELEASES_PAGE = "https://github.com/zhikanyeye/todowork/releases"
    private const val PAGE_SIZE = 100
    private const val MAX_PAGES = 10

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    data class ReleaseInfo(
        val versionName: String,
        val changelog: String,
        val pageUrl: String,
        val apkUrl: String?
    )

    /**
     * 不依赖 GitHub 的发布时间或 latest 标记，而是比较正式版本的 SemVer。
     * 分页未读完、网络错误或数据格式不合法时返回 null，不以不完整结果提示更新。
     */
    fun fetchLatestRelease(): ReleaseInfo? = runCatching {
        var latest: ReleaseInfo? = null
        for (page in 1..MAX_PAGES) {
            val request = Request.Builder()
                .url("$RELEASES_API?per_page=$PAGE_SIZE&page=$page")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "yangshizi-todo-app")
                .get()
                .build()
            val releases = client.newCall(request).execute().use { response ->
                if (response.code == 404) return@runCatching null
                if (!response.isSuccessful) {
                    Log.w(TAG, "Check update failed: HTTP ${response.code}")
                    return@runCatching null
                }
                JSONArray(response.body?.string() ?: return@runCatching null)
            }
            val candidate = selectLatestRelease(releases)
            if (candidate != null && (latest == null ||
                    compareVersions(candidate.versionName, latest.versionName) > 0)) {
                latest = candidate
            }
            if (releases.length() < PAGE_SIZE) return@runCatching latest
        }
        null // 超过分页上限；不把部分列表误认为完整列表。
    }.getOrElse {
        Log.w(TAG, "Check update failed", it)
        null
    }

    /** 纯解析入口，测试无需发起网络请求。 */
    internal fun parseReleases(json: String): ReleaseInfo? =
        runCatching { selectLatestRelease(JSONArray(json)) }.getOrNull()

    private fun selectLatestRelease(releases: JSONArray): ReleaseInfo? {
        var latest: ReleaseInfo? = null
        for (index in 0 until releases.length()) {
            val release = parseRelease(releases.optJSONObject(index) ?: continue) ?: continue
            if (latest == null || compareVersions(release.versionName, latest.versionName) > 0) {
                latest = release
            }
        }
        return latest
    }

    private fun parseRelease(root: JSONObject): ReleaseInfo? {
        // 缺失或类型错误的发布状态也不视为正式版本。
        if (root.opt("draft") != false || root.opt("prerelease") != false) return null
        val tag = root.opt("tag_name") as? String ?: return null
        if (!tag.startsWith("v")) return null
        val version = tag.removePrefix("v")
        val parsedVersion = parseVersion(version) ?: return null
        if (parsedVersion.prerelease.isNotEmpty()) return null

        val fallbackPage = RELEASES_PAGE.toHttpUrl().newBuilder()
            .addPathSegment("tag").addPathSegment(tag).build().toString()
        val pageUrl = (root.opt("html_url") as? String)?.toHttpUrlOrNull()
            ?.takeIf { isTrustedGithubUrl(it) && it.pathSegments ==
                listOf("zhikanyeye", "todowork", "releases", "tag", tag) }
            ?.toString() ?: fallbackPage

        val assets = root.optJSONArray("assets")
        val candidates = mutableListOf<Pair<Int, String>>()
        if (assets != null) {
            for (index in 0 until assets.length()) {
                val asset = assets.optJSONObject(index) ?: continue
                val name = asset.opt("name") as? String ?: continue
                val lowerName = name.lowercase(Locale.ROOT)
                if (!lowerName.endsWith(".apk") ||
                    listOf("debug", "unsigned", "androidtest").any { it in lowerName }) continue
                val url = (asset.opt("browser_download_url") as? String)
                    ?.toHttpUrlOrNull() ?: continue
                if (!isTrustedGithubUrl(url) || name.any { it == '/' || it == '\\' } ||
                    url.pathSegments != listOf(
                        "zhikanyeye", "todowork", "releases", "download", tag, name
                    )) continue
                // 无法在所有设备通用的 ABI 分包留给发布页处理，避免推荐不兼容的 APK。
                val universal = "universal" in lowerName
                if (!universal && listOf("arm64", "armeabi", "x86", "-arm-", "_arm_")
                        .any { it in lowerName }) continue
                val rank = when {
                    universal -> 3
                    "release" in lowerName -> 2
                    name == "YangshiziToDo-v$version.apk" -> 1
                    else -> 0
                }
                candidates += rank to url.toString()
            }
        }
        val apkUrl = candidates.sortedWith(
            compareByDescending<Pair<Int, String>> { it.first }.thenBy { it.second }
        ).firstOrNull()?.second
        return ReleaseInfo(
            versionName = version,
            changelog = (root.opt("body") as? String).orEmpty().trim(),
            pageUrl = pageUrl,
            apkUrl = apkUrl
        )
    }

    private fun isTrustedGithubUrl(url: HttpUrl): Boolean =
        url.scheme == "https" && url.host == "github.com" && url.port == 443 &&
            url.username.isEmpty() && url.password.isEmpty() &&
            url.query == null && url.fragment == null

    private data class SemVer(val core: List<String>, val prerelease: List<String>)

    private val semVerPattern = Regex(
        "(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)" +
            "(?:-([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?" +
            "(?:\\+([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?"
    )

    private fun parseVersion(raw: String): SemVer? {
        val match = semVerPattern.matchEntire(raw) ?: return null
        val prerelease = match.groupValues[4].takeIf { it.isNotEmpty() }
            ?.split('.') ?: emptyList()
        if (prerelease.any { it.isNumeric() && it.length > 1 && it.startsWith('0') }) return null
        return SemVer(match.groupValues.subList(1, 4), prerelease)
    }

    private fun String.isNumeric(): Boolean = all { it in '0'..'9' }

    // 无 Int/Long 转换和减法，任意长度的 SemVer 数字都不会溢出。
    private fun compareNumeric(a: String, b: String): Int =
        a.length.compareTo(b.length).takeIf { it != 0 } ?: a.compareTo(b)

    /**
     * SemVer 2.0 比较（可带一个小写 v 前缀）；build metadata 不参与优先级。
     * 任一参数无效时保守返回 0，保持调用方的 > 0 更新判断及现有 API 不变。
     */
    fun compareVersions(a: String, b: String): Int {
        val left = parseVersion(a.removePrefix("v")) ?: return 0
        val right = parseVersion(b.removePrefix("v")) ?: return 0
        for (index in 0..2) {
            val result = compareNumeric(left.core[index], right.core[index])
            if (result != 0) return result
        }
        if (left.prerelease.isEmpty() || right.prerelease.isEmpty()) {
            return when {
                left.prerelease.isEmpty() && right.prerelease.isEmpty() -> 0
                left.prerelease.isEmpty() -> 1
                else -> -1
            }
        }
        for (index in 0 until minOf(left.prerelease.size, right.prerelease.size)) {
            val l = left.prerelease[index]
            val r = right.prerelease[index]
            val result = when {
                l.isNumeric() && r.isNumeric() -> compareNumeric(l, r)
                l.isNumeric() -> -1
                r.isNumeric() -> 1
                else -> l.compareTo(r)
            }
            if (result != 0) return result
        }
        return left.prerelease.size.compareTo(right.prerelease.size)
    }
}
