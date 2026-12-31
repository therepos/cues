package io.github.therepos.cues

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The reading PIN: a PIN of Cues's own that shows hidden messages on the charging screen while
 * the phone itself stays locked. It is not the phone's PIN, which Cues never asks for or sees.
 * Only a salted, stretched hash of it is kept. Pure, so it can be unit tested.
 */
object ReadingPin {
    const val MIN_DIGITS = 4
    const val MAX_DIGITS = 6

    /** Rounds of PBKDF2 for a new PIN. A stored PIN carries its own number. */
    const val ITERATIONS = 100_000
    private const val SALT_BYTES = 16
    private const val HASH_BITS = 256
    private const val VERSION = "v1"

    /** Four to six digits and nothing else. */
    fun valid(pin: String): Boolean = pin.length in MIN_DIGITS..MAX_DIGITS && pin.all { it in '0'..'9' }

    fun newSalt(): ByteArray = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }

    fun hash(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, HASH_BITS)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /**
     * What is kept for [pin]: the rounds, how many digits it has (so the keypad knows when the
     * PIN is complete), the salt and the hash. Never the PIN itself.
     */
    fun store(pin: String, salt: ByteArray = newSalt(), iterations: Int = ITERATIONS): String =
        listOf(VERSION, iterations.toString(), pin.length.toString(), hex(salt), hex(hash(pin, salt, iterations)))
            .joinToString(":")

    private class Stored(val iterations: Int, val digits: Int, val salt: ByteArray, val hash: ByteArray)

    private fun parse(stored: String?): Stored? {
        val parts = stored?.split(':') ?: return null
        if (parts.size != 5 || parts[0] != VERSION) return null
        val iterations = parts[1].toIntOrNull() ?: return null
        val digits = parts[2].toIntOrNull() ?: return null
        val salt = unhex(parts[3]) ?: return null
        val hash = unhex(parts[4]) ?: return null
        if (iterations < 1 || digits !in MIN_DIGITS..MAX_DIGITS || salt.isEmpty() || hash.isEmpty()) return null
        return Stored(iterations, digits, salt, hash)
    }

    /** True when a usable reading PIN is kept. */
    fun isSet(stored: String?): Boolean = parse(stored) != null

    /** How many digits the kept PIN has, or 0 when none is kept. */
    fun digits(stored: String?): Int = parse(stored)?.digits ?: 0

    /** True when [pin] is the kept PIN. Compares in constant time. */
    fun verify(pin: String, stored: String?): Boolean {
        val kept = parse(stored) ?: return false
        if (!valid(pin)) return false
        return MessageDigest.isEqual(hash(pin, kept.salt, kept.iterations), kept.hash)
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    private fun unhex(text: String): ByteArray? {
        if (text.length % 2 != 0) return null
        val out = ByteArray(text.length / 2)
        for (i in out.indices) {
            val high = Character.digit(text[2 * i], 16)
            val low = Character.digit(text[2 * i + 1], 16)
            if (high < 0 || low < 0) return null
            out[i] = (high * 16 + low).toByte()
        }
        return out
    }
}

/**
 * Slows down guessing the reading PIN: after 5 wrong tries in a row the keypad refuses for 30
 * seconds, and for twice as long after each further 5, up to 10 minutes. A right PIN starts
 * the count afresh. The count is kept, so closing Cues does not reset it.
 */
object PinTries {
    const val RUN = 5
    const val FIRST_WAIT_MS = 30_000L
    const val LONGEST_WAIT_MS = 10 * 60_000L

    /** How long the keypad refuses after the [wrong]th wrong try in a row; 0 when it does not. */
    fun waitMs(wrong: Int): Long {
        if (wrong < RUN || wrong % RUN != 0) return 0L
        var wait = FIRST_WAIT_MS
        var runs = wrong / RUN
        while (runs > 1 && wait < LONGEST_WAIT_MS) {
            wait *= 2
            runs--
        }
        return minOf(wait, LONGEST_WAIT_MS)
    }

    /**
     * How long from [nowMs] until the next try is allowed, given [wrong] wrong tries in a row,
     * the last of them at [lastWrongAt]. 0 when a try is allowed now. A clock set back does not
     * shorten the wait.
     */
    fun remainingMs(wrong: Int, lastWrongAt: Long, nowMs: Long): Long {
        val wait = waitMs(wrong)
        if (wait == 0L) return 0L
        if (nowMs < lastWrongAt) return wait
        return (lastWrongAt + wait - nowMs).coerceAtLeast(0L)
    }

    /** "Try again in 30 seconds", "Try again in 2 minutes". */
    fun waitText(remainingMs: Long): String {
        val seconds = ((remainingMs + 999) / 1000).coerceAtLeast(1)
        return if (seconds < 60) {
            "Try again in $seconds ${if (seconds == 1L) "second" else "seconds"}"
        } else {
            val minutes = (seconds + 59) / 60
            "Try again in $minutes ${if (minutes == 1L) "minute" else "minutes"}"
        }
    }
}
