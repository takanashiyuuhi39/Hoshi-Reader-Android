package moe.antimony.hoshi.features.reader.furigana

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterFuriganaCacheTest {
    @Test fun backgroundScanCannotEvictForegroundAndOversizedEntriesAreNotKept() {
        val cache = ChapterFuriganaCache(2)
        val page = byteArrayOf(1, 2)
        cache.get("current", false) { page }
        repeat(20) { cache.get("measurement$it", true) { byteArrayOf(3) } }
        assertSame(page, cache.get("current", false) { error("evicted") })
        cache.get("large", false) { ByteArray(3) }
        assertSame(page, cache.get("large", false) { page })
        assertSame(page, cache.get("current", false) { page })
    }

    @Test fun sameChapterJoinsButUnrelatedForegroundWorkCanProceed() {
        val cache = ChapterFuriganaCache()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        val page = byteArrayOf(1)
        try {
            val first = executor.submit<ByteArray> {
                cache.get("a", true) {
                    started.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                    page
                }
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            val second = executor.submit<ByteArray> { cache.get("a", false) { error("duplicated") } }
            assertSame(page, cache.get("b", false) { page })
            release.countDown()
            assertSame(page, first.get(5, TimeUnit.SECONDS))
            assertSame(page, second.get(5, TimeUnit.SECONDS))
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }
}
