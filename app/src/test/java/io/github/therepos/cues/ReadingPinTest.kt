package io.github.therepos.cues

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingPinTest {
    /** Few rounds, so the tests are quick; the app uses ReadingPin.ITERATIONS. */
    private fun kept(pin: String) = ReadingPin.store(pin, ReadingPin.newSalt(), 50)

    @Test
    fun aPinIsFourToSixDigits() {
        assertTrue(ReadingPin.valid("2580"))
        assertTrue(ReadingPin.valid("258012"))
        assertFalse(ReadingPin.valid("258"))
        assertFalse(ReadingPin.valid("2580123"))
        assertFalse(ReadingPin.valid("25a0"))
        assertFalse(ReadingPin.valid(""))
        assertFalse(ReadingPin.valid("25 80"))
    }

    @Test
    fun theRightPinIsAcceptedAndAnyOtherRefused() {
        val stored = kept("2580")
        assertTrue(ReadingPin.verify("2580", stored))
        assertFalse(ReadingPin.verify("2581", stored))
        assertFalse(ReadingPin.verify("0852", stored))
        assertFalse(ReadingPin.verify("25800", stored))
        assertFalse(ReadingPin.verify("", stored))
    }

    @Test
    fun thePinItselfIsNotKept() {
        val stored = kept("258013")
        assertFalse(stored.contains("258013"))
        assertEquals(5, stored.split(':').size)
        // Only its length is, so the keypad knows when the PIN is complete.
        assertEquals(6, ReadingPin.digits(stored))
        assertEquals(4, ReadingPin.digits(kept("2580")))
    }

    @Test
    fun theSamePinIsKeptDifferentlyEachTime() {
        val first = kept("2580")
        val second = kept("2580")
        assertFalse(first == second)
        assertTrue(ReadingPin.verify("2580", first))
        assertTrue(ReadingPin.verify("2580", second))
        // The same salt and rounds give the same hash; another salt or other rounds do not.
        val salt = ByteArray(16) { it.toByte() }
        assertArrayEquals(ReadingPin.hash("2580", salt, 50), ReadingPin.hash("2580", salt, 50))
        assertFalse(ReadingPin.hash("2580", salt, 50).contentEquals(ReadingPin.hash("2580", salt, 51)))
        assertFalse(ReadingPin.hash("2580", salt, 50).contentEquals(ReadingPin.hash("2580", ByteArray(16), 50)))
        assertEquals(32, ReadingPin.hash("2580", salt, 50).size)
    }

    @Test
    fun thePinIsStretchedWithManyRoundsByDefault() {
        assertTrue(ReadingPin.ITERATIONS >= 100_000)
        val stored = ReadingPin.store("2580")
        assertEquals(ReadingPin.ITERATIONS.toString(), stored.split(':')[1])
        assertTrue(ReadingPin.verify("2580", stored))
        assertFalse(ReadingPin.verify("2589", stored))
    }

    @Test
    fun nothingKeptOrSomethingDamagedAcceptsNoPin() {
        assertFalse(ReadingPin.isSet(null))
        assertFalse(ReadingPin.isSet(""))
        assertFalse(ReadingPin.verify("2580", null))
        assertFalse(ReadingPin.verify("2580", ""))
        assertFalse(ReadingPin.verify("2580", "v1:50:4:zz:zz"))
        assertFalse(ReadingPin.verify("2580", "v0:50:4:00:00"))
        assertFalse(ReadingPin.isSet("v1:50:9:00:00"))
        assertEquals(0, ReadingPin.digits("nonsense"))
        assertTrue(ReadingPin.isSet(kept("2580")))
    }

    @Test
    fun fourWrongTriesAreAllowedAndTheFifthMakesTheKeypadWait() {
        for (wrong in 0..4) assertEquals(0L, PinTries.waitMs(wrong))
        assertEquals(30_000L, PinTries.waitMs(5))
        // After the wait, four more tries before the next one.
        for (wrong in 6..9) assertEquals(0L, PinTries.waitMs(wrong))
    }

    @Test
    fun theWaitDoublesWithEachFurtherFiveUpToTenMinutes() {
        assertEquals(60_000L, PinTries.waitMs(10))
        assertEquals(120_000L, PinTries.waitMs(15))
        assertEquals(240_000L, PinTries.waitMs(20))
        assertEquals(480_000L, PinTries.waitMs(25))
        assertEquals(600_000L, PinTries.waitMs(30))
        assertEquals(600_000L, PinTries.waitMs(35))
        assertEquals(600_000L, PinTries.waitMs(5000))
    }

    @Test
    fun theNextTryIsAllowedOnceTheWaitIsOver() {
        assertEquals(0L, PinTries.remainingMs(4, 1_000_000, 1_000_001))
        assertEquals(30_000L, PinTries.remainingMs(5, 1_000_000, 1_000_000))
        assertEquals(1L, PinTries.remainingMs(5, 1_000_000, 1_029_999))
        assertEquals(0L, PinTries.remainingMs(5, 1_000_000, 1_030_000))
        assertEquals(0L, PinTries.remainingMs(5, 1_000_000, 9_000_000))
        // Closing Cues changes nothing: only the count and the time of the last wrong try decide.
        assertEquals(45_000L, PinTries.remainingMs(10, 1_000_000, 1_015_000))
        // A clock set back does not shorten the wait.
        assertEquals(30_000L, PinTries.remainingMs(5, 1_000_000, 500_000))
    }

    @Test
    fun theWaitIsSaidInPlainWords() {
        assertEquals("Try again in 30 seconds", PinTries.waitText(30_000))
        assertEquals("Try again in 29 seconds", PinTries.waitText(28_001))
        assertEquals("Try again in 1 second", PinTries.waitText(400))
        assertEquals("Try again in 1 minute", PinTries.waitText(60_000))
        assertEquals("Try again in 2 minutes", PinTries.waitText(61_000))
        assertEquals("Try again in 10 minutes", PinTries.waitText(600_000))
    }
}
