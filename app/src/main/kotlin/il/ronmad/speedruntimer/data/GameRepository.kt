package il.ronmad.speedruntimer.data

import android.content.Context
import androidx.room.withTransaction
import il.ronmad.speedruntimer.Comparison
import il.ronmad.speedruntimer.Images
import il.ronmad.speedruntimer.lss.LssAttempt
import il.ronmad.speedruntimer.lss.LssRun
import il.ronmad.speedruntimer.lss.LssSegment

/**
 * Single entry point to the app's persistent state.
 *
 * All operations are suspending and main-safe: Room runs the generated DAO code on its own
 * executor, so callers can invoke them straight from `lifecycleScope.launch`.
 */
object GameRepository {

    private lateinit var database: AppDatabase

    private val gameDao get() = database.gameDao()
    private val categoryDao get() = database.categoryDao()
    private val splitDao get() = database.splitDao()
    private val attemptDao get() = database.attemptDao()

    fun initialize(context: Context) {
        database = AppDatabase.get(context.applicationContext)
    }

    /** Points the repository at a specific database. Only the instrumented tests need this. */
    internal fun initializeWith(database: AppDatabase) {
        this.database = database
    }
    //region Games

    suspend fun getAllGames(): List<Game> = gameDao.getAllGames()

    suspend fun countGames(): Int = gameDao.countGames()

    suspend fun getGameById(id: Long): Game? = gameDao.getGameById(id)

    suspend fun getGameByName(name: String): Game? = gameDao.getGameByName(name)

    suspend fun gameExists(name: String): Boolean = gameDao.gameExists(name) > 0

    suspend fun addGame(name: String): Game {
        val id = gameDao.insertGame(Game(name = name))
        return Game(id = id, name = name)
    }

    /** Renames a game and keeps the denormalized game name on its categories in sync. */
    suspend fun renameGame(game: Game, newName: String) = database.withTransaction {
        gameDao.updateGame(game.copy(name = newName))
        gameDao.renameCategoriesOfGame(game.id, newName)
    }

    suspend fun setTimerPosition(gameId: Long, x: Int, y: Int) {
        val game = gameDao.getGameById(gameId) ?: return
        if (game.timerX == x && game.timerY == y) return
        gameDao.updateGame(game.copy(timerX = x, timerY = y))
    }

    /** Points a game at a stored background image, or at nothing when [path] is null. */
    suspend fun setGameImage(game: Game, path: String?) = gameDao.updateGameImage(game.id, path)

    suspend fun removeGames(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val orphaned = gameDao.getImagePathsOfGames(ids.toList()) +
                splitDao.getImagePathsOfSplitsOfGames(ids.toList())
        gameDao.deleteGames(ids.toList())
        Images.deleteAll(orphaned)
    }

    //endregion

    //region Categories

    suspend fun getCategories(gameId: Long): List<Category> = categoryDao.getCategories(gameId)

    suspend fun getCategoriesByIds(ids: Collection<Long>): List<Category> =
        if (ids.isEmpty()) emptyList() else categoryDao.getCategoriesByIds(ids.toList())

    suspend fun getCategoryById(id: Long): Category? = categoryDao.getCategoryById(id)

    suspend fun getCategoryByName(gameName: String, categoryName: String): Category? =
        categoryDao.getCategoryByName(gameName, categoryName)

    suspend fun categoryExists(gameId: Long, name: String): Boolean =
        categoryDao.categoryExists(gameId, name) > 0

    suspend fun countCategories(gameId: Long): Int = categoryDao.countCategories(gameId)

    suspend fun addCategory(game: Game, name: String): Category = database.withTransaction {
        val position = categoryDao.nextCategoryPosition(game.id)
        val id = categoryDao.insertCategory(
            Category(gameId = game.id, gameName = game.name, name = name, position = position)
        )
        Category(
            id = id,
            gameId = game.id,
            gameName = game.name,
            name = name,
            position = position
        )
    }

