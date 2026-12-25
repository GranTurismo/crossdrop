package com.crossdrop

import com.crossdrop.platform.LoginItem
import com.crossdrop.platform.Platform
import com.crossdrop.platform.SingleInstance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** "Start when you log in", on every desktop system, against a throw-away home folder and a made-up registry. */
class LoginItemTest {
    private val home = Files.createTempDirectory("crossdrop-login").toFile()
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @After fun tearDown() { home.deleteRecursively() }

    private fun item(p: Platform, launcher: String?, env: Map<String, String> = emptyMap(), run: (List<String>) -> String? = { error("no commands here: $it") }) =
        LoginItem(scope, p, home, launcher, env::get, run)

    @Test fun macOpensTheAppThroughLaunchServicesAndOnlyFromALastingPlace() {
        val app = "/Applications/Cross & Drop.app"
        val it = item(Platform.MAC, "$app/Contents/MacOS/CrossDrop")
        assertEquals(LoginItem.Mode.TOGGLE, it.mode)
        it.refresh(); assertFalse("off until switched on", it.enabled.value)
        it.apply(true); assertTrue(it.enabled.value)
        val plist = File(home, "Library/LaunchAgents/com.crossdrop.desktop.login.plist")
        if (File("/usr/bin/plutil").canExecute()) {
            fun ask(vararg a: String) = ProcessBuilder("/usr/bin/plutil", *a, plist.path).redirectErrorStream(true).start()
                .let { p -> p.inputStream.bufferedReader().readText().trim().also { assertEquals(it, 0, p.waitFor()) } }
            ask("-lint")
            assertEquals("""["\/usr\/bin\/open","-g","\/Applications\/Cross & Drop.app","--args","--hidden"]""",
                ask("-extract", "ProgramArguments", "json", "-o", "-"))
        }
        it.apply(false); assertFalse(plist.exists()); assertFalse(it.enabled.value)

        for (l in listOf(null, "/Volumes/CrossDrop/CrossDrop.app/Contents/MacOS/CrossDrop", "/usr/bin/java",
            "/private/var/folders/x/AppTranslocation/1/d/CrossDrop.app/Contents/MacOS/CrossDrop")) assertNull(l, item(Platform.MAC, l).mode)
    }

    @Test fun anAppThatMovedRepairsItsEntryAtTheNextLaunch() {
        for ((p, a, b) in listOf(
            Triple(Platform.MAC, "/Applications/CrossDrop.app/Contents/MacOS/CrossDrop", "/Users/me/Apps/CrossDrop.app/Contents/MacOS/CrossDrop"),
            Triple(Platform.LINUX, "/opt/crossdrop/bin/CrossDrop", "/home/me/CrossDrop/bin/CrossDrop"),
        )) {
            item(p, a).apply(true)
            val moved = item(p, b)
            moved.refresh()
            assertTrue(moved.enabled.value)
            assertTrue(moved.entry().readText().contains(b.substringBefore("/Contents")))
            assertFalse(moved.entry().readText().contains(a.substringBefore("/Contents")))
        }
    }

    @Test fun linuxWritesAnAutostartEntryTheDesktopUnderstands() {
        val it = item(Platform.LINUX, "/opt/crossdrop/bin/CrossDrop")
        it.apply(true)
        val f = File(home, ".config/autostart/crossdrop.desktop")
        assertTrue(f.readLines().containsAll(listOf("[Desktop Entry]", "Type=Application", "Exec=/opt/crossdrop/bin/CrossDrop --hidden")))
        // Switched off in GNOME Tweaks or KDE's autostart page: ours shows it as off, and doesn't switch it back on.
        f.writeText(f.readText().replace("enabled=true", "enabled=false"))
        val again = item(Platform.LINUX, "/opt/crossdrop/bin/CrossDrop")
        again.refresh()
        assertFalse(again.enabled.value)
        assertTrue(f.readText().contains("enabled=false"))

        val xdg = File(home, "conf").path
        assertEquals(File(xdg, "autostart/crossdrop.desktop"), item(Platform.LINUX, "/x", mapOf("XDG_CONFIG_HOME" to xdg)).entry())
        // A Flatpak's own XDG_CONFIG_HOME is inside its sandbox, and its launcher path means nothing outside it.
        val flat = item(Platform.LINUX, "/app/crossdrop/bin/CrossDrop", mapOf("XDG_CONFIG_HOME" to xdg, "FLATPAK_ID" to "dev.gtgroup.CrossDrop"))
        assertEquals(f, flat.entry())
        assertTrue(flat.content().contains("Exec=flatpak run dev.gtgroup.CrossDrop --hidden\n"))
    }

