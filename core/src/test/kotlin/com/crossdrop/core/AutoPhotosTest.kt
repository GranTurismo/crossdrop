package com.crossdrop.core

import com.crossdrop.core.backup.AutoMode
import com.crossdrop.core.backup.AutoPhotos
import com.crossdrop.core.backup.AutoRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoPhotosTest {
    private val cam = "DCIM/Camera/"
    private val shots = "Pictures/Screenshots/"

    @Test fun knowsScreenshotsAndCameraPhotosOnEveryMaker() {
        for (f in listOf("Pictures/Screenshots/", "DCIM/Screenshots/", "Pictures/Screenshot/", "DCIM/screenshots/")) assertTrue(f, AutoPhotos.isScreenshot(f, "x.png"))
        assertTrue(AutoPhotos.isScreenshot(null, "Screenshot_20261225-101500.png"))
        assertFalse(AutoPhotos.isScreenshot(cam, "PXL_20261225.jpg"))
        assertFalse(AutoPhotos.isScreenshot("Pictures/My Screenshots of 2020 trip/", "a.jpg"))
        for (f in listOf("DCIM/Camera/", "DCIM/100ANDRO/", "DCIM/", "dcim/GCam/")) assertTrue(f, AutoPhotos.isCamera(f, "a.jpg"))
        assertTrue("saved straight into Pictures", AutoPhotos.isCamera("Pictures/", "IMG_20261225_202142.jpg"))
        assertTrue(AutoPhotos.isCamera("Movies/", "VID_20261225_202142.mp4"))
        for ((f, n) in listOf("Pictures/" to "IMG-20261225-WA0001.jpg", "Pictures/" to "cat.jpg", "Pictures/Instagram/" to "IMG_20261225_202142.jpg", "Download/" to "IMG_20261225_202142.jpg"))
            assertFalse("$f$n", AutoPhotos.isCamera(f, n))
        for (f in listOf("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/", "Pictures/DCIM/", "Download/", "DCIMx/", null)) assertFalse("$f", AutoPhotos.isCamera(f, "a.jpg"))
    }

    @Test fun newMeansFromTheMomentItWasChosen() {
        val r = AutoRule(AutoMode.NOTHING).switchTo(AutoMode.NEW, 1_000)
        assertTrue(r.covers(cam, "a.jpg", 1_000)); assertTrue(r.covers(shots, "s.png", 2_000))
        assertFalse("old photo", r.covers(cam, "a.jpg", 999))
        assertFalse("chat app", r.covers("Android/media/com.whatsapp/", "IMG-WA.jpg", 2_000))
        val s = AutoRule(AutoMode.EVERYTHING).switchTo(AutoMode.SCREENSHOTS, 5_000)
        assertTrue(s.covers(shots, "s.png", 5_001)); assertFalse(s.covers(cam, "a.jpg", 5_001)); assertFalse(s.covers(shots, "s.png", 4_000))
    }

    @Test fun changingTheChoiceDropsNothingThatStillWaits() {
        val shotsOnly = AutoRule(AutoMode.NOTHING).switchTo(AutoMode.SCREENSHOTS, 1_000)
        val all = shotsOnly.switchTo(AutoMode.NEW, 5_000)
        assertTrue("a waiting screenshot", all.covers(shots, "s.png", 2_000))
        assertFalse("camera photos only from the switch on", all.covers(cam, "a.jpg", 2_000))
        assertTrue(all.covers(cam, "a.jpg", 6_000))
        assertEquals("choosing the same again changes nothing", all, all.switchTo(AutoMode.NEW, 9_000))
        // Everything / Nothing in between: "from now on" starts over.
        assertFalse(all.switchTo(AutoMode.NOTHING, 9_000).switchTo(AutoMode.NEW, 10_000).covers(shots, "s.png", 6_000))
    }

    @Test fun manualBackupsSeeTheWholeLibrary() {
        assertTrue(AutoRule(AutoMode.NOTHING).covers("Download/", "x.jpg", 1)); assertTrue(AutoRule(AutoMode.EVERYTHING).covers(null, "x.jpg", 1))
        assertFalse(AutoRule(AutoMode.NOTHING).automatic)
    }

    @Test fun waitsForTheCameraToFinish() {
        val now = 1_000_000_000L
        assertEquals(8_000, AutoPhotos.settleMs(now / 1000, now, screenshot = false))
        assertEquals(3_000, AutoPhotos.settleMs(now / 1000 - 5, now, screenshot = false))
        assertEquals(0, AutoPhotos.settleMs(now / 1000 - 8, now, screenshot = false))
        assertEquals(500, AutoPhotos.settleMs(now / 1000 - 1, now, screenshot = true))
        assertEquals("a clock that is off never blocks a photo", 0, AutoPhotos.settleMs(now / 1000 + 3_600, now, screenshot = false))
    }

    @Test fun triesLessOftenWhileTheComputerIsAway() =
        assertEquals(listOf(5L, 10L, 20L, 40L, 60L, 60L), listOf(0, 1, 2, 3, 4, 40).map(AutoPhotos::retryMinutes))
}