    suspend fun updateCategory(category: Category, name: String, bestTime: Long, runCount: Int) =
        categoryDao.updateCategoryData(category.id, name, bestTime, runCount)

    /** Records a new personal best without touching the run count, which recordAttempt owns. */
    suspend fun setCategoryBestTime(categoryId: Long, bestTime: Long) =
        categoryDao.updateCategoryBestTime(categoryId, bestTime)

    suspend fun setCategoryBestTimeFromSplits(categoryId: Long) = database.withTransaction {
        val total = splitDao.getSplits(categoryId).sumOf { it.pbTime }
        val category = categoryDao.getCategoryById(categoryId) ?: return@withTransaction
        categoryDao.updateCategoryTotals(categoryId, total, category.playTime)
    }

    suspend fun removeCategories(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        // The split rows go with the category by cascade, so their pictures have to be collected
        // before the delete, while there are still rows to point at them.
        val orphaned = splitDao.getImagePathsOfSplitsOfCategories(ids.toList())
        categoryDao.deleteCategories(ids.toList())
        Images.deleteAll(orphaned)
    }

    //endregion

    //region Splits

    suspend fun getSplits(categoryId: Long): List<Split> = splitDao.getSplits(categoryId)

    suspend fun getSplitById(id: Long): Split? = splitDao.getSplitById(id)

    suspend fun splitExists(categoryId: Long, name: String): Boolean =
        splitDao.splitExists(categoryId, name) > 0

    suspend fun addSplit(categoryId: Long, name: String, position: Int): Split =
        database.withTransaction {
            val current = splitDao.getSplits(categoryId).toMutableList()
            val target = position.coerceIn(0, current.size)
            val inserted = Split(
                id = splitDao.insertSplit(Split(categoryId = categoryId, name = name, position = target)),
                categoryId = categoryId,
                name = name,
                position = target
            )
            current.add(target, inserted)
            rewriteSplitPositions(current)
            inserted
        }

    /**
     * Applies an edit to a split. A best segment can never be slower than the personal best,
     * and a split without a best segment falls back to its personal best.
     */
    suspend fun updateSplit(split: Split, name: String, pbTime: Long, bestTime: Long) =
        splitDao.updateSplit(
            split.copy(name = name, pbTime = pbTime, bestTime = capToBest(pbTime, bestTime))
        )

    /** Points a split at a stored picture, or at nothing when [path] is null. */
    suspend fun setSplitImage(split: Split, path: String?) = splitDao.updateSplitImage(split.id, path)

    suspend fun moveSplit(split: Split, newPosition: Int) = database.withTransaction {
        val current = splitDao.getSplits(split.categoryId).toMutableList()
        val from = current.indexOfFirst { it.id == split.id }
        if (from < 0) return@withTransaction
        val to = newPosition.coerceIn(0, current.lastIndex)
        if (from == to) return@withTransaction
        current.add(to, current.removeAt(from))
        rewriteSplitPositions(current)
    }

    suspend fun removeSplits(ids: Collection<Long>) = database.withTransaction {
        if (ids.isEmpty()) return@withTransaction
        val orphaned = splitDao.getImagePathsOfSplits(ids.toList())
        val categoryIds = splitDao.getCategoryIdsOfSplits(ids.toList())
        splitDao.deleteSplits(ids.toList())
        categoryIds.forEach { rewriteSplitPositions(splitDao.getSplits(it)) }
        Images.deleteAll(orphaned)
    }

    suspend fun clearSplits(categoryId: Long) = splitDao.clearSplits(categoryId)

    /**
     * Folds the segment times of a finished run into the category's splits.
     *
     * @param segmentTimes per-split segment times, in order
     * @param isNewPb whether the run was recorded as a new personal best for the category
     */
    suspend fun applyRunToSplits(categoryId: Long, segmentTimes: List<Long>, isNewPb: Boolean) =
        database.withTransaction {
            splitDao.getSplits(categoryId).forEachIndexed { index, split ->
                applySegmentTime(split, segmentTimes.getOrElse(index) { 0L }, isNewPb)
            }
        }

