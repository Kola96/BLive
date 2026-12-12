package com.blive.tv.ui.main

import com.blive.tv.data.model.LiveRecommendResponse
import com.google.gson.Gson
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveRoomPagerTest {
    private val recommend = LiveFeedKey.Recommend
    private val allGames = LiveFeedKey.Partition(2, 0)
    private val subArea = LiveFeedKey.Partition(2, 86)

    @Test
    fun `decodes Bilibili continuation flag independently of page size`() {
        val gson = Gson()
        fun hasMore(data: String) = gson.fromJson(
            """{"code":0,"message":"0","data":$data}""", LiveRecommendResponse::class.java
        ).data?.hasMore

        assertEquals(1, hasMore("""{"list":[{"roomid":17}],"has_more":1}"""))
        assertEquals(0, hasMore("""{"list":[],"has_more":0}"""))
        assertEquals(null, hasMore("""{"list":[]}"""))
    }

    @Test
    fun `prefetches one page at a time through the last page and preserves room order`() = runTest {
        val pageTwo = CompletableDeferred<Result<LiveRoomPage>>()
        val feed = TestFeed(this) { _, number ->
            when (number) {
                1 -> page(true, 4, 2, 2, 0)
                2 -> pageTwo.await()
                3 -> page(false, 1)
                else -> error("Unexpected page $number")
            }
        }
        feed.pager.refresh(recommend, force = false)
        runCurrent()
        assertEquals(listOf(1), feed.pages(recommend))
        assertEquals(listOf(4L, 2L), feed.roomIds(recommend))
        val firstPage = feed.latest(recommend)
        assertFalse(firstPage.isAppending)
        assertFalse(feed.pager.loadMore(recommend, position = 0, prefetchDistance = 1, retry = false))

        assertTrue(feed.next(recommend, 1))
        runCurrent()
        val before = feed.latest(recommend)
        assertTrue(before.isAppending)
        assertEquals(LiveListState.Content, before.state)
        assertSame(firstPage.rooms, before.rooms)
        assertTrue(feed.next(recommend, 1, retry = true))
        assertSame(before, feed.latest(recommend))
        pageTwo.complete(page(true, 2, 3, 3))
        runCurrent()
        assertEquals(listOf(4L, 2L, 3L), feed.roomIds(recommend))
        assertFalse(feed.latest(recommend).isAppending)

        assertTrue(feed.next(recommend, 2))
        runCurrent()
        assertEquals(listOf(4L, 2L, 3L, 1L), feed.roomIds(recommend))
        assertFalse(feed.next(recommend, 3, retry = true))
        assertEquals(listOf(1, 2, 3), feed.pages(recommend))
    }

    @Test
    fun `skips overlapping pages and retries the failed page without clearing the grid`() = runTest {
        var attempts = 0
        val feed = TestFeed(this) { _, number ->
            when (number) {
                1, 2 -> page(true, 11)
                3 -> if (attempts++ == 0) Result.failure(IOException("offline")) else page(false, 12)
                else -> error("Unexpected page $number")
            }
        }
        feed.pager.refresh(allGames, force = false)
        runCurrent()
        val firstRooms = feed.latest(allGames).rooms

        assertTrue(feed.next(allGames, 0))
        runCurrent()
        assertEquals(LiveListState.Content, feed.latest(allGames).state)
        assertTrue(feed.latest(allGames).failed)
        assertFalse(feed.latest(allGames).isAppending)
        assertSame(firstRooms, feed.latest(allGames).rooms)
        assertFalse(feed.next(allGames, 0))
        assertTrue(feed.next(allGames, 0, retry = true))
        runCurrent()

        assertEquals(listOf(1, 2, 3, 3), feed.pages(allGames))
        assertEquals(listOf(11L, 12L), feed.roomIds(allGames))
        assertFalse(feed.next(allGames, 1, retry = true))
    }

    @Test
    fun `keeps the cursor when the server repeatedly reports more without supplying a new room`() = runTest {
        val feed = TestFeed(this) { _, number ->
            if (number <= 4) page(true, 1) else page(false, 2)
        }
        feed.pager.refresh(recommend, force = false)
        runCurrent()

        assertTrue(feed.next(recommend, 0))
        runCurrent()
        assertEquals(listOf(1, 2, 3, 4), feed.pages(recommend))
        assertFalse(feed.next(recommend, 0))
        assertTrue(feed.next(recommend, 0, retry = true))
        runCurrent()

        assertEquals(listOf(1, 2, 3, 4, 5), feed.pages(recommend))
        assertEquals(listOf(1L, 2L), feed.roomIds(recommend))
    }

    @Test
    fun `stops on an empty response when continuation metadata is absent`() = runTest {
        val feed = TestFeed(this) { _, number ->
            if (number == 1) page(null, 5) else page(null)
        }
        feed.pager.refresh(recommend, force = false)
        runCurrent()
        assertTrue(feed.next(recommend, 0))
        runCurrent()

        assertEquals(listOf(5L), feed.roomIds(recommend))
        assertFalse(feed.next(recommend, 0, retry = true))
        assertEquals(listOf(1, 2), feed.pages(recommend))
    }

    @Test
    fun `switching partitions cancels the old result and revisiting keeps cached pages`() = runTest {
        val delayed = CompletableDeferred<Result<LiveRoomPage>>()
        var oldAttempts = 0
        val feed = TestFeed(this) { key, number ->
            when {
                key == subArea -> page(false, 20)
                number == 1 -> page(true, 10)
                oldAttempts++ == 0 -> withContext(NonCancellable) { delayed.await() }
                else -> page(false, 12)
            }
        }
        feed.pager.refresh(allGames, force = false)
        runCurrent()
        assertTrue(feed.next(allGames, 0))
        runCurrent()

        feed.pager.cancel(allGames)
        feed.pager.refresh(subArea, force = false)
        delayed.complete(page(true, 99))
        runCurrent()
        assertEquals(listOf(20L), feed.roomIds(subArea))
        assertEquals(listOf(10L), feed.roomIds(allGames))

        feed.pager.refresh(allGames, force = false)
        runCurrent()
        assertTrue(feed.next(allGames, 0))
        runCurrent()
        assertEquals(listOf(1, 2, 2), feed.pages(allGames))
        assertEquals(listOf(10L, 12L), feed.roomIds(allGames))
        assertEquals(listOf(1), feed.pages(subArea))
    }

    @Test
    fun `forced refresh rejects an in-flight append and restarts from page one`() = runTest {
        val delayed = CompletableDeferred<Result<LiveRoomPage>>()
        var refreshCount = 0
        val feed = TestFeed(this) { _, number ->
            if (number == 1) {
                if (refreshCount++ == 0) page(true, 10) else page(false, 50)
            } else {
                withContext(NonCancellable) { delayed.await() }
            }
        }
        feed.pager.refresh(recommend, force = false)
        runCurrent()
        assertTrue(feed.next(recommend, 0))
        runCurrent()

        feed.pager.refresh(recommend, force = true)
        runCurrent()
        delayed.complete(page(true, 11))
        runCurrent()

        assertEquals(listOf(1, 2, 1), feed.pages(recommend))
        assertEquals(listOf(50L), feed.roomIds(recommend))
        assertFalse(feed.next(recommend, 0, retry = true))
    }

    @Test
    fun `reopening an expired feed starts over from page one`() = runTest {
        var now = 0L
        val feed = TestFeed(this, nowMillis = { now }) { _, number -> page(true, number.toLong()) }
        feed.pager.refresh(allGames, force = false)
        runCurrent()
        assertTrue(feed.next(allGames, 0))
        runCurrent()

        now += 10 * 60 * 1000L
        feed.pager.refresh(allGames, force = false)
        runCurrent()

        assertEquals(listOf(1, 2, 1), feed.pages(allGames))
        assertEquals(listOf(1L), feed.roomIds(allGames))
    }

    private class TestFeed(
        scope: CoroutineScope,
        nowMillis: () -> Long = System::currentTimeMillis,
        fetch: suspend (LiveFeedKey, Int) -> Result<LiveRoomPage>
    ) {
        private val requests = mutableListOf<Pair<LiveFeedKey, Int>>()
        private val updates = mutableMapOf<LiveFeedKey, LiveFeedUpdate>()
        val pager = LiveRoomPager(
            scope,
            fetchPage = { key, number ->
                requests += key to number
                fetch(key, number)
            },
            onUpdate = { key, update -> updates[key] = update },
            nowMillis = nowMillis
        )

        fun latest(key: LiveFeedKey) = updates.getValue(key)
        fun pages(key: LiveFeedKey) = requests.filter { it.first == key }.map { it.second }
        fun roomIds(key: LiveFeedKey) = latest(key).rooms.map { it.roomId }
        fun next(key: LiveFeedKey, position: Int, retry: Boolean = false) =
            pager.loadMore(key, position, prefetchDistance = 1, retry)
    }

    private fun page(hasMore: Boolean?, vararg ids: Long): Result<LiveRoomPage> = Result.success(
        LiveRoomPage(ids.map { id -> LiveRoom(id, "", "", "", roomTitle = "", areaName = "") }, hasMore)
    )
}
