package com.crossdrop.core.vault

import com.crossdrop.core.vault.VaultFs.VaultError

/**
 * Online-guessing brake shared by every PIN surface of one drive: HTTP/WebDAV/Digest and the native
 * AEAD session. The passcode is only 4 digits, so this limiter is what protects it. Same rules as the
 * Swift twin (`ios/CrossDropCore/.../Vault/PinThrottle.swift`):
 *  - per client: 5 misses lock that client for a minute. IPv6 clients are keyed by their /64 (a
 *    privacy-address rotation must not reset the counter), IPv4-mapped addresses by the IPv4;
 *  - global: 60 misses inside one minute lock *everyone* for a minute, so spreading guesses over many
 *    source addresses or many parallel connections is capped too.
 */
class PinThrottle(private val now: () -> Long = System::currentTimeMillis) {

    private class Entry(var count: Int = 0, var lockedUntil: Long = 0, var lastSeen: Long = 0)

    private val entries = HashMap<String, Entry>()
    private val globalMisses = ArrayDeque<Long>()
    private var globalLockedUntil = 0L

    /** Throws [VaultError] 429 while [ip] (or the whole PIN surface) is locked. */
    @Synchronized
    fun checkLocked(ip: String) {
        val t = now()
        if (t < globalLockedUntil) throw locked()
        val e = entries[key(ip)]
        if (e != null && t < e.lockedUntil) throw locked()
    }

    /** Records one credential check and returns [ok]; throws 429 when already locked. */
    @Synchronized
    fun record(ip: String, ok: Boolean): Boolean {
        val t = now()
        if (t < globalLockedUntil) throw locked()
        val k = key(ip)
        val e = entries[k] ?: Entry().also {
            if (entries.size >= MAX_TRACKED) prune(t)
            entries[k] = it
        }
        e.lastSeen = t
        if (t < e.lockedUntil) throw locked()
        if (ok) { e.count = 0; return true }
        if (++e.count >= MAX_STRIKES) { e.count = 0; e.lockedUntil = t + LOCKOUT_MS }
        globalMisses.addLast(t)
        while (globalMisses.isNotEmpty() && t - globalMisses.first() > LOCKOUT_MS) globalMisses.removeFirst()
        if (globalMisses.size >= GLOBAL_MAX_STRIKES) { globalMisses.clear(); globalLockedUntil = t + LOCKOUT_MS }
        return false
    }

    private fun prune(t: Long) {
        entries.entries.removeAll { (_, e) -> t >= e.lockedUntil && t - e.lastSeen >= LOCKOUT_MS }
        if (entries.size >= MAX_TRACKED) entries.clear()
    }

    private fun locked() = VaultError(429, "too many attempts — wait a minute")

    companion object {
        const val MAX_STRIKES = 5
        const val LOCKOUT_MS = 60_000L
        const val GLOBAL_MAX_STRIKES = 60
        private const val MAX_TRACKED = 512

        /** Normalised client key: scope id dropped, IPv4-mapped IPv6 → IPv4, other IPv6 → its /64. */
        fun key(ip: String): String {
            val s = ip.substringBefore('%').lowercase()
            if (s.startsWith("::ffff:") && '.' in s) return s.removePrefix("::ffff:")
            if (':' !in s) return s
            val halves = s.split("::")
            val groups = if (halves.size == 2) {
                val left = if (halves[0].isEmpty()) emptyList() else halves[0].split(':')
                val right = if (halves[1].isEmpty()) emptyList() else halves[1].split(':')
                left + List(maxOf(0, 8 - left.size - right.size)) { "0" } + right
            } else s.split(':')
            return groups.take(4).joinToString(":") { it.trimStart('0') } + "::/64"
        }
    }
}