    private suspend fun applySegmentTime(split: Split, segmentTime: Long, isNewPb: Boolean) {
        if (segmentTime == 0L) return
        var pbTime = split.pbTime
        var bestTime = split.bestTime
        if (isNewPb) {
            pbTime = segmentTime
            bestTime = capToBest(pbTime, bestTime)
        }
        if (bestTime == 0L || segmentTime < bestTime) {
            bestTime = capToBest(pbTime, segmentTime)
        }
        if (pbTime != split.pbTime || bestTime != split.bestTime) {
            splitDao.updateSplit(split.copy(pbTime = pbTime, bestTime = bestTime))
        }
    }

    /**
     * Clamps a best segment to the personal best it belongs to, since a segment can never take
     * longer than the split it ends. A split that has no personal best yet has nothing to clamp
     * against, so its fastest segment is kept as it is.
     */
    private fun capToBest(pbTime: Long, bestTime: Long): Long = when {
        bestTime == 0L -> pbTime
        pbTime == 0L -> bestTime
        else -> bestTime.coerceAtMost(pbTime)
    }

    private suspend fun rewriteSplitPositions(splits: List<Split>) {
        splits.forEachIndexed { index, split ->
            if (split.position != index) splitDao.updateSplitPosition(split.id, index)
        }
    }

    //endregion

    //region Attempts

    suspend fun getAttempts(categoryId: Long): List<Attempt> = attemptDao.getAttempts(categoryId)

    /**
     * Appends an attempt to a category's history and folds it into the category's playtime.
     *
     * @param startedAt when the attempt was started, or null when that isn't known
     * @param endedAt when it was ended, or null when it never was
     * @param time the final time of the run, or zero when the attempt was reset early
     */
    suspend fun recordAttempt(categoryId: Long, startedAt: Long?, endedAt: Long?, time: Long) =
        database.withTransaction {
            val duration = attemptDuration(startedAt, endedAt, time)
            attemptDao.insertAttempt(
                Attempt(
                    categoryId = categoryId,
                    startedAt = startedAt,
                    endedAt = endedAt,
                    time = time,
                    duration = duration
                )
            )
            categoryDao.incrementRunCount(categoryId)
            if (duration > 0L) {
                val category = categoryDao.getCategoryById(categoryId) ?: return@withTransaction
                categoryDao.updateCategoryTotals(
                    categoryId, category.bestTime, category.playTime + duration
                )
            }
        }

    /**
     * How long an attempt took from start to end, falling back to the run's own time when the
     * attempt has no known start, which is how LiveSplit derives it too.
     */
    private fun attemptDuration(startedAt: Long?, endedAt: Long?, time: Long): Long {
        val duration = startedAt?.let { start -> endedAt?.let { end -> end - start } }
        return (duration ?: time).coerceAtLeast(0L)
    }

    //endregion

    //region LiveSplit

