package com.audiobookshelf.app.player

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import com.audiobookshelf.app.BuildConfig
import com.audiobookshelf.app.device.DeviceManager
import com.bumptech.glide.Glide
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.TimeUnit

/**
 * Serves cover art to Android Auto / Android Automotive as content:// URIs.
 *
 * Android Auto only loads artwork from local URIs (content:// or android.resource://), so
 * http(s) cover URLs from the server, and non-exported FileProvider URIs for downloaded
 * items, show up as blank tiles (e.g. the media card in the split-screen layout and
 * browse lists). See https://developer.android.com/training/cars/media/create-media-browser/media-artwork
 *
 * URIs only identify an item, never a raw URL or file path, so this exported provider
 * can only ever hand out cover images:
 *   content://<applicationId>.artwork/server/<libraryItemId>
 *   content://<applicationId>.artwork/local/<localLibraryItemId>
 */
class ArtworkProvider : ContentProvider() {
  companion object {
    private const val TAG = "ArtworkProvider"
    private const val DOWNLOAD_TIMEOUT_SECONDS = 30L
    private const val CACHE_MAX_AGE_MS = 6L * 60 * 60 * 1000 // refresh server covers every 6h
    private val ID_REGEX = Regex("^[A-Za-z0-9_.-]{1,128}$")

    val authority: String
      get() = "${BuildConfig.APPLICATION_ID}.artwork"

    fun serverCoverUri(libraryItemId: String): Uri =
      Uri.Builder()
        .scheme(ContentResolver.SCHEME_CONTENT)
        .authority(authority)
        .appendPath("server")
        .appendPath(libraryItemId)
        .build()

    fun localCoverUri(localLibraryItemId: String): Uri =
      Uri.Builder()
        .scheme(ContentResolver.SCHEME_CONTENT)
        .authority(authority)
        .appendPath("local")
        .appendPath(localLibraryItemId)
        .build()

    fun isArtworkUri(uri: Uri?): Boolean = uri?.authority == authority
  }

  override fun onCreate() = true

  override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
    val segments = uri.pathSegments
    if (segments.size != 2 || !ID_REGEX.matches(segments[1])) {
      throw FileNotFoundException("Invalid artwork uri $uri")
    }
    return try {
      when (segments[0]) {
        "server" -> openServerCover(segments[1])
        "local" -> openLocalCover(segments[1])
        else -> throw FileNotFoundException("Invalid artwork uri $uri")
      }
    } catch (e: FileNotFoundException) {
      throw e
    } catch (e: Exception) {
      Log.e(TAG, "Failed to open artwork $uri", e)
      throw FileNotFoundException("Failed to open artwork $uri")
    }
  }

  private fun openServerCover(libraryItemId: String): ParcelFileDescriptor {
    val ctx = context ?: throw FileNotFoundException("No context")
    val dir = File(ctx.cacheDir, "aa_artwork").apply { mkdirs() }
    val file = File(dir, "$libraryItemId.img")
    val isFresh = file.exists() && System.currentTimeMillis() - file.lastModified() < CACHE_MAX_AGE_MS

    // Never download on the main thread; serve a stale copy if there is one
    val onMainThread = Looper.myLooper() == Looper.getMainLooper()
    if (!isFresh && !onMainThread) {
      val serverAddress = DeviceManager.serverAddress
      if (serverAddress.isNotEmpty()) {
        val url = if (DeviceManager.isServerVersionGreaterThanOrEqualTo("2.17.0")) {
          "$serverAddress/api/items/$libraryItemId/cover"
        } else {
          "$serverAddress/api/items/$libraryItemId/cover?token=${DeviceManager.token}"
        }
        try {
          val downloaded = Glide.with(ctx)
            .asFile()
            .load(url)
            .submit()
            .get(DOWNLOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS)
          downloaded.copyTo(file, overwrite = true)
        } catch (e: Exception) {
          Log.e(TAG, "Failed to download cover for $libraryItemId", e)
        }
      }
    }

    if (!file.exists()) throw FileNotFoundException("Cover not available for $libraryItemId")
    return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
  }

  private fun openLocalCover(localLibraryItemId: String): ParcelFileDescriptor {
    val ctx = context ?: throw FileNotFoundException("No context")
    val coverContentUrl = DeviceManager.dbManager.getLocalLibraryItem(localLibraryItemId)?.coverContentUrl
      ?: throw FileNotFoundException("No local cover for $localLibraryItemId")
    val coverUri = Uri.parse(coverContentUrl)
    return if (coverUri.scheme == ContentResolver.SCHEME_FILE) {
      ParcelFileDescriptor.open(File(coverUri.path!!), ParcelFileDescriptor.MODE_READ_ONLY)
    } else {
      ctx.contentResolver.openFileDescriptor(coverUri, "r")
        ?: throw FileNotFoundException("Cannot open local cover for $localLibraryItemId")
    }
  }

  override fun getType(uri: Uri): String = "image/*"
  override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
  override fun insert(uri: Uri, values: ContentValues?): Uri? = null
  override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0
  override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
}
