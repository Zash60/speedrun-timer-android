package il.ronmad.speedruntimer

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.provider.DocumentsContract
import android.util.DisplayMetrics
import android.util.TypedValue
import androidx.preference.PreferenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlin.io.DEFAULT_BUFFER_SIZE
import kotlin.math.roundToInt

/**
 * Storage and loading for the typeface the timer's digits are drawn with.
 *
 * A picked font is copied into the app's private storage for the same reason pictures are (see
 * [Images]): the read permission a picker grants is temporary, and the timer service has to load
 * the same file much later, on top of whichever app is being run.
 */
object TimerFonts {

    private const val DIRECTORY = "fonts"
    private const val FALLBACK_NAME = "timer_font"
    private const val BUNDLED_ASSET = "fonts/digital-7.ttf"

    /** Bigger than any real typeface, so a mislabelled file can't be used to fill up storage. */
    private const val MAX_FONT_BYTES = 8L * 1024 * 1024

    /** How the bundled font is named in settings, where there is no file name to show. */
    const val BUNDLED_NAME = "Digital 7"

    /**
     * The four bytes every sfnt container starts with: version 1.0 TrueType outlines, CFF outlines
     * ("OTTO"), the older TrueType tag, and a font collection.
     */
    private val FONT_HEADERS = setOf("\u0000\u0001\u0000\u0000", "OTTO", "true", "ttcf")

    /** Every character the clock puts on screen, one per view. */
    private const val CLOCK_GLYPHS = "0123456789:-."

    /** A typeface holds a native handle that is worth more than the file it came from, so it is
     *  kept alive rather than rebuilt for every view that draws the clock. */
    private val loaded = HashMap<String, Typeface>()

    /** The font file the user chose, or null while the bundled one is in use. */
    fun chosenPath(context: Context): String? {
        val path = PreferenceManager.getDefaultSharedPreferences(context)
            .getString(context.getString(R.string.key_pref_timer_font), null)
        // Clearing the app's storage takes the file with it, so a saved path proves nothing on
        // its own. Anything unreadable falls back to the bundled font instead.
        return path?.takeIf { File(it).exists() }
    }

    /** The name to show in settings for whichever font is in use. */
    fun name(context: Context): String = chosenPath(context)
        ?.let { File(it).nameWithoutExtension }
        ?: BUNDLED_NAME

    /** The typeface the timer draws its digits with. */
    fun typeface(context: Context): Typeface =
        chosenPath(context)?.let(::load) ?: bundled(context)

    /** The typeface for [path] if it is already loaded, so a screen that redraws often doesn't
     *  read the font file again for every row it shows. */
    fun cachedTypeface(path: String): Typeface? = synchronized(loaded) { loaded[path] }

    /** Reads [path] as a typeface off the main thread, or null if it can't be read as one. */
    suspend fun typefaceAt(path: String): Typeface? = withContext(Dispatchers.IO) { load(path) }

    /** Deletes a stored font and drops it from the cache. */
    fun delete(path: String?) {
        if (path.isNullOrBlank()) return
        synchronized(loaded) { loaded.remove(path) }
        File(path).delete()
    }

    /**
     * Copies the picked font into the app's storage, keeping the picked file's own name so the
     * settings summary can show which font is in use. Returns the stored path, or null if the file
     * couldn't be read or turned out not to be a font.
     */
    suspend fun store(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        val directory = File(context.filesDir, DIRECTORY)
        if (!directory.exists() && !directory.mkdirs()) return@withContext null

        val target = File(directory, fileNameFor(context, uri))
        // A copy that is cut short — by a picker that gave up, or by the process being killed —
        // would otherwise be left behind as the chosen font, so the file is only moved into place
        // once it has been read as one.
        val partial = File(directory, "${target.name}.partial")
        try {
            var withinLimit = false
            context.contentResolver.openInputStream(uri)?.use { input ->
                partial.outputStream().use { output -> withinLimit = copyBounded(input, output) }
            } ?: return@withContext null

            if (!withinLimit || !hasFontHeader(partial)) {
                partial.delete()
                return@withContext null
            }
            if (!partial.renameTo(target)) {
                // Some filesystems refuse to rename onto an existing file.
                target.delete()
                if (!partial.renameTo(target)) {
                    partial.delete()
                    return@withContext null
                }
            }
            // The same name can be picked again with different contents behind it.
            synchronized(loaded) { loaded.remove(target.absolutePath) }
            target.absolutePath
        } catch (e: Exception) {
            partial.delete()
            null
        }
    }

    /** The typeface shipped with the app, used whenever no font has been chosen. */
    fun bundled(context: Context): Typeface = synchronized(loaded) {
        loaded.getOrPut(BUNDLED_ASSET) { Typeface.createFromAsset(context.assets, BUNDLED_ASSET) }
    }

    /**
     * The width every glyph of the clock is drawn in: the widest of the characters it shows.
     *
     * The clock is one view per glyph, laid out side by side, so a font that doesn't give every
     * digit the same advance — which is every font that isn't monospaced — moves the whole row
     * sideways each time a digit changes, several times a second. A monospaced font measures the
     * width its glyphs already took, so the clock looks exactly as it did before.
     */
    fun glyphWidthPx(typeface: Typeface, textSizeSp: Float, metrics: DisplayMetrics): Int {
        val paint = Paint().apply {
            this.typeface = typeface
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSizeSp, metrics)
        }
        return CLOCK_GLYPHS.maxOf { paint.measureText(it.toString()) }.roundToInt()
    }

    /** Copies at most [MAX_FONT_BYTES], so a mislabelled pick can't fill up the user's storage. */
    private fun copyBounded(input: InputStream, output: OutputStream): Boolean {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var copied = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return copied <= MAX_FONT_BYTES
            copied += read
            if (copied > MAX_FONT_BYTES) return false
            output.write(buffer, 0, read)
        }
    }

    private fun load(path: String): Typeface? = synchronized(loaded) {
        loaded[path] ?: runCatching { Typeface.createFromFile(path) }.getOrNull()
            ?.also { loaded[path] = it }
    }

    /** Picks the stored name apart from the picked one, keeping the extension so the file still
     *  looks like a font to anything browsing the app's storage. */
    private fun fileNameFor(context: Context, uri: Uri): String {
        val picked = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull().orEmpty()

        val dot = picked.lastIndexOf('.')
        val stem = (if (dot > 0) picked.substring(0, dot) else picked)
            .filter { it.isLetterOrDigit() || it == '-' || it == '_' }
            .take(32)
            .trim('_')
            .ifBlank { FALLBACK_NAME }
        val extension = (if (dot > 0) picked.substring(dot + 1) else "ttf")
            .filter { it.isLetterOrDigit() }
            .take(8)
            .ifBlank { "ttf" }
        return "$stem.$extension"
    }

    /**
     * [Typeface.createFromFile] answers a broken typeface rather than failing on a file that
     * isn't a font, which renders as empty digits rather than as an error, so the file's own
     * signature is what decides this.
     */
    internal fun hasFontHeader(file: File): Boolean = try {
        file.inputStream().use { stream ->
            val header = ByteArray(4)
            stream.read(header) == 4 && header.toString(Charsets.ISO_8859_1) in FONT_HEADERS
        }
    } catch (e: Exception) {
        false
    }
}