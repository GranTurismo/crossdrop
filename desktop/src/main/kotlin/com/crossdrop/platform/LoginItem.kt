package com.crossdrop.platform

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * "Start when you log in": a computer that keeps a phone's photos has to be listening again after a restart. Off until the
 * person turns it on. The system's own entry is the only record (no preference of ours), so switching it off in Task
 * Manager, System Settings or the desktop's startup list shows here too.
 *
 * - **macOS**: a per-user LaunchAgent that asks LaunchServices to open the app (`open`, so the "reopen windows" of a restart
 *   can't end up with a second copy).
 * - **Windows (MSI/EXE)**: the per-user `Run` key. **Microsoft Store**: the package's own startup task, which only the person
 *   can switch, in Settings → Apps → Startup ([Mode.SYSTEM_SETTINGS]).
 * - **Linux**: an XDG autostart entry; a Flatpak starts itself through `flatpak run`.
 *
 * The app is started with [HIDDEN]: no window, just the tray icon and the listener.
 */
class LoginItem(
    private val scope: CoroutineScope,
    private val platform: Platform = Platform.current,
    private val home: File = File(System.getProperty("user.home")),
    private val launcher: String? = System.getProperty("jpackage.app-path"),
    private val env: (String) -> String? = System::getenv,
    /** Runs a command and returns its output, or null when it failed. */
    private val run: (List<String>) -> String? = ::runCommand,
) {
    enum class Mode { TOGGLE, SYSTEM_SETTINGS }

    /** Null when this copy can't start by itself: a development run, or an app still on its disk image. */
    val mode: Mode? = when (platform) {
        Platform.MAC -> Mode.TOGGLE.takeIf { macBundle(launcher) != null }
        Platform.WINDOWS -> when {
            launcher == null -> null
            WindowsIntegration.isPackaged(File(launcher)) -> Mode.SYSTEM_SETTINGS
            else -> Mode.TOGGLE
        }
        Platform.LINUX -> Mode.TOGGLE.takeIf { linuxCommand() != null }
        Platform.OTHER -> null
    }

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled

    /** At launch: read the system's entry, and repair it when the app has moved since it was written. */
    fun start() { if (mode == Mode.TOGGLE) scope.launch(Dispatchers.IO) { refresh() } }

    fun set(on: Boolean) {
        if (mode != Mode.TOGGLE) return
        _enabled.value = on
        scope.launch(Dispatchers.IO) { apply(on) }
    }

    @Synchronized
    internal fun apply(on: Boolean) {
        runCatching { if (on) write() else remove() }
            .onFailure { Log.w("LoginItem", "couldn't change the login item", it) }
        _enabled.value = isOn()
    }

    @Synchronized
    internal fun refresh() {
        val on = isOn()
        if (on && platform != Platform.WINDOWS && entry().readText() != content()) runCatching { write() }
        if (on && platform == Platform.WINDOWS && launcher != null && query(RUN_KEY)?.contains(launcher, ignoreCase = true) == false) write()
        _enabled.value = on
    }

    private fun isOn(): Boolean = runCatching {
        when (platform) {
            Platform.MAC -> entry().isFile
            Platform.LINUX -> entry().isFile && entry().readLines().map { it.replace(" ", "").lowercase() }
                .none { it == "hidden=true" || it == "x-gnome-autostart-enabled=false" }
            // Task Manager doesn't remove the Run value when it switches an app off: it marks it here (odd first byte = off).
            Platform.WINDOWS -> query(RUN_KEY) != null &&
                query(APPROVED_KEY)?.substringAfter("REG_BINARY", "")?.trim()?.take(2)?.toIntOrNull(16)?.let { it % 2 == 0 } != false
            Platform.OTHER -> false
        }
    }.getOrDefault(false)

    private fun write() {
        if (platform == Platform.WINDOWS) {
            // [char]34 is the quote: none in the command itself, so nothing on the way can mangle them.
            val exe = launcher!!.replace("'", "''")
            powershell(
                "\$q=[char]34;Set-ItemProperty -Path 'HKCU:\\$RUN_KEY' -Name '$NAME' -Value (\$q+'$exe'+\$q+' $HIDDEN');" +
                    "Remove-ItemProperty -Path 'HKCU:\\$APPROVED_KEY' -Name '$NAME' -ErrorAction SilentlyContinue",
            )
            return
        }
        val f = entry()
        f.parentFile.mkdirs()
        f.writeText(content())
    }

    private fun remove() {
        if (platform == Platform.WINDOWS) powershell("Remove-ItemProperty -Path 'HKCU:\\$RUN_KEY' -Name '$NAME' -ErrorAction SilentlyContinue")
        else entry().delete()
    }

    private fun query(key: String): String? = run(listOf("reg", "query", "HKCU\\$key", "/v", NAME))

    private fun powershell(script: String) {
        run(listOf("powershell", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", script))
    }

    /** The file that makes the system start us (macOS, Linux). */
    internal fun entry(): File = when (platform) {
        Platform.MAC -> File(home, "Library/LaunchAgents/$MAC_LABEL.plist")
        // Inside a Flatpak XDG_CONFIG_HOME is the sandbox's own; the desktop reads the real one.
        else -> File(
            env("XDG_CONFIG_HOME")?.takeIf { env("FLATPAK_ID") == null && File(it).isAbsolute } ?: File(home, ".config").path,
            "autostart/crossdrop.desktop",
        )
    }

    internal fun content(): String = if (platform == Platform.MAC) """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
        <plist version="1.0">
        <dict>
            <key>Label</key>
            <string>$MAC_LABEL</string>
            <key>AssociatedBundleIdentifiers</key>
            <string>com.crossdrop.desktop</string>
            <key>ProgramArguments</key>
            <array>
                <string>/usr/bin/open</string>
                <string>-g</string>
                <string>${xml(macBundle(launcher)!!)}</string>
                <string>--args</string>
                <string>$HIDDEN</string>
            </array>
            <key>RunAtLoad</key>
            <true/>
            <key>LimitLoadToSessionType</key>
            <string>Aqua</string>
        </dict>
        </plist>
    """.trimIndent() + "\n" else """
        [Desktop Entry]
        Type=Application
        Name=CrossDrop
        Exec=${linuxCommand()!!.joinToString(" ", transform = ::quoteExec)}
        Terminal=false
        X-GNOME-Autostart-enabled=true
    """.trimIndent() + "\n"

    private fun linuxCommand(): List<String>? {
        env("FLATPAK_ID")?.let { return listOf("flatpak", "run", it, HIDDEN) }
        return launcher?.let { listOf(it, HIDDEN) }
    }

    companion object {
        /** Launch argument: start without a window. */
        const val HIDDEN = "--hidden"
        private const val NAME = "CrossDrop"
        private const val MAC_LABEL = "com.crossdrop.desktop.login"
        private const val RUN_KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
        private const val APPROVED_KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\StartupApproved\\Run"
        /** Settings → Apps → Startup, where a Store app's startup task is switched. */
        fun openWindowsStartupSettings() {
            runCatching { ProcessBuilder("explorer.exe", "ms-settings:startupapps").start() }
        }

        /**
         * The `.app` around the launcher, or null when it isn't somewhere it will still be after a restart: a disk image,
         * or the random read-only place macOS runs a just-downloaded app from.
         */
        internal fun macBundle(launcher: String?): String? = launcher
            ?.substringBefore("/Contents/MacOS/", "")
            ?.takeIf { it.endsWith(".app") && !it.startsWith("/Volumes/") && "/AppTranslocation/" !in it }

        /** One argument of a desktop entry's Exec line (freedesktop.org: quote it, escape \ " ` $, double the %). */
        internal fun quoteExec(arg: String): String {
            if (arg.isNotEmpty() && arg.all { it.isLetterOrDigit() || it in "/._-+:" }) return arg
            val quoted = buildString { for (c in arg) { if (c in "\\\"`$") append('\\'); append(c) } }
            // The value itself is a string where a backslash is written twice.
            return "\"" + quoted.replace("\\", "\\\\").replace("%", "%%") + "\""
        }

        private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

        private fun runCommand(command: List<String>): String? = runCatching {
            val p = ProcessBuilder(command).redirectErrorStream(true).start()
            p.outputStream.close()
            if (!p.waitFor(15, TimeUnit.SECONDS)) { p.destroyForcibly(); return null }
            p.inputStream.bufferedReader().readText().takeIf { p.exitValue() == 0 }
        }.getOrNull()
    }
}
