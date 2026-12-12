package com.blive.tv.ui.main

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal sealed interface LiveFeedKey {
    object Recommend : LiveFeedKey
    data class Partition(val parentAreaId: Int, val areaId: Int) : LiveFeedKey
}

internal data class LiveRoomPage(val rooms: List<LiveRoom>, val hasMore: Boolean?)

internal data class LiveFeedUpdate(
    val state: LiveListState,
    val rooms: List<LiveRoom> = emptyList(),
    val failed: Boolean = false,
    val isAppending: Boolean = false
)

// Accessed from the ViewModel's main-thread scope.
internal class LiveRoomPager(
    private val scope: CoroutineScope,
    private val fetchPage: suspend (LiveFeedKey, Int) -> Result<LiveRoomPage>,
    private val onUpdate: (LiveFeedKey, LiveFeedUpdate) -> Unit,
    private val nowMillis: () -> Long = System::currentTimeMillis
) {
    private data class Feed(
        val refreshedAt: Long,
        val rooms: List<LiveRoom> = emptyList(),
        val nextPage: Int? = 1,
        val retryRequired: Boolean = false
    ) {
        fun append(pageNumber: Int, page: LiveRoomPage): Feed {
            val seen = rooms.mapTo(HashSet()) { it.roomId }
            val newRooms = page.rooms.filter { it.roomId > 0 && seen.add(it.roomId) }
            val hasNext = page.hasMore ?: newRooms.isNotEmpty()
            return copy(
                rooms = if (newRooms.isEmpty()) rooms else rooms + newRooms,
                nextPage = if (hasNext) pageNumber + 1 else null,
                retryRequired = false
            )
        }
    }

    private val feeds = mutableMapOf<LiveFeedKey, Feed>()
    private val requests = mutableMapOf<LiveFeedKey, Job>()

    fun refresh(key: LiveFeedKey, force: Boolean) {
        if (!force && requests[key]?.isActive == true) return

        val cached = feeds[key]?.takeIf { !force && nowMillis() - it.refreshedAt < CACHE_DURATION_MS }
        if (cached != null && (cached.rooms.isNotEmpty() || cached.nextPage == null)) {
            publish(key, cached)
            return
        }

        cancel(key)
        feeds.remove(key)
        onUpdate(key, LiveFeedUpdate(LiveListState.Loading))
        requestPages(key, cached ?: Feed(refreshedAt = nowMillis()))
    }

    fun loadMore(key: LiveFeedKey, position: Int, prefetchDistance: Int, retry: Boolean): Boolean {
        val feed = feeds[key] ?: return false
        if (feed.nextPage == null || position !in feed.rooms.indices ||
            feed.rooms.size - position > prefetchDistance
        ) return false

        if (requests[key]?.isActive == true) return true
        if (feed.retryRequired && !retry) return false

        requestPages(key, feed)
        return true
    }

    fun cancel(key: LiveFeedKey) {
        requests.remove(key)?.cancel()
    }

    fun clear() {
        requests.values.forEach { it.cancel() }
        requests.clear()
        feeds.clear()
    }

    private fun requestPages(key: LiveFeedKey, feed: Feed) {
        val request = scope.launch(start = CoroutineStart.LAZY) {
            if (feed.rooms.isNotEmpty()) {
                publish(key, feed, isAppending = true)
            }
            var updated = feed
            // Follow explicit has_more across overlapping pages, but yield to another user action
            // if the server keeps returning pages without a new room.
            repeat(MAX_PAGES_WITHOUT_NEW_ROOMS) {
                val pageNumber = checkNotNull(updated.nextPage)
                val result = fetchPage(key, pageNumber)
                ensureActive()
                val page = result.getOrNull()
                if (page == null) {
                    finish(key, updated.copy(retryRequired = true))
                    return@launch
                }

                updated = updated.append(pageNumber, page)
                if (updated.rooms.size > feed.rooms.size || updated.nextPage == null) {
                    finish(key, updated)
                    return@launch
                }
            }
            finish(key, updated.copy(retryRequired = true))
        }
        requests[key] = request
        request.start()
    }

    private fun finish(key: LiveFeedKey, feed: Feed) {
        feeds[key] = feed
        publish(key, feed, failed = feed.retryRequired)
    }

    private fun publish(
        key: LiveFeedKey,
        feed: Feed,
        failed: Boolean = false,
        isAppending: Boolean = false
    ) {
        val state = when {
            feed.rooms.isNotEmpty() -> LiveListState.Content
            feed.retryRequired -> LiveListState.Error
            else -> LiveListState.Empty
        }
        onUpdate(key, LiveFeedUpdate(state, feed.rooms, failed, isAppending))
    }

    private companion object {
        const val CACHE_DURATION_MS = 10 * 60 * 1000L
        const val MAX_PAGES_WITHOUT_NEW_ROOMS = 3
    }
}
