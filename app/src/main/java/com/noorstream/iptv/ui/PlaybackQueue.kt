package com.noorstream.iptv.ui

import com.noorstream.iptv.data.model.StreamItem

/**
 * In-memory playback queue to avoid Android Binder 1MB Intent TransactionTooLargeException
 * when zapping through playlists with thousands of channels.
 */
object PlaybackQueue {
    var items: List<StreamItem> = emptyList()
    var currentIndex: Int = 0

    fun setQueue(list: List<StreamItem>, startIndex: Int) {
        items = list
        currentIndex = startIndex.coerceIn(0, (list.size - 1).coerceAtLeast(0))
    }

    fun current(): StreamItem? = items.getOrNull(currentIndex)

    fun next(): StreamItem? {
        if (items.isEmpty()) return null
        currentIndex = (currentIndex + 1) % items.size
        return items[currentIndex]
    }

    fun previous(): StreamItem? {
        if (items.isEmpty()) return null
        currentIndex = if (currentIndex - 1 < 0) items.size - 1 else currentIndex - 1
        return items[currentIndex]
    }

    fun updateFavoriteAt(index: Int, favorite: Boolean) {
        if (index in items.indices) {
            val mutable = items.toMutableList()
            mutable[index] = mutable[index].copy(isFavorite = favorite)
            items = mutable
        }
    }
}
