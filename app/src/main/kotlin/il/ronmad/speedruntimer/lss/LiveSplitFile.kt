package il.ronmad.speedruntimer.lss

import java.io.StringReader
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import kotlin.math.abs
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource

/**
 * One recorded run, as LiveSplit keeps it in the attempt history of an `.lss` file.
 *
 * [startedAt] and [endedAt] are wall clock instants in epoch milliseconds and are only known for
 * files written by LiveSplit 1.6.0 or newer. [time] is the final time of the run, and is zero for
 * an attempt that was reset before finishing.
 */
data class LssAttempt(
    val startedAt: Long?,
    val endedAt: Long?,
    val time: Long
)

/**
 * A split of the run. [personalBest] is a cumulative split time and [bestSegment] the fastest
 * single segment, which is how LiveSplit stores the two comparisons side by side.
 */
data class LssSegment(
    val name: String,
    val personalBest: Long,
    val bestSegment: Long
)

/** A whole `.lss` file: one game, one category, its splits and its attempt history. */
data class LssRun(
    val gameName: String,
    val categoryName: String,
    val offset: Long,
    val attemptCount: Int,
    val attempts: List<LssAttempt>,
    val segments: List<LssSegment>
)

/**
 * Reads and writes LiveSplit splits files (`.lss`).
 *
 * Only the parts of the format that map onto the app's own data are carried over: the game and
 * category names, the segment names with their personal best and best segment times, the timer
 * offset, and the attempt history. Everything else in the file - icons, layout, auto splitter
 * settings, custom variables and the per segment history - is dropped, which LiveSplit accepts: it
 * simply rebuilds the segment history the next time a run is recorded.
 */object LiveSplitFile {

    private const val VERSION = "1.7.0"
    private const val PERSONAL_BEST = "Personal Best"

    /** Fractions of a second are stored with a resolution LiveSplit calls 100 nanoseconds. */
    private const val TICKS_PER_MILLI = 10_000L

    private val timestampFormats = listOf(
        "MM/dd/yyyy HH:mm:ss",
        "yyyy-MM-dd HH:mm:ss.SSS",
        "yyyy-MM-dd HH:mm:ss"
    )

    @Throws(LssParseException::class)
    fun parse(xml: String): LssRun {
        val document = try {
            newDocumentBuilderFactory().newDocumentBuilder()
                .parse(InputSource(StringReader(xml.trimStart('\uFEFF', ' ', '\n', '\r', '\t'))))
        } catch (e: Exception) {
            throw LssParseException(e.message ?: "Couldn't read the file", e)
        }
        val run = document.documentElement
            ?.takeIf { it.tagName == "Run" }
            ?: throw LssParseException("Not a LiveSplit splits file")

        val segments = run.child("Segments")
            ?.childElements("Segment")
            ?.mapIndexed { index, segment ->
                LssSegment(
                    name = segment.childText("Name").ifBlank { "Split ${index + 1}" },
                    personalBest = segment.personalBest(),
                    bestSegment = segment.child("BestSegmentTime").realTime()
                )
            }
            .orEmpty()

        // Files older than LiveSplit 1.6.0 keep a flat RunHistory of times, with the id of the
        // attempt they belong to. Newer files nest the same times inside Attempt elements.
        val attempts = run.child("AttemptHistory")
            ?.childElements("Attempt")
            ?.map { attempt ->
                LssAttempt(
                    startedAt = parseTimestamp(attempt.getAttribute("started")),
                    endedAt = parseTimestamp(attempt.getAttribute("ended")),
                    time = attempt.realTime()
                )
            }
            ?.toMutableList()
            ?: run.child("RunHistory")
                ?.childElements("Time")
                ?.map { LssAttempt(null, null, it.realTime()) }
                ?.toMutableList()
            .orEmpty()

        val attemptCount = run.childText("AttemptCount").toIntOrNull() ?: attempts.size

        return LssRun(
            gameName = run.childText("GameName").ifBlank { "Unknown game" },
            categoryName = run.childText("CategoryName").ifBlank { "Unknown category" },
            offset = parseTime(run.childText("Offset")),
            attemptCount = attemptCount.coerceAtLeast(attempts.size),
            attempts = attempts,
            segments = segments
        )
    }

    fun write(run: LssRun): String {
        val document = newDocument()
        val root = document.createElement("Run").apply {
            setAttribute("version", VERSION)
        }
        document.appendChild(root)

        root.appendChild(document.createElement("GameIcon"))
        root.appendChild(document.textElement("GameName", run.gameName))
        root.appendChild(document.textElement("CategoryName", run.categoryName))

        val metadata = document.createElement("Metadata")
        metadata.appendChild(document.createElement("Run").apply { setAttribute("id", "") })
        metadata.appendChild(
            document.createElement("Platform").apply { setAttribute("usesEmulator", "False") }
        )
        metadata.appendChild(document.createElement("Region"))
        metadata.appendChild(document.createElement("Variables"))
        root.appendChild(metadata)

        root.appendChild(document.textElement("Offset", formatTime(run.offset)))
        root.appendChild(document.textElement("AttemptCount", run.attemptCount.toString()))

        val attemptHistory = document.createElement("AttemptHistory")
        run.attempts.forEachIndexed { index, attempt ->
            val element = document.createElement("Attempt").apply {
                setAttribute("id", index.toString())
            }
            attempt.startedAt?.let { element.setAttribute("started", formatTimestamp(it)) }
                ?: element.setAttribute("isStartedSynced", "False")
            attempt.endedAt?.let { element.setAttribute("ended", formatTimestamp(it)) }
                ?: element.setAttribute("isEndedSynced", "False")
            // A reset attempt has no time of its own, which is written as an empty element.
            element.appendChild(document.textElement("RealTime", attempt.time.asOptionalTime()))
            element.appendChild(document.textElement("GameTime", attempt.time.asOptionalTime()))
            attemptHistory.appendChild(element)
        }
        root.appendChild(attemptHistory)

        val segments = document.createElement("Segments")
        run.segments.forEach { split ->
            val segment = document.createElement("Segment")
            segment.appendChild(document.createElement("Icon"))
            segment.appendChild(document.textElement("Name", split.name))
            val splitTimes = document.createElement("SplitTimes")
            splitTimes.appendChild(
                document.createElement("SplitTime").apply {
                    setAttribute("name", PERSONAL_BEST)
                    // An empty split time means "no time yet", which is not the same as zero.
                    appendChild(document.textElement("RealTime", split.personalBest.asOptionalTime()))
                    appendChild(document.textElement("GameTime", split.personalBest.asOptionalTime()))
                }
            )
            segment.appendChild(splitTimes)
            segment.appendChild(document.textElement("BestSegmentTime", formatTime(split.bestSegment)))
            segments.appendChild(segment)
        }
        root.appendChild(segments)

        val transformer = TransformerFactory.newInstance().newTransformer()
        transformer.setOutputProperty(OutputKeys.INDENT, "yes")
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8")
        transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2")
        return StringWriter().also { transformer.transform(DOMSource(document), StreamResult(it)) }.toString()
    }

    /**
     * Parses a LiveSplit time span. Both what LiveSplit writes and what other tools produce are
     * understood: an optional sign, an optional hours field, and an optional fraction of a second.
     * An empty element means no time at all, which is zero here.
     */
    fun parseTime(text: String?): Long {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty()) return 0L
        val negative = trimmed.startsWith("-")
        val body = trimmed.removePrefix("-").removePrefix("+")
        val seconds = body.split(':')
            .map { it.toDoubleOrNull() ?: throw LssParseException("\"$trimmed\" is not a time") }
            .fold(0.0) { total, part -> total * 60 + part }
        val millis = Math.round(seconds * 1000)
        return if (negative) -millis else millis
    }

    /** Formats a time span the way LiveSplit writes it, down to its 100 nanosecond resolution. */
    fun formatTime(millis: Long): String {
        val time = abs(millis)
        val ticks = (time % 1000) * TICKS_PER_MILLI
        return buildString {
            if (millis < 0) append('-')
            append("%02d:%02d:%02d.%07d".format(time / 3_600_000, time / 60_000 % 60, time / 1000 % 60, ticks))
        }
    }

    private fun Element.personalBest(): Long =
        child("SplitTimes")
            ?.childElements("SplitTime")
            ?.firstOrNull { it.getAttribute("name") == PERSONAL_BEST }
            .realTime()

    /**
     * The real time of a time element. LiveSplit 1.6.0 nested it in a RealTime child, and older
     * files wrote it straight into the element, so both are understood.
     */
    private fun Element?.realTime(): Long {
        if (this == null) return 0L
        val nested = childText("RealTime")
        return parseTime(nested.ifBlank { textContent })
    }

    private fun Element.child(name: String): Element? =
        childElements(name).firstOrNull()

    private fun Element.childElements(name: String): List<Element> {
        val children = childNodes
        return (0 until children.length)
            .map { children.item(it) }
            .filterIsInstance<Element>()
            .filter { it.tagName == name }
    }

    private fun Element.childText(name: String): String = child(name)?.textContent?.trim().orEmpty()

    private fun parseTimestamp(text: String?): Long? {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        for (pattern in timestampFormats) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).parse(trimmed)
            }.getOrNull()
            if (parsed != null) return parsed.time
        }
        return null
    }

    /**
     * LiveSplit's own saver writes timestamps as `MM/dd/yyyy HH:mm:ss`, and its parser has no
     * fallback: a `started`/`ended` attribute it cannot read fails the whole file. The first entry
     * of [timestampFormats] is that format, so writing and reading agree with LiveSplit.
     */
    private fun formatTimestamp(millis: Long): String =
        SimpleDateFormat(timestampFormats.first(), Locale.US).format(Date(millis))

    private fun org.w3c.dom.Document.textElement(name: String, value: String): Element {
        val element = createElement(name)
        element.textContent = value
        return element
    }

    private fun newDocument(): Document =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument()

    /** LiveSplit reads an empty element as "no time", which is how a reset attempt is stored. */
    private fun Long.asOptionalTime() = if (this == 0L) "" else formatTime(this)

    /**
     * Splits files come from other people's machines, so the parser is locked down against the
     * usual XML attacks before it is handed a document.
     */
    private fun newDocumentBuilderFactory(): DocumentBuilderFactory =
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { setFeature("http://javax.xml.XMLConstants/feature/secure-processing", true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "") }
            runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "") }
        }
}

class LssParseException(message: String, cause: Throwable? = null) : Exception(message, cause)
