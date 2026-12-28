package com.freeink.app.update

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.freeink.app.BuildConfig
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class DownloadedApp(val file: File, val version: String)

internal object AppUpdates {
    suspend fun download(context: Context, release: AppRelease, onProgress: (Int) -> Unit): DownloadedApp? {
        val dir = File(context.cacheDir, "app-updates")
        check(dir.isDirectory || dir.mkdirs()) { "无法写入应用下载目录" }
        val pending = File.createTempFile("freeink-", ".apk", dir)
        try {
            pending.outputStream().use { UpdateDownloads.download(release.asset, it, onProgress) }
            val archive = context.packageManager.getPackageArchiveInfo(pending.path, 0)
                ?: error("下载文件不是可安装的 APK")
            check(archive.packageName == context.packageName) { "下载的 APK 不属于 FreeInk" }
            @Suppress("DEPRECATION")
            val versionCode = if (Build.VERSION.SDK_INT >= 28) archive.longVersionCode else archive.versionCode.toLong()
            check(release.versionCode == null || release.versionCode == versionCode) {
                "APK 的版本号与更新清单不一致"
            }
            if (versionCode <= BuildConfig.VERSION_CODE.toLong()) return null
            val apk = File(dir, "FreeInk-$versionCode.apk")
            Files.move(pending.toPath(), apk.toPath(), StandardCopyOption.REPLACE_EXISTING)
            return DownloadedApp(apk, archive.versionName ?: release.version)
        } finally {
            pending.delete()
        }
    }

    fun installIntent(context: Context, app: DownloadedApp): Intent {
        check(app.file.isFile) { "下载的 APK 已被清理，请重新检查更新" }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", app.file)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
