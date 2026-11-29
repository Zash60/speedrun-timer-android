package il.ronmad.speedruntimer

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import il.ronmad.speedruntimer.data.AppDatabase
import il.ronmad.speedruntimer.data.GameRepository
import il.ronmad.speedruntimer.data.splitTimeOf
import il.ronmad.speedruntimer.lss.LiveSplitFile
import il.ronmad.speedruntimer.lss.LssRun
import il.ronmad.speedruntimer.lss.LssSegment
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device checks for the bugs the audit turned up. Each test pins one of them, so a regression
 * fails here rather than silently corrupting a run or crashing the app.
 */
@RunWith(AndroidJUnit4::class)
class FixedBugsInstrumentedTest {

    private lateinit var database: AppDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AppDatabase::class.java
        ).allowMainThreadQueries().build()
        GameRepository.initializeWith(database)
    }

    @After
    fun tearDown() {
        database.close()
        // The repository is shared with the app this suite runs alongside, so it goes back to the
        // real database when these tests are done with the in-memory one.
        GameRepository.initialize(ApplicationProvider.getApplicationContext())
    }

    /**
     * LiveSplit stores "Personal Best" as a cumulative time while a split stores the duration of
     * its own segment, so importing has to difference them. Importing three cumulative PBs of 10s,
     * 25s and 40s has to yield segments of 10s, 15s and 15s, not 10s, 25s and 40s.
     */
    @Test
    fun importTurnsCumulativePersonalBestsIntoSegmentDurations() = runBlocking {
        val run = LssRun(
            gameName = "Kirby's Dream Land",
            categoryName = "Normal",
            offset = 0L,
            attemptCount = 0,
            attempts = emptyList(),
            segments = listOf(
                LssSegment("Green Greens", 10_000L, 10_000L),
                LssSegment("Castle LoLoLo", 25_000L, 15_000L),
                LssSegment("Big Kabula", 40_000L, 15_000L)
            )
        )

        val categoryId = GameRepository.importLssRun(run)
        val splits = GameRepository.getSplits(categoryId)

        assertEquals(listOf(10_000L, 15_000L, 15_000L), splits.map { it.pbTime })
        // The cumulative time of the last split is the category's personal best.
        assertEquals(40_000L, GameRepository.getCategoryById(categoryId)!!.bestTime)
        // And folding the durations back together has to reproduce the cumulative times.
        assertEquals(40_000L, splits.splitTimeOf(splits.last(), il.ronmad.speedruntimer.Comparison.PERSONAL_BEST))
    }

    /** The other half of the same conversion: exporting a category has to re-cumulate. */
    @Test
    fun exportRebuildsCumulativePersonalBests() = runBlocking {
        val category = GameRepository.importLssRun(
            LssRun(
                gameName = "Tron: Evolution",
                categoryName = "Any%",
                offset = 0L,
                attemptCount = 0,
                attempts = emptyList(),
                segments = listOf(
                    LssSegment("Green Greens", 10_000L, 9_000L),
                    LssSegment("Castle LoLoLo", 25_000L, 14_000L)
                )
            )
        ).let { GameRepository.getCategoryById(it)!! }

        val exported = GameRepository.toLssRun(category)

        assertEquals(listOf(10_000L, 25_000L), exported.segments.map { it.personalBest })
        // Best segments are durations in LiveSplit too, so they must pass through untouched.
        assertEquals(listOf(9_000L, 14_000L), exported.segments.map { it.bestSegment })
    }

    /**
     * A run is recorded once, so recording it must bump the run count once. Writing the personal
     * best through updateCategory as well used to leave every PB's run count one too high.
     */
    @Test
    fun recordingARunBumpsTheRunCountExactlyOnce() = runBlocking {
        val category = GameRepository.addCategory(GameRepository.addGame("Super Metroid"), "Any%")

        GameRepository.setCategoryBestTime(category.id, 5_000L)
        GameRepository.applyRunToSplits(category.id, listOf(5_000L), isNewPb = true)
        GameRepository.recordAttempt(category.id, 1_000L, 6_000L, 5_000L)

        assertEquals(1, GameRepository.getCategoryById(category.id)!!.runCount)
        assertEquals(1, GameRepository.getAttempts(category.id).size)

        // A second, slower run is still just one more attempt and does not touch the personal best.
        GameRepository.recordAttempt(category.id, 10_000L, 21_000L, 11_000L)

        val after = GameRepository.getCategoryById(category.id)!!
        assertEquals(2, after.runCount)
        assertEquals(5_000L, after.bestTime)
        assertEquals(2, GameRepository.getAttempts(category.id).size)
    }

    /** Deleting a category takes its splits with it, so their pictures have to go too. */
    @Test
    fun deletingACategoryDeletesThePicturesOfItsSplits() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dir = File(context.filesDir, "images").apply { mkdirs() }
        val picture = File(dir, "split-picture.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        val category = GameRepository.addCategory(GameRepository.addGame("Metroid"), "Any%")
        val split = GameRepository.addSplit(category.id, "Bomb Torizo", 0)
        GameRepository.setSplitImage(split, picture.absolutePath)
        assertTrue(picture.exists())

        GameRepository.removeCategories(listOf(category.id))

        assertEquals(0, GameRepository.getSplits(category.id).size)
        assertTrue("the picture of a deleted split must not be left behind", !picture.exists())
    }

    /** A timestamp the real LiveSplit writes has to survive a round trip through the parser. */
    @Test
    fun writesTimestampsLiveSplitCanReadBack() {
        val written = LiveSplitFile.write(
            LssRun(
                gameName = "x",
                categoryName = "Any%",
                offset = 0L,
                attemptCount = 1,
                attempts = listOf(
                    il.ronmad.speedruntimer.lss.LssAttempt(1_440_537_600_000L, 1_440_541_200_000L, 36_000L)
                ),
                segments = emptyList()
            )
        )

        val parsed = LiveSplitFile.parse(written).attempts.single()
        assertNotNull(parsed.startedAt)
        assertNotNull(parsed.endedAt)
        assertEquals(3_600_000L, parsed.endedAt!! - parsed.startedAt!!)
    }

    /** A payload speedrun.com returns that isn't the documented shape must not take the app down. */
    @Test
    fun aGameWithNoCategoriesOrVariablesIsParsedWithoutThrowing() {
        val parsed = LiveSplitFile.parse(
            """
            <Run version="1.7.0"><GameName>x</GameName><Segments /></Run>
            """.trimIndent()
        )

        assertEquals("x", parsed.gameName)
        assertTrue(parsed.segments.isEmpty())
    }
}