package com.crossdrop.backup

import android.content.Context
import android.util.Log
import android.net.Uri
import android.os.Build
import androidx.core.content.edit
import com.crossdrop.core.Endpoint
import com.crossdrop.core.Peer
import com.crossdrop.core.backup.AutoMode
import com.crossdrop.core.backup.AutoPhotos
import com.crossdrop.core.backup.AutoRule
import com.crossdrop.core.backup.BackupLedger
import com.crossdrop.core.i18n.tr
import com.crossdrop.core.pairing.PairedDevice
import com.crossdrop.core.pairing.PairingStore
import com.crossdrop.core.transfer.TransferEngine
import com.crossdrop.media.MediaLibrary
import com.crossdrop.net.BackupItem
import com.crossdrop.net.BackupRunner
import com.crossdrop.net.TransferHub
import com.crossdrop.storage.HistoryStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * "Back up to a computer" on Android: pairs with one computer, recognises it whenever it shows up on the
 * radar, sends the photos and videos it doesn't have yet (by itself, as chosen in [AutoRule], also with CrossDrop closed:
 * [PhotoJobs]; or on request), and frees up space by deleting phone copies the computer has just re-checked.
 */
class BackupManager(
    private val scope: CoroutineScope,
    private val context: Context,
    hub: TransferHub,
    engine: TransferEngine,
    private val pairings: PairingStore,
    private val peers: StateFlow<Map<String, Peer>>,
    private val history: HistoryStore,
    /** Keeps the process alive (foreground service) while a backup runs. */
    private val keepAlive: () -> Unit,
    /** CrossDrop is on screen. */
    private val onScreen: () -> Boolean,
    /** On a network the computer could be on. */
    private val onLocalNetwork: () -> Boolean,
    /** Looks for devices on the network while the block runs, when the app isn't doing so anyway (it was started for a photo). */
    private val searching: suspend (block: suspend () -> Unit) -> Unit,
) {
    enum class PairPhase { CONNECTING, WAITING, DECLINED, FAILED }

    data class Pairing(val peerName: String, val phase: PairPhase, val code: String? = null)

    data class Counts(
        val total: Int, val totalBytes: Long,
        val safe: Int, val safeBytes: Long,
        /** Safely on the computer, older than [FREE_AFTER_DAYS], still on the phone. */
        val freeable: Int, val freeableBytes: Long,
    ) {
        val pending: Int get() = total - safe
        val pendingBytes: Long get() = totalBytes - safeBytes
    }

    data class Run(val itemsDone: Int, val itemsTotal: Int, val bytesDone: Long, val bytesTotal: Long, val bytesPerSec: Long)

    sealed interface FreeUp {
        data object Checking : FreeUp
        /** Ask Android to delete these; it shows its own confirmation. */
        data class Ready(val uris: List<Uri>, val keys: List<String>, val bytes: Long) : FreeUp
        data class Problem(val message: String) : FreeUp
        data class Freed(val items: Int, val bytes: Long) : FreeUp
    }

    data class State(
        val device: PairedDevice? = null,
        val pairing: Pairing? = null,
        /** Where the paired computer is on the radar right now; null when it isn't there. */
        val computer: Peer? = null,
        val run: Run? = null,
        val counts: Counts? = null,
        val lastRunAt: Long = 0,
        val lastError: String? = null,
        /** What goes by itself; null until the person has chosen (nothing goes before that). */
        val mode: AutoMode? = null,
        val freeUp: FreeUp? = null,
    )

    private val prefs = context.getSharedPreferences("backup", Context.MODE_PRIVATE)
    private val runner = BackupRunner(hub, engine)
    @Volatile private var rule: AutoRule? = loadRule()
    private val _state = MutableStateFlow(State(mode = rule?.mode, lastRunAt = prefs.getLong("last_at", 0)))
    val state: StateFlow<State> = _state

    /** Debug builds: back up one folder only (tests must never touch someone's real photos). */
    var debugOnlyPath: String?
        get() = if (com.crossdrop.BuildConfig.DEBUG) prefs.getString("debug_only", null) else null
        set(v) = prefs.edit { putString("debug_only", v) }          // kept: a photo may start the app without the test's launch options

    private var runJob: Deferred<BackupRunner.Outcome>? = null
    private val backgroundRuns = AtomicInteger()
    private var pairJob: Job? = null
    private var findJob: Job? = null
    /** Radar ids asked "are you my computer?" and when, per pairing; one that didn't answer is asked again later. */
    private val checked = java.util.concurrent.ConcurrentHashMap<String, Long>()

    init {
        watchAgain()
        scope.launch {
            // The radar changes every few seconds (signal strength, liveness); a check in flight must not be
            // cancelled by that, or a device marked "checked" would never be asked again.
            combine(pairings.devices, peers) { devices, all -> devices.firstOrNull { it.backup } to all }.collect { (device, all) ->
                _state.update { it.copy(device = device) }
                if (device == null) { _state.update { it.copy(computer = null) }; return@collect }
                // Still on the radar? (Its id rotates per launch, so a restart of the computer is a new id.)
                val cur = _state.value.computer
                if (cur != null && cur.instanceId !in all) _state.update { it.copy(computer = null) }
                if (_state.value.computer == null && findJob?.isActive != true) {
                    val now = System.currentTimeMillis()
                    val fresh = all.values.filter { p ->
                        val key = device.id + "|" + p.instanceId
                        p.endpoint != null && p.vault == null && now - (checked[key] ?: 0L) > RECHECK_MS &&
                            checked.put(key, now).let { true }
                    }
                    if (fresh.isNotEmpty()) findJob = scope.launch(Dispatchers.IO) { recognise(device, fresh) }
                }
            }
        }
    }

    private suspend fun recognise(device: PairedDevice, fresh: List<Peer>) {
        val found = runCatching { runner.find(fresh, device.secret()) }.getOrNull() ?: return
        pairings.seen(device.id, found.name)
        remember(device, found)
        _state.update { it.copy(computer = found) }
        when {
            backgroundRuns.get() > 0 -> Unit                         // a background run is waiting for exactly this
            onScreen() -> if (System.currentTimeMillis() - prefs.getLong("last_auto", 0) > AUTO_EVERY_MS) startAuto(device, found)
            // The app is only still in memory: the job knows what may be sent now (the battery) and keeps the phone awake for it.
            watching && MediaLibrary.canReadLibrary(context) && pending(ledger(device.id)).isNotEmpty() -> PhotoJobs.catchUp(context, attempt = 0, now = true)
        }
    }

    /**
     * An automatic backup, when it's on and the photos may be read. Besides the computer appearing, whatever was missing for it
     * starts one right away: photo access just given, or what goes by itself just chosen.
     */
    private fun startAuto(device: PairedDevice? = _state.value.device, peer: Peer? = _state.value.computer) {
        if (device != null && peer != null && rule?.automatic == true && MediaLibrary.canReadLibrary(context)) backUp(device, peer)
    }

    /** The person answered the photo permission. */
    fun accessChanged() { watchAgain(); startAuto(); refreshCounts() }

    // ---------------------------------------------------- what goes by itself --

    private fun loadRule(): AutoRule? {
        val saved = prefs.getString("mode", null)?.let { m -> AutoMode.entries.firstOrNull { it.name == m } }
        if (saved != null) return AutoRule(saved, prefs.getLong("shots_since", 0), prefs.getLong("new_since", 0))
        // Paired before there was a choice: "Back up automatically" meant everything, and off meant by hand.
        if (pairings.devices.value.none { it.backup }) return null
        return AutoRule(if (prefs.getBoolean("auto", true)) AutoMode.EVERYTHING else AutoMode.NOTHING)
    }

    fun setMode(mode: AutoMode) {
        val next = (rule ?: AutoRule(AutoMode.NOTHING)).switchTo(mode, System.currentTimeMillis())
        rule = next
        prefs.edit { putString("mode", mode.name); putLong("shots_since", next.shotsSince); putLong("new_since", next.newSince) }
        // Something the new choice doesn't cover may be on its way.
        stop()
        _state.update { it.copy(mode = mode, lastError = null) }
        accessChanged()
    }

    /** New photos should start a run even with CrossDrop closed. */
    val watching: Boolean get() = rule?.automatic == true && pairings.devices.value.any { it.backup }

    fun watchAgain() {
        val on = watching && MediaLibrary.canReadLibrary(context)
        PhotoJobs.sync(context, on)
        PhotoWatchService.sync(context, on)
    }

    /** The person chose "Unrestricted": a job keeps the rating it was set up with, so set it up again. */
    fun limitLifted() { if (watching) PhotoJobs.watch(context) }

    /** What a background run leaves for later. */
    enum class Left { NOTHING, NEW, /** Something is new, but there is no Wi-Fi: go as soon as there is. */ NO_WIFI, /** Only older photos: they wait for the charger. */ OLD }

    /**
     * Send what is new, from a system job with a few minutes to spend: no screen, no notification. Finds the computer at its last
     * address first (a second), else on the network. Whoever answers has to prove the pairing.
     */
    suspend fun runInBackground(): Left = withContext(Dispatchers.IO) {
        val device = pairings.devices.value.firstOrNull { it.backup }
        if (device == null || !watching || !MediaLibrary.canReadLibrary(context)) return@withContext Left.NOTHING
        backgroundRuns.incrementAndGet()
        try {
            val ledger = ledger(device.id)
            val tried = HashSet<String>()                            // sent, or unreadable: not again in this run
            val giveUpWaiting = android.os.SystemClock.elapsedRealtime() + SETTLE_LIMIT_MS
            var peer: Peer? = null
            var brokenOff = 0
            while (true) {
                runCatching { runJob?.join() }                       // the person tapped "Back up now"
                currentCoroutineContext().ensureActive()
                val all = pending(ledger).filter { it.versionKey !in tried }
                if (all.isEmpty()) return@withContext Left.NOTHING
                val now = System.currentTimeMillis()
                val fresh = if (rule?.mode != AutoMode.EVERYTHING || charging()) all else all.filter { it.addedAt > now - FRESH_MS }
                if (fresh.isEmpty()) return@withContext Left.OLD
                val waits = fresh.associateWith { AutoPhotos.settleMs(it.modified, now, AutoPhotos.isScreenshot(it.folder, it.meta.name)) }
                val ready = waits.filterValues { it == 0L }.keys.toList()
                if (!onLocalNetwork()) return@withContext Left.NO_WIFI
                val at = peer ?: findComputer(device) ?: return@withContext Left.NEW.also { Log.w(PhotoJobs.TAG, "computer not found, ${fresh.size} waiting") }
                peer = at
                if (ready.isEmpty()) {
                    if (android.os.SystemClock.elapsedRealtime() > giveUpWaiting) return@withContext Left.NEW
                    delay(waits.values.min())
                    continue
                }
                val run = backUp(device, at, background = true) { ready } ?: continue
                val outcome = try { run.await() } catch (e: CancellationException) {
                    run.cancel()
                    currentCoroutineContext().ensureActive()         // the job was stopped…
                    return@withContext Left.NEW                      // …or the person tapped Stop
                }
                if (outcome !is BackupRunner.Outcome.Done) {
                    Log.w(PhotoJobs.TAG, "broke off: $outcome")
                    if (++brokenOff > 2) return@withContext Left.NEW
                    delay(3_000L * brokenOff)                       // a hiccup of the Wi-Fi, usually
                    peer = null
                    continue
                }
                Log.w(PhotoJobs.TAG, "sent ${outcome.sent}, skipped ${outcome.skipped}")
                com.crossdrop.service.PhotoNotifier.sent(context, device.name, outcome.sent)
                tried += ready.map { it.versionKey }
            }
            @Suppress("UNREACHABLE_CODE") Left.NOTHING
        } finally {
            backgroundRuns.decrementAndGet()
        }
    }

    private suspend fun findComputer(device: PairedDevice): Peer? {
        val secret = device.secret()
        val failed = HashSet<Endpoint>()
        for (p in listOfNotNull(_state.value.computer, lastAddress(device))) {
            val endpoint = p.endpoint ?: continue
            if (endpoint in failed) continue
            runner.find(listOf(p), secret)?.let { return it }
            failed += endpoint
        }
        var found: Peer? = null
        searching {
            found = withTimeoutOrNull(SEARCH_MS) { state.first { it.computer?.endpoint != null && it.computer.endpoint !in failed }.computer }
        }
        return found
    }

    private fun lastAddress(device: PairedDevice): Peer? {
        val (host, port) = prefs.getString("address_" + device.id, null)?.split(' ')?.takeIf { it.size == 2 } ?: return null
        return Peer("last-" + device.id, device.name, Endpoint(host, port.toIntOrNull() ?: return null))
    }

    private fun remember(device: PairedDevice, peer: Peer) {
        peer.endpoint?.let { e -> prefs.edit { putString("address_" + device.id, "${e.host} ${e.port}") } }
    }

    private fun charging(): Boolean = context.getSystemService(android.os.BatteryManager::class.java)?.isCharging == true

    /** What the choice covers (everything, for backups by hand). */
    private fun covered(): List<MediaLibrary.Item> = library().filter { rule?.covers(it.folder, it.meta.name, it.addedAt) != false }

    private fun pending(ledger: BackupLedger): List<MediaLibrary.Item> = covered().filter { !ledger.has(it.versionKey, it.meta.size) }

    // ---------------------------------------------------------------- pairing --

    fun pairWith(peer: Peer) {
        pairJob?.cancel()
        _state.update { it.copy(pairing = Pairing(peer.name, PairPhase.CONNECTING)) }
        pairJob = scope.launch(Dispatchers.IO) {
            val secret = runCatching {
                runner.pair(peer, pairings) { code -> _state.update { it.copy(pairing = Pairing(peer.name, PairPhase.WAITING, code)) } }
            }
            when {
                secret.isFailure -> _state.update { it.copy(pairing = Pairing(peer.name, PairPhase.FAILED)) }
                secret.getOrNull() == null -> _state.update { it.copy(pairing = Pairing(peer.name, PairPhase.DECLINED)) }
                else -> {
                    // Other pairings for backups are replaced: one computer at a time.
                    val id = secret.getOrNull()!!.id
                    pairings.devices.value.filter { it.id != id && it.backup }.forEach { unpairQuietly(it.id) }
                    val device = pairings.get(id)
                    if (device != null) remember(device, peer)
                    // Another computer, another choice: nothing goes to it before the person has said what.
                    rule = null
                    prefs.edit { remove("mode"); remove("shots_since"); remove("new_since"); remove("auto") }
                    _state.update { it.copy(pairing = null, device = device, computer = peer, mode = null) }
                    watchAgain()
                    refreshCounts()
                }
            }
        }
    }

    fun cancelPairing() {
        pairJob?.cancel()
        _state.update { it.copy(pairing = null) }
    }

    fun unpair() {
        stop()
        _state.value.device?.let { unpairQuietly(it.id) }
        rule = null
        prefs.edit { remove("mode"); remove("shots_since"); remove("new_since"); remove("auto") }
        _state.update { State() }
        watchAgain()
    }

    private fun unpairQuietly(id: String) {
        pairings.remove(id)
        ledger(id).clear()
        checked.keys.removeAll { it.startsWith("$id|") }
        prefs.edit { remove("address_$id") }
    }

    // ----------------------------------------------------------------- backup --

    private fun ledger(id: String) = BackupLedger(File(context.filesDir, "backup/$id.log"))

    private fun library(): List<MediaLibrary.Item> =
        MediaLibrary.query(context, video = false, debugOnlyPath) + MediaLibrary.query(context, video = true, debugOnlyPath)

    fun backupNow() { backUp(_state.value.device ?: return, _state.value.computer ?: return) }

    /** Start sending [items] (what the choice covers, unless told otherwise); null when a run is already going on. */
    @Synchronized
    private fun backUp(
        device: PairedDevice, peer: Peer, background: Boolean = false, items: () -> List<MediaLibrary.Item> = ::covered,
    ): Deferred<BackupRunner.Outcome>? {
        if (runJob?.isActive == true) return null
        if (!background) {
            keepAlive()
            prefs.edit { putLong("last_auto", System.currentTimeMillis()) }
        }
        return scope.async(Dispatchers.IO) {
            val ledger = ledger(device.id)
            _state.update { it.copy(run = Run(0, 0, 0, 0, 0), lastError = null) }
            val outcome = try {
                val picked = items().map { m -> BackupItem(m.versionKey, m.meta) { MediaLibrary.open(context, m.uri) } }
                runner.run(peer, device.secret(), picked, ledger) { p ->
                    _state.update { it.copy(run = Run(p.itemsDone, p.itemsTotal, p.bytesDone, p.bytesTotal, p.bytesPerSec)) }
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(run = null) }
                throw e
            } catch (e: Exception) {
                BackupRunner.Outcome.Stopped(0, e.message ?: tr("connection lost"))
            }
            val now = System.currentTimeMillis()
            prefs.edit { putLong("last_at", now) }
            val (sent, bytes, error) = when (outcome) {
                is BackupRunner.Outcome.Done -> Triple(outcome.sent, outcome.bytes, null)
                is BackupRunner.Outcome.Stopped -> Triple(outcome.sent, 0L, outcome.reason)
            }
            if (sent > 0) runCatching {
                history.addBackup(HistoryStore.Entry(now, "SENDING", device.name, tr("Backup"), sent, bytes, if (error == null) "COMPLETED" else "FAILED"))
            }
            _state.update { it.copy(run = null, lastRunAt = now, lastError = error) }
            refreshCountsNow()
            outcome
        }.also { runJob = it }
    }

    fun stop() {
        runJob?.cancel()
        _state.update { it.copy(run = null) }
    }

    fun refreshCounts() { scope.launch(Dispatchers.IO) { refreshCountsNow() } }

    private fun refreshCountsNow() {
        val device = _state.value.device ?: return
        if (!MediaLibrary.canReadLibrary(context)) { _state.update { it.copy(counts = null) }; return }
        val lib = library()
        val ledger = ledger(device.id)
        val cutoff = System.currentTimeMillis() - FREE_AFTER_DAYS * 86_400_000L
        var total = 0; var totalBytes = 0L
        var safe = 0; var safeBytes = 0L; var free = 0; var freeBytes = 0L
        for (m in lib) {
            // The numbers are about what the choice covers; space can be freed from everything the computer has.
            val counts = rule?.covers(m.folder, m.meta.name, m.addedAt) != false
            if (counts) { total++; totalBytes += m.meta.size }
            if (!ledger.has(m.versionKey, m.meta.size)) continue
            if (counts) { safe++; safeBytes += m.meta.size }
            if (m.takenAt in 1 until cutoff) { free++; freeBytes += m.meta.size }
        }
        _state.update {
            it.copy(counts = Counts(total, totalBytes, safe, safeBytes, free, freeBytes))
        }
    }

    // -------------------------------------------------------- free up space --

    /** Android 11+ can ask the person to delete many photos at once; Android 10 can't. */
    val canFreeUp: Boolean get() = Build.VERSION.SDK_INT >= 30

    /** Have the computer re-check every candidate now; only what it confirms is offered for deleting. */
    fun prepareFreeUp() {
        val device = _state.value.device ?: return
        val peer = _state.value.computer ?: run {
            _state.update { it.copy(freeUp = FreeUp.Problem(tr("Your computer has to be on the same Wi-Fi, with CrossDrop open, to check the files first."))) }
            return
        }
        _state.update { it.copy(freeUp = FreeUp.Checking) }
        scope.launch(Dispatchers.IO) {
            val ledger = ledger(device.id)
            val cutoff = System.currentTimeMillis() - FREE_AFTER_DAYS * 86_400_000L
            val candidates = library().filter { m ->
                m.takenAt in 1 until cutoff && ledger.has(m.versionKey, m.meta.size) && ledger.get(m.versionKey)?.freed != true
            }
            if (candidates.isEmpty()) {
                _state.update { it.copy(freeUp = FreeUp.Problem(tr("Nothing to free up yet."))) }
                return@launch
            }
            val confirmed = runCatching {
                runner.verify(peer, device.secret(), candidates.mapNotNull { ledger.get(it.versionKey) })
            }.getOrElse {
                _state.update { s -> s.copy(freeUp = FreeUp.Problem(tr("Couldn't reach {0}. Try again when it's on the same Wi-Fi.", device.name))) }
                return@launch
            }
            val ok = candidates.filter { it.versionKey in confirmed }
            // Gone or changed on the computer: back them up again. (Nothing confirmed at all looks like an unplugged
            // drive, not like missing photos: don't send the whole library again for that.)
            if (ok.isNotEmpty() && ok.size < candidates.size) ledger.forget(candidates.map { it.versionKey }.filter { it !in confirmed })
            _state.update {
                it.copy(
                    freeUp = if (ok.isEmpty()) FreeUp.Problem(tr("{0} couldn't confirm any of these files, so nothing will be deleted.", device.name))
                    else FreeUp.Ready(ok.map { m -> m.uri }, ok.map { m -> m.versionKey }, ok.sumOf { m -> m.meta.size }),
                )
            }
        }
    }

    /** Android deleted them (the person confirmed). */
    fun freed(ready: FreeUp.Ready) {
        val device = _state.value.device ?: return
        ledger(device.id).markFreed(ready.keys)
        _state.update { it.copy(freeUp = FreeUp.Freed(ready.keys.size, ready.bytes)) }
        refreshCounts()
    }

    fun dismissFreeUp() = _state.update { it.copy(freeUp = null) }

    private companion object {
        /** Automatic runs at most this often (a run with nothing new costs one library query). */
        /** With "Everything", photos newer than this also go on battery; the rest of a big library waits for the charger. */
        const val FRESH_MS = 7 * 86_400_000L
        /** How long a background run waits for a camera that is still writing, and looks for the computer on the network. */
        const val SETTLE_LIMIT_MS = 90_000L
        const val SEARCH_MS = 20_000L
        const val AUTO_EVERY_MS = 15 * 60_000L
        const val FREE_AFTER_DAYS = 30
        /** A radar device that didn't prove the pairing is asked again after this long. */
        const val RECHECK_MS = 2 * 60_000L
    }
}

