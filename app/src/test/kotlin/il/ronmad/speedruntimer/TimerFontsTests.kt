package il.ronmad.speedruntimer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The picker hands over whatever the user pointed at, and a typeface built from a file that isn't
 * a font draws nothing at all, so the header is what the app has to go on.
 */
class TimerFontsTests {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun acceptsTrueTypeHeader() {
        assertTrue(TimerFonts.hasFontHeader(fontWithHeader(byteArrayOf(0x00, 0x01, 0x00, 0x00))))
    }

    @Test
    fun acceptsPostScriptHeader() {
        assertTrue(TimerFonts.hasFontHeader(fontWithHeader("OTTO".toByteArray(Charsets.US_ASCII))))
    }

    @Test
    fun acceptsCollectionHeader() {
        assertTrue(TimerFonts.hasFontHeader(fontWithHeader("ttcf".toByteArray(Charsets.US_ASCII))))
    }

    @Test
    fun rejectsFileThatIsNotAFont() {
        assertFalse(TimerFonts.hasFontHeader(fontWithHeader("%PDF-1.7".toByteArray(Charsets.US_ASCII))))
    }

    @Test
    fun rejectsEmptyFile() {
        assertFalse(TimerFonts.hasFontHeader(fontWithHeader(ByteArray(0))))
    }

    @Test
    fun rejectsFileShorterThanItsHeader() {
        assertFalse(TimerFonts.hasFontHeader(fontWithHeader("OT".toByteArray(Charsets.US_ASCII))))
    }

    private fun fontWithHeader(header: ByteArray): File =
        folder.newFile().also { file -> file.writeBytes(header + ByteArray(64)) }
}