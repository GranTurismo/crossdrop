package com.crossdrop

import com.crossdrop.backup.ArrivalNotices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

class ArrivalNoticesTest {
    private val scope = CoroutineScope(Dispatchers.Default)
    private val said = CopyOnWriteArrayList<ArrivalNotices.Notice>()
    private val notices = ArrivalNotices(scope, gapMs = 400) { said += it }
    @After fun stop() = scope.cancel()
    private fun f(vararg n: String) = n.map { File("/backup/Pixel/$it") }

    @Test fun theFirstPhotoIsSaidAtOnceTheRestTogether() = runBlocking {
        notices.arrived("a", "Pixel", f("Screenshot_1.png"), more = false)
        assertEquals(1, said.size)
        assertTrue(said[0].screenshot); assertEquals("New screenshot from Pixel", said[0].title); assertEquals("Screenshot_1.png", said[0].newest.name)
        for (i in 1..29) notices.arrived("a", "Pixel", f("PXL_$i.jpg"), more = false)
        assertEquals("quiet for now", 1, said.size)
        delay(700)
        assertEquals(2, said.size)
        assertEquals("29 new photos and videos from Pixel", said[1].title)
        delay(500)       // nothing came: the next one is said at once again
        notices.arrived("a", "Pixel", f("PXL_30.jpg"), more = false)
        assertEquals(listOf(1, 29, 1), said.map { it.files })
        assertEquals("New photo from Pixel", said[2].title)
    }

    @Test fun aLongBackupIsOneMessageAtItsEnd() = runBlocking {
        repeat(5) { b -> notices.arrived("a", "Pixel", f("a$b.jpg", "b$b.jpg"), more = b < 4) }
        assertEquals(listOf(10), said.map { it.files })
        // The last batch was filed together with the one before it: still one message, with everything.
        notices.arrived("b", "Galaxy", f("a.jpg", "b.jpg", "c.jpg"), more = true)
        notices.arrived("b", "Galaxy", emptyList(), more = false)
        assertEquals(listOf(10, 3), said.map { it.files })
    }

    @Test fun nothingNewNothingSaidAndPhonesDontSilenceEachOther() = runBlocking {
        notices.arrived("a", "Pixel", emptyList(), more = false)
        assertEquals(0, said.size)
        notices.arrived("a", "Pixel", f("1.jpg"), more = false); notices.arrived("b", "Galaxy", f("2.jpg"), more = false)
        assertEquals(listOf("Pixel", "Galaxy"), said.map { it.phone })
    }
}
