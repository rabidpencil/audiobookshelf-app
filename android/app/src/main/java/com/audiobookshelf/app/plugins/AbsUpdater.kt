package com.audiobookshelf.app.plugins

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.audiobookshelf.app.BuildConfig
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject

/**
 * Updates the ABS Custom build in place: checks the latest GitHub release of the fork,
 * downloads its APK and hands it to Android's installer. Builds are signed with the same key,
 * so Android installs them over the current app and keeps its data.
 */
@CapacitorPlugin(name = "AbsUpdater")
class AbsUpdater : Plugin() {
  private val tag = "AbsUpdater"
  private val client =
          OkHttpClient.Builder()
                  .connectTimeout(20, TimeUnit.SECONDS)
                  .readTimeout(120, TimeUnit.SECONDS)
                  .build()

  private val releasesPageUrl
    get() = "https://github.com/${BuildConfig.UPDATE_REPO}/releases"

  @PluginMethod
  fun getBuildInfo(call: PluginCall) {
    val ret = JSObject()
    ret.put("currentBuild", BuildConfig.CUSTOM_BUILD_NUMBER)
    ret.put("releasesPageUrl", releasesPageUrl)
    call.resolve(ret)
  }

  @PluginMethod
  fun checkForUpdate(call: PluginCall) {
    val request =
            Request.Builder()
                    .url("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "ABS-Custom")
                    .build()

    client.newCall(request)
            .enqueue(
                    object : Callback {
                      override fun onFailure(c: Call, e: IOException) {
                        Log.e(tag, "checkForUpdate failed", e)
                        call.reject("Couldn't reach GitHub to check for updates")
                      }

                      override fun onResponse(c: Call, response: Response) {
                        response.use {
                          if (!it.isSuccessful) {
                            call.reject("GitHub returned ${it.code} when checking for updates")
                            return
                          }
                          try {
                            val release = JSONObject(it.body!!.string())
                            val tagName = release.optString("tag_name")
                            val latestBuild = Regex("""(\d+)$""").find(tagName)?.value?.toIntOrNull() ?: 0

                            var apkUrl: String? = null
                            val assets = release.optJSONArray("assets")
                            if (assets != null) {
                              for (i in 0 until assets.length()) {
                                val asset = assets.getJSONObject(i)
                                if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                                  apkUrl = asset.optString("browser_download_url")
                                  break
                                }
                              }
                            }

                            val currentBuild = BuildConfig.CUSTOM_BUILD_NUMBER
                            val ret = JSObject()
                            ret.put("currentBuild", currentBuild)
                            ret.put("latestBuild", latestBuild)
                            ret.put("updateAvailable", apkUrl != null && latestBuild > currentBuild)
                            ret.put("apkUrl", apkUrl)
                            ret.put("releaseUrl", release.optString("html_url", releasesPageUrl))
                            ret.put("releasesPageUrl", releasesPageUrl)
                            ret.put("notes", release.optString("body"))
                            call.resolve(ret)
                          } catch (e: Exception) {
                            Log.e(tag, "checkForUpdate: bad response", e)
                            call.reject("Couldn't read the update information from GitHub")
                          }
                        }
                      }
                    }
            )
  }

  /**
   * Downloads the APK at "url" and opens Android's installer for it. The first time, Android
   * needs permission for this app to install apps; then the settings screen is opened instead
   * and status "permission_needed" is returned so the user can allow it and try again.
   */
  @PluginMethod
  fun installUpdate(call: PluginCall) {
    val url = call.getString("url")
    if (url.isNullOrEmpty()) {
      call.reject("No download link")
      return
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
      val intent =
              Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      context.startActivity(intent)
      call.resolve(JSObject().put("status", "permission_needed"))
      return
    }

    val updatesDir = File(context.cacheDir, "updates")
    updatesDir.mkdirs()
    updatesDir.listFiles()?.forEach { it.delete() } // Remove older downloads
    val apkFile = File(updatesDir, "ABS-Custom.apk")

    val request = Request.Builder().url(url).header("User-Agent", "ABS-Custom").build()
    client.newCall(request)
            .enqueue(
                    object : Callback {
                      override fun onFailure(c: Call, e: IOException) {
                        Log.e(tag, "installUpdate: download failed", e)
                        call.reject("The download failed. Check your connection and try again.")
                      }

                      override fun onResponse(c: Call, response: Response) {
                        response.use {
                          if (!it.isSuccessful) {
                            call.reject("The download failed (GitHub returned ${it.code})")
                            return
                          }
                          try {
                            it.body!!.byteStream().use { input ->
                              apkFile.outputStream().use { output -> input.copyTo(output) }
                            }
                          } catch (e: Exception) {
                            Log.e(tag, "installUpdate: saving download failed", e)
                            apkFile.delete()
                            call.reject("The download failed. Check your connection and try again.")
                            return
                          }
                        }

                        Handler(Looper.getMainLooper()).post {
                          try {
                            val apkUri =
                                    FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            apkFile
                                    )
                            val intent =
                                    Intent(Intent.ACTION_VIEW)
                                            .setDataAndType(apkUri, "application/vnd.android.package-archive")
                                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                            call.resolve(JSObject().put("status", "installing"))
                          } catch (e: Exception) {
                            Log.e(tag, "installUpdate: couldn't open installer", e)
                            call.reject("Couldn't open the installer")
                          }
                        }
                      }
                    }
            )
  }

  @PluginMethod
  fun openUrl(call: PluginCall) {
    val url = call.getString("url") ?: releasesPageUrl
    try {
      context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
      call.resolve()
    } catch (e: Exception) {
      call.reject("Couldn't open $url")
    }
  }
}