    /**
     * Brings a whole LiveSplit run into the app as a game, one of its categories, and that
     * category's splits and attempt history.
     *
     * The game is reused when one with that name is already there, and so is the category: the
     * file is the source of truth for the pair it names, so importing it twice replaces the
     * first import instead of leaving a second, identical copy behind.
     *
     * @return the id of the imported category
     */
    suspend fun importLssRun(run: LssRun): Long = database.withTransaction {
        val gameId = gameDao.getGameByName(run.gameName)?.id
            ?: gameDao.insertGame(Game(name = run.gameName))
        // The category the file names is the one it lands in, and duplicates an older import may
        // have left behind are folded back into it instead of being kept as copies.
        val sameNamed = categoryDao.getCategoriesByName(run.gameName, run.categoryName)
        sameNamed.drop(1).forEach { stale ->
            val orphaned = splitDao.getImagePathsOfSplitsOfCategories(listOf(stale.id))
            categoryDao.deleteCategories(listOf(stale.id))
            Images.deleteAll(orphaned)
        }
        val categoryId = sameNamed.firstOrNull()?.id ?: categoryDao.insertCategory(
            Category(
                gameId = gameId,
                gameName = run.gameName,
                name = run.categoryName,
                position = categoryDao.nextCategoryPosition(gameId)
            )
        )
        // Whatever the earlier import — or a half-built local run — left on this category is
        // swept away first, which is what keeps the import a replacement instead of a merge
        // of stale splits and a doubled attempt history.
        splitDao.deleteSplitsOfCategory(categoryId)
        attemptDao.deleteAttemptsOfCategory(categoryId)

        // LiveSplit's "Personal Best" is the cumulative time at that split, while Split.pbTime is
        // the duration of the segment itself, so the cumulative times are differenced on the way in.
        var previousPb = 0L
        run.segments.forEachIndexed { position, segment ->
            val segmentTime = (segment.personalBest - previousPb).coerceAtLeast(0L)
            previousPb = segment.personalBest
            splitDao.insertSplit(
                Split(
                    categoryId = categoryId,
                    name = segment.name,
                    position = position,
                    pbTime = segmentTime,
                    bestTime = segment.bestSegment
                )
            )
        }

        var playTime = 0L
        run.attempts.forEach { attempt ->
            val duration = attemptDuration(attempt.startedAt, attempt.endedAt, attempt.time)
            attemptDao.insertAttempt(
                Attempt(
                    categoryId = categoryId,
                    startedAt = attempt.startedAt,
                    endedAt = attempt.endedAt,
                    time = attempt.time,
                    duration = duration
                )
            )
            playTime += duration
        }

        categoryDao.updateCategoryStats(
            id = categoryId,
            bestTime = run.segments.lastOrNull()?.personalBest ?: 0L,
            runCount = run.attempts.size,
            playTime = playTime
        )
        categoryId
    }

    /** The splits and attempt history of a category, shaped the way a `.lss` file wants them. */
    suspend fun toLssRun(category: Category): LssRun = LssRun(
        gameName = category.gameName,
        categoryName = category.name,
        offset = 0L,
        attemptCount = category.runCount,
        attempts = getAttempts(category.id).map {
            LssAttempt(it.startedAt, it.endedAt, it.time)
        },
        segments = getSplits(category.id)
            .fold(mutableListOf<LssSegment>()) { segments, split ->
                // The reverse of the import: LiveSplit wants the cumulative time at each split, so
                // the per-segment durations are folded back into running totals.
                val running = (segments.lastOrNull()?.personalBest ?: 0L) + split.pbTime
                segments += LssSegment(split.name, running, split.bestTime)
                segments
            }
    )

    //endregion
}

/**
 * The time at which [split] was reached, i.e. the sum of every preceding split plus its own.
 */
fun List<Split>.splitTimeOf(split: Split, comparison: Comparison): Long {
    val index = indexOfFirst { it.id == split.id }
    if (index < 0) return 0L
    val preceding = subList(0, index).fold(0L) { acc, other ->
        acc + when (comparison) {
            Comparison.PERSONAL_BEST -> other.pbTime
            Comparison.BEST_SEGMENTS -> other.bestTime
        }
    }
    return preceding + when (comparison) {
        Comparison.PERSONAL_BEST -> split.pbTime
        Comparison.BEST_SEGMENTS -> split.bestTime
    }
}

fun Split.hasTime(comparison: Comparison): Boolean = when (comparison) {
    Comparison.PERSONAL_BEST -> pbTime > 0L
    Comparison.BEST_SEGMENTS -> bestTime > 0L
}

fun List<Split>.sumOfBestSegments(): Long = fold(0L) { acc, split -> acc + split.bestTime }