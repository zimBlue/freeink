package com.freeink.app.update

import com.freeink.app.ble.FirmwareImage
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest

internal data class UpdateAsset(val url: URL, val size: Long, val sha256: String?)

internal data class FirmwareRelease(
    val version: String,
    val versionCode: Long,
    val crc32: Long,
    val asset: UpdateAsset,
)

internal data class AppRelease(val version: String, val versionCode: Long?, val asset: UpdateAsset) {
    fun isNewerThan(installedVersion: String, installedCode: Long): Boolean {
        versionCode?.let { return it > installedCode }
        val available = versionParts(version)
        val installed = versionParts(installedVersion)
        if (available == null || installed == null) return version != installedVersion
        return available.zip(installed).firstOrNull { (new, old) -> new != old }
            ?.let { (new, old) -> new > old } ?: false
    }

    private fun versionParts(version: String): List<Long>? {
        val parts = version.removePrefix("v").split('.')
        if (parts.size != 3) return null
        return parts.map { it.toLongOrNull()?.takeIf { number -> number >= 0 } ?: return null }
    }
}

internal object UpdateDownloads {
    private const val MAX_MANIFEST_SIZE = 1024L * 1024
    private const val MAX_APK_SIZE = 256L * 1024 * 1024
    private val SHA256 = Regex("[0-9a-fA-F]{64}")

    fun httpsUrl(value: String): URL {
        val uri = runCatching { URI(value.trim()) }.getOrNull()
        require(uri != null && uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank() && uri.userInfo == null
        ) { "请输入有效的 HTTPS 地址" }
        return uri.toURL()
    }

    suspend fun firmwareRelease(source: String, boardId: Int): FirmwareRelease = readJson(source) { json, base ->
        check(json.getInt("schemaVersion") == 1 && json.getInt("bootProtocol") == 1 &&
            json.getLong("appAddress") == FirmwareImage.APP_ADDRESS
        ) { "固件清单格式或升级协议不受支持" }
        val version = json.getString("version").takeIf { it.isNotBlank() } ?: error("固件清单缺少版本")
        val versionCode = json.getLong("versionCode")
        check(versionCode in 1..0xFFFFFFFFL) { "固件清单中的版本号无效" }
        val boardName = "ZKC${boardId}V"
        val board = json.getJSONObject("boards").optJSONObject(boardName)
            ?: error("固件清单没有 $boardName 的镜像")
        check(board.getInt("boardId") == boardId) { "固件清单的板型不匹配" }
        val crc = board.getLong("crc32")
        check(crc in 0..0xFFFFFFFFL) { "固件清单的 CRC32 无效" }
        FirmwareRelease(version, versionCode, crc, manifestAsset(board, base, FirmwareImage.MAX_SIZE.toLong()))
    }

    suspend fun downloadFirmware(
        release: FirmwareRelease,
        onProgress: (Int) -> Unit,
    ): FirmwareImage {
        val body = ByteArrayOutputStream(release.asset.size.toInt())
        download(release.asset, body, onProgress)
        val image = FirmwareImage.read(body.toByteArray().inputStream())
        check(image.versionCode == release.versionCode && image.crc32 == release.crc32) {
            "固件镜像与清单的版本或 CRC32 不一致"
        }
        return image
    }

    suspend fun appRelease(source: String): AppRelease = readJson(source) { json, base ->
        if (json.has("tag_name")) {
            githubAppRelease(json, base)
        } else {
            check(json.getInt("schemaVersion") == 1) { "应用更新清单格式不受支持" }
            val version = json.getString("version")
            val code = json.getLong("versionCode")
            check(version.isNotBlank() && code > 0) { "应用更新清单的版本无效" }
            AppRelease(version, code, manifestAsset(json, base, MAX_APK_SIZE))
        }
    }

