package il.ronmad.speedruntimer

import il.ronmad.speedruntimer.lss.LiveSplitFile
import il.ronmad.speedruntimer.lss.LssAttempt
import il.ronmad.speedruntimer.lss.LssParseException
import il.ronmad.speedruntimer.lss.LssRun
import il.ronmad.speedruntimer.lss.LssSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSplitFileTests {

    @Test
    fun readsTheSplitsOfARun() {
        val run = LiveSplitFile.parse(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <Run version="1.7.0">
              <GameIcon />
              <GameName>Kirby's Dream Land</GameName>
              <CategoryName>Normal</CategoryName>
              <Offset>00:00:00</Offset>
              <AttemptCount>2</AttemptCount>
              <AttemptHistory>
                <Attempt id="1" />
                <Attempt id="2" started="2020-06-01 12:00:00" ended="2020-06-01 12:30:00">
                  <RealTime>00:29:41.1422649</RealTime>
                  <GameTime>00:29:41.1422649</GameTime>
                </Attempt>
              </AttemptHistory>
              <Segments>
                <Segment>
                  <Icon />
                  <Name>Green Greens</Name>
                  <SplitTimes>
                    <SplitTime name="Personal Best">00:01:39.3900000</SplitTime>
                    <SplitTime name="World Record">00:01:37</SplitTime>
                  </SplitTimes>
                  <BestSegmentTime>00:01:36.6011740</BestSegmentTime>
                  <SegmentHistory>
                    <Time id="65">00:01:36.6011740</Time>
                  </SegmentHistory>
                </Segment>
              </Segments>
            </Run>
            """.trimIndent()
        )

        assertEquals("Kirby's Dream Land", run.gameName)
        assertEquals("Normal", run.categoryName)
        assertEquals(0L, run.offset)
        assertEquals(2, run.attemptCount)

        val split = run.segments.single()
        assertEquals("Green Greens", split.name)
        assertEquals(99_390L, split.personalBest)
        assertEquals(96_601L, split.bestSegment)

        assertEquals(2, run.attempts.size)
        assertEquals(LssAttempt(null, null, 0L), run.attempts[0])
        assertEquals(1_781_142L, run.attempts[1].time)
    }

    @Test
    fun readsTheRunHistoryOfOlderFiles() {
        // LiveSplit 1.3 and older keep a flat list of attempt times instead of Attempt elements.
        val run = LiveSplitFile.parse(
            """
            <Run version="1.3">
              <GameName>Kirby's Dream Land</GameName>
              <CategoryName>Normal</CategoryName>
              <AttemptCount>65</AttemptCount>
              <RunHistory>
                <Time id="1"></Time>
                <Time id="65">00:13:43.1730805</Time>
              </RunHistory>
              <Segments />
            </Run>
            """.trimIndent()
        )

        assertEquals(listOf(0L, 823_173L), run.attempts.map { it.time })
        assertEquals(65, run.attemptCount)
    }

    @Test
    fun readsTheNestedTimesOfRecentFiles() {
        // LiveSplit 1.6.0 moved every time into a RealTime child of its element.
        val run = LiveSplitFile.parse(
            """
            <Run version="1.6.0">
              <Segments>
                <Segment>
                  <Name>Green Greens</Name>
                  <SplitTimes>
                    <SplitTime name="Personal Best">
                      <RealTime>00:00:52.6050000</RealTime>
                      <GameTime>00:00:52.6050000</GameTime>
                    </SplitTime>
                  </SplitTimes>
                  <BestSegmentTime>
                    <RealTime>00:00:47.1780000</RealTime>
                    <GameTime>00:00:49.7325244</GameTime>
                  </BestSegmentTime>
                </Segment>
              </Segments>
              <AttemptHistory>
                <Attempt id="2"><RealTime>01:55:11.1422649</RealTime></Attempt>
                <Attempt id="3" />
              </AttemptHistory>
            </Run>
            """.trimIndent()
        )

        val split = run.segments.single()
        assertEquals(52_605L, split.personalBest)
        assertEquals(47_178L, split.bestSegment)
        assertEquals(listOf(6_911_142L, 0L), run.attempts.map { it.time })
    }

    @Test
    fun writesAFileThatReadsBackUnchanged() {
        val original = LssRun(
            gameName = "Tron: Evolution",
            categoryName = "Any% NG+",
            offset = -2_000L,
            attemptCount = 2,
            attempts = listOf(
                LssAttempt(1_000L, 61_000L, 59_000L),
                LssAttempt(null, null, 0L)
            ),
            segments = listOf(
                LssSegment("Green Greens", 99_390L, 96_601L),
                LssSegment("Castle LoLoLo", 0L, 0L)
            )
        )

        val roundTripped = LiveSplitFile.parse(LiveSplitFile.write(original))

        assertEquals(original.gameName, roundTripped.gameName)
        assertEquals(original.categoryName, roundTripped.categoryName)
        assertEquals(original.offset, roundTripped.offset)
        assertEquals(original.attemptCount, roundTripped.attemptCount)
        assertEquals(original.attempts, roundTripped.attempts)
        assertEquals(original.segments, roundTripped.segments)
    }

    @Test
    fun writesTimesTheWayLiveSplitDoes() {
        assertEquals("00:00:00.0000000", LiveSplitFile.formatTime(0L))
        assertEquals("00:01:39.3900000", LiveSplitFile.formatTime(99_390L))
        assertEquals("-00:00:02.0000000", LiveSplitFile.formatTime(-2_000L))
        // A hundred nanoseconds is the finest resolution LiveSplit stores, so it's the finest
        // that survives the trip through a file.
        assertEquals(99_390L, LiveSplitFile.parseTime(LiveSplitFile.formatTime(99_390L)))
    }

    @Test
    fun readsEveryTimeShapeLiveSplitProduces() {
        assertEquals(0L, LiveSplitFile.parseTime(null))
        assertEquals(0L, LiveSplitFile.parseTime("  "))
        assertEquals(0L, LiveSplitFile.parseTime("0"))
        assertEquals(59_142L, LiveSplitFile.parseTime("00:00:59.1422649"))
        assertEquals(3_600_000L, LiveSplitFile.parseTime("01:00:00"))
        assertEquals(99_000_000L, LiveSplitFile.parseTime("27:30:00"))
        assertEquals(-2_000L, LiveSplitFile.parseTime("-00:00:02"))
    }

    @Test
    fun readsFilesThatStartWithAByteOrderMark() {
        // LiveSplit writes a UTF-8 mark before the declaration, which an XML parser rejects.
        val run = LiveSplitFile.parse("\uFEFF<?xml version=\"1.0\"?><Run version=\"1.7.0\"><GameName>x</GameName></Run>")

        assertEquals("x", run.gameName)
    }

    @Test
    fun refusesFilesThatAreNotSplitsFiles() {
        assertThrowsLssParse { LiveSplitFile.parse("<html><body>404</body></html>") }
        assertThrowsLssParse { LiveSplitFile.parse("not xml at all") }
    }

    @Test
    fun refusesAnExternalEntity() {
        val withDoctype = """
            <?xml version="1.0"?>
            <!DOCTYPE Run [<!ENTITY x SYSTEM "file:///etc/passwd">]>
            <Run version="1.7.0"><GameName>&x;</GameName></Run>
        """.trimIndent()

        assertThrowsLssParse { LiveSplitFile.parse(withDoctype) }
    }

    @Test
    fun fallsBackToUsableNames() {
        val run = LiveSplitFile.parse("<Run version=\"1.7.0\"><Segments /></Run>")

        assertEquals("Unknown game", run.gameName)
        assertEquals("Unknown category", run.categoryName)
        assertTrue(run.segments.isEmpty())
        assertTrue(run.attempts.isEmpty())
    }

    @Test
    fun namesAnUntitledSegmentAfterItsPosition() {
        val run = LiveSplitFile.parse(
            "<Run version=\"1.7.0\"><Segments><Segment /><Segment /></Segments></Run>"
        )

        assertEquals(listOf("Split 1", "Split 2"), run.segments.map { it.name })
    }

    @Test
    fun readsTheTimestampsLiveSplitActuallyWrites() {
        // LiveSplit's saver writes MM/dd/yyyy HH:mm:ss, and its parser has no fallback for a
        // timestamp it cannot read, so writing anything else makes the whole file unreadable.
        val run = LiveSplitFile.parse(
            """
            <Run version="1.7.0">
              <AttemptHistory>
                <Attempt id="1" started="08/30/2015 19:18:51" ended="08/30/2015 19:31:14" />
              </AttemptHistory>
            </Run>
            """.trimIndent()
        )

        val attempt = run.attempts.single()
        assertNotNull(attempt.startedAt)
        assertNotNull(attempt.endedAt)
        // 19:18:51 to 19:31:14 is 12 minutes and 23 seconds.
        assertEquals((12 * 60 + 23) * 1000L, attempt.endedAt!! - attempt.startedAt!!)
    }

    @Test
    fun writesTimestampsTheWayLiveSplitReadsThem() {
        val written = LiveSplitFile.write(
            LssRun(
                gameName = "x",
                categoryName = "Any%",
                offset = 0L,
                attemptCount = 1,
                attempts = listOf(LssAttempt(1_440_537_600_000L, 1_440_541_200_000L, 36_000L)),
                segments = emptyList()
            )
        )

        // The written timestamps have to be MM/dd/yyyy HH:mm:ss, since that is the only shape LiveSplit's
        // own parser accepts. The exact wall clock depends on the default time zone, so only the
        // shape is asserted here.
        assertTrue(
            Regex("""started="\d{2}/\d{2}/\d{4} \d{2}:\d{2}:\d{2}"""").containsMatchIn(written)
        )
        assertTrue(
            Regex("""ended="\d{2}/\d{2}/\d{4} \d{2}:\d{2}:\d{2}"""").containsMatchIn(written)
        )
    }

    @Test
    fun skipsAttemptsWithoutAStart() {
        val run = LiveSplitFile.parse(
            """
            <Run version="1.7.0">
              <AttemptHistory>
                <Attempt id="1" started="2020-06-01 12:00:00" isEndedSynced="False" />
              </AttemptHistory>
            </Run>
            """.trimIndent()
        )

        val attempt = run.attempts.single()
        assertNull(attempt.endedAt)
        assertEquals(0L, attempt.time)
    }

    private fun assertThrowsLssParse(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected an LssParseException")
        } catch (expected: LssParseException) {
            assertTrue(expected.message!!.isNotBlank())
        }
    }
}
