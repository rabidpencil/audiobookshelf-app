package com.audiobookshelf.app.player

import com.google.android.exoplayer2.ForwardingPlayer
import com.google.android.exoplayer2.Player

/**
 * Wraps the real player for the media session only (Android Auto, the media notification and
 * the lock screen). When the "chapter progress" setting is on and the book has chapters, it
 * reports the position and length of the current chapter instead of the current file, so
 * those controls show chapter progress. Seeks from those controls are converted back to book
 * time in MediaSessionCallback.onSeekTo. Everything else passes straight through.
 */
class ChapterProgressPlayer(
        player: Player,
        private val service: PlayerNotificationService
) : ForwardingPlayer(player) {

  private fun chapterPosition(bounds: Pair<Long, Long>): Long {
    val length = bounds.second - bounds.first
    return (service.getCurrentTime() - bounds.first).coerceIn(0L, length)
  }

  private fun chapterBuffered(bounds: Pair<Long, Long>): Long {
    val length = bounds.second - bounds.first
    val ahead = (super.getBufferedPosition() - super.getCurrentPosition()).coerceAtLeast(0L)
    return (chapterPosition(bounds) + ahead).coerceIn(0L, length)
  }

  override fun getCurrentPosition(): Long {
    val bounds = service.getChapterProgressBounds() ?: return super.getCurrentPosition()
    return chapterPosition(bounds)
  }

  override fun getContentPosition(): Long {
    val bounds = service.getChapterProgressBounds() ?: return super.getContentPosition()
    return chapterPosition(bounds)
  }

  override fun getBufferedPosition(): Long {
    val bounds = service.getChapterProgressBounds() ?: return super.getBufferedPosition()
    return chapterBuffered(bounds)
  }

  override fun getContentBufferedPosition(): Long {
    val bounds = service.getChapterProgressBounds() ?: return super.getContentBufferedPosition()
    return chapterBuffered(bounds)
  }

  override fun getDuration(): Long {
    val bounds = service.getChapterProgressBounds() ?: return super.getDuration()
    return bounds.second - bounds.first
  }

  override fun getContentDuration(): Long {
    val bounds = service.getChapterProgressBounds() ?: return super.getContentDuration()
    return bounds.second - bounds.first
  }
}
