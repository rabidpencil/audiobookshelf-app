package com.audiobookshelf.app.player

import android.os.Bundle
import android.os.ResultReceiver
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.ext.mediasession.MediaSessionConnector

/**
 * ABS Custom: shows the book's chapters as the media session queue, so Android Auto's queue
 * list shows chapters instead of a single entry for the whole book. Tapping a chapter jumps
 * to it. Books without chapters show their files (or the book) as before.
 */
class ChapterQueueNavigator(
        private val mediaSession: MediaSessionCompat,
        private val service: PlayerNotificationService
) : MediaSessionConnector.QueueNavigator {
  private var publishedSessionId: String? = null

  /** Publish the queue for the current playback session (once per session). */
  fun publishQueue() {
    val session = service.currentPlaybackSession
    if (session == null) {
      if (publishedSessionId != null) {
        mediaSession.setQueue(null)
        publishedSessionId = null
      }
      return
    }
    if (publishedSessionId == session.id) return
    publishedSessionId = session.id

    val chapters = session.chapters
    val items =
            if (chapters.size > 1) {
              chapters.mapIndexed { index, chapter ->
                val title = chapter.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Chapter ${index + 1}"
                val description =
                        MediaDescriptionCompat.Builder()
                                .setMediaId("chapter_$index")
                                .setTitle(title)
                                .setSubtitle(formatDuration(chapter.endMs - chapter.startMs))
                                .build()
                MediaSessionCompat.QueueItem(description, index.toLong())
              }
            } else {
              listOf(
                      MediaSessionCompat.QueueItem(
                              MediaDescriptionCompat.Builder()
                                      .setMediaId("book")
                                      .setTitle(session.displayTitle)
                                      .setSubtitle(session.displayAuthor)
                                      .build(),
                              0L
                      )
              )
            }
    mediaSession.setQueue(items)
    mediaSession.setQueueTitle(session.displayTitle)
  }

  private fun currentChapterIndex(): Int {
    val session = service.currentPlaybackSession ?: return -1
    if (session.chapters.size <= 1) return 0
    val chapter = service.getCurrentBookChapter() ?: return -1
    return session.chapters.indexOfFirst { it.startMs == chapter.startMs }
  }

  override fun getSupportedQueueNavigatorActions(player: Player): Long {
    var actions =
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
                    PlaybackStateCompat.ACTION_PLAY or
                    PlaybackStateCompat.ACTION_PAUSE
    if ((service.currentPlaybackSession?.chapters?.size ?: 0) > 1) {
      actions = actions or PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM
    }
    return actions
  }

  override fun onTimelineChanged(player: Player) {
    publishQueue()
  }

  override fun onCurrentMediaItemIndexChanged(player: Player) {}

  override fun getActiveQueueItemId(player: Player?): Long {
    val index = currentChapterIndex()
    return if (index >= 0) index.toLong() else MediaSessionCompat.QueueItem.UNKNOWN_ID.toLong()
  }

  override fun onSkipToPrevious(player: Player) {}

  override fun onSkipToQueueItem(player: Player, id: Long) {
    service.skipToChapter(id.toInt())
  }

  override fun onSkipToNext(player: Player) {}

  override fun onCommand(
          player: Player,
          command: String,
          extras: Bundle?,
          cb: ResultReceiver?
  ): Boolean = false

  private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
  }
}