    private fun githubAppRelease(json: JSONObject, base: URL): AppRelease {
        val version = json.getString("tag_name").removePrefix("v")
        check(version.isNotBlank()) { "GitHub Release 缺少版本" }
        val assets = json.getJSONArray("assets")
        val apkAssets = (0 until assets.length())
            .map { assets.getJSONObject(it) }
            .filter { it.getString("name").endsWith(".apk", ignoreCase = true) && it.optString("state") == "uploaded" }
        val asset = apkAssets.firstOrNull { it.getString("name").equals("FreeInk-$version.apk", ignoreCase = true) }
            ?: apkAssets.singleOrNull()
            ?: error("GitHub Release 中未找到唯一的 FreeInk APK")
        val size = asset.getLong("size")
        val digest = if (asset.isNull("digest")) null else asset.getString("digest").removePrefix("sha256:")
        return AppRelease(
            version = version,
            versionCode = null,
            asset = checkedAsset(base, asset.getString("browser_download_url"), size, digest, MAX_APK_SIZE),
        )
    }

    private fun manifestAsset(json: JSONObject, base: URL, limit: Long): UpdateAsset =
        checkedAsset(base, json.getString("url"), json.getLong("size"), json.getString("sha256"), limit)

    private fun checkedAsset(base: URL, path: String, size: Long, sha256: String?, limit: Long): UpdateAsset {
        check(size in 1..limit) { "更新清单的文件大小无效" }
        check(sha256 == null || SHA256.matches(sha256)) { "更新清单的 SHA-256 无效" }
        val reference = URI(path)
        val resolved = base.toURI().resolve(reference)
        // A relative asset listed by the GitHub Contents API is from the same ref as its manifest.
        val url = if (!reference.isAbsolute && reference.rawAuthority == null &&
            base.isGitHubContents() && !base.query.isNullOrEmpty() && resolved.rawQuery == null
        ) {
            "$resolved?${base.query}"
        } else {
            resolved.toString()
        }
        return UpdateAsset(httpsUrl(url), size, sha256?.lowercase())
    }

    suspend fun download(asset: UpdateAsset, output: OutputStream, onProgress: (Int) -> Unit) {
        get(asset.url) { _, input ->
            val hash = asset.sha256?.let { MessageDigest.getInstance("SHA-256") }
            var lastPercent = -1
            val size = copy(input, output, asset.size) { buffer, length, total ->
                hash?.update(buffer, 0, length)
                val percent = (total * 100 / asset.size).toInt()
                if (percent != lastPercent) {
                    lastPercent = percent
                    onProgress(percent)
                }
            }
            check(size == asset.size) { "下载的文件大小与清单不一致" }
            if (hash != null) {
                val actual = hash.digest().joinToString("") { "%02x".format(it) }
                check(actual == asset.sha256) { "下载的文件未通过 SHA-256 校验" }
            }
        }
    }

    private suspend fun <T> readJson(source: String, parse: (JSONObject, URL) -> T): T =
        get(httpsUrl(source)) { base, input ->
            val body = ByteArrayOutputStream()
            copy(input, body, MAX_MANIFEST_SIZE) { _, _, _ -> }
            val json = JSONObject(body.toString("UTF-8"))
            parse(json, base)
        }

    private suspend fun copy(
        input: InputStream,
        output: OutputStream,
        limit: Long,
        onChunk: (ByteArray, Int, Long) -> Unit,
    ): Long {
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) return total
            total += count
            check(total <= limit) { "服务器返回的文件超过预期大小" }
            output.write(buffer, 0, count)
            onChunk(buffer, count, total)
        }
    }

    private suspend fun <T> get(url: URL, read: suspend (URL, InputStream) -> T): T {
        var next = url
        repeat(6) {
            currentCoroutineContext().ensureActive()
            val connection = next.openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("User-Agent", "FreeInk-Android")
            if (next.isGitHubContents()) {
                connection.setRequestProperty("Accept", "application/vnd.github.raw+json")
            }
            try {
                val status = connection.responseCode
                if (status in listOf(301, 302, 303, 307, 308)) {
                    val location = connection.getHeaderField("Location") ?: error("更新服务器返回了无效的跳转")
                    next = httpsUrl(next.toURI().resolve(location).toString())
                } else {
                    check(status == HttpURLConnection.HTTP_OK) { "更新服务器返回 HTTP $status" }
                    return connection.inputStream.use { read(next, it) }
                }
            } finally {
                connection.disconnect()
            }
        }
        error("更新服务器跳转次数过多")
    }

    private fun URL.isGitHubContents(): Boolean =
        host.equals("api.github.com", ignoreCase = true) && path.startsWith("/repos/") && "/contents/" in path
}