    @Test fun execLinesAreQuotedTheWayTheSpecSays() {
        assertEquals("/opt/a-b/x", LoginItem.quoteExec("/opt/a-b/x"))
        assertEquals("\"/home/my apps/x\"", LoginItem.quoteExec("/home/my apps/x"))
        assertEquals("\"/a/50%%/x\"", LoginItem.quoteExec("/a/50%/x"))
        assertEquals("\"/a/\\\\\$b/x\"", LoginItem.quoteExec("/a/\$b/x"))
    }

    /** reg.exe and PowerShell, as far as CrossDrop uses them. */
    private class Registry {
        var run: String? = null
        var approved: String? = null
        val scripts = ArrayList<String>()
        fun answer(c: List<String>): String? = when (c[0]) {
            "reg" -> if ("StartupApproved" in c[2]) approved?.let { "    CrossDrop    REG_BINARY    $it\r\n" }
                else run?.let { "    CrossDrop    REG_SZ    $it\r\n" }
            else -> {
                val s = c.last(); scripts += s
                Regex("""-Value \(\${'$'}q\+'(.*)'\+\${'$'}q\+'( --hidden)'\)""").find(s)?.let {
                    run = "\"" + it.groupValues[1].replace("''", "'") + "\"" + it.groupValues[2]
                    approved = null
                } ?: run { run = null }
                ""
            }
        }
    }

    @Test fun windowsUsesTheRunKeyAndRespectsTaskManager() {
        val exe = "C:\\Users\\O'Neil Smith\\AppData\\Local\\CrossDrop\\CrossDrop.exe"
        val reg = Registry()
        val it = item(Platform.WINDOWS, exe, run = reg::answer)
        assertEquals(LoginItem.Mode.TOGGLE, it.mode)
        it.refresh(); assertFalse(it.enabled.value)
        it.apply(true)
        assertEquals("\"$exe\" --hidden", reg.run)
        assertTrue(it.enabled.value)
        assertTrue("no double quotes to get lost on the way", reg.scripts.none { '"' in it })
        reg.approved = "030000001122334455667788"          // Task Manager → Startup → Disable
        it.refresh(); assertFalse(it.enabled.value)
        assertNotNull("left alone", reg.run)
        reg.approved = "020000000000000000000000"          // …and Enable
        it.refresh(); assertTrue(it.enabled.value)
        it.apply(false); assertNull(reg.run); assertFalse(it.enabled.value)

        assertEquals("the Store app can't switch it itself", LoginItem.Mode.SYSTEM_SETTINGS,
            item(Platform.WINDOWS, "C:\\Program Files\\WindowsApps\\X_1.0_x64__abc\\CrossDrop.exe").mode)
        assertNull("a development run", item(Platform.WINDOWS, null).mode)
    }

    @Test fun aSecondCopyStartedAtLoginLeavesTheRunningOneAlone() {
        val shown = CountDownLatch(1)
        val first = SingleInstance(home)
        assertTrue(first.acquire { shown.countDown() })
        try {
            assertTrue(first.guarding)
            assertFalse(SingleInstance(home).acquire(quiet = true) { error("never primary") })
            assertFalse("no window popped up", shown.await(400, TimeUnit.MILLISECONDS))
            assertFalse(SingleInstance(home).acquire { error("never primary") })
            assertTrue("a normal launch still brings it up", shown.await(3, TimeUnit.SECONDS))
        } finally { first.release() }
        assertFalse(first.guarding)
    }
}
