package il.ronmad.speedruntimer.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update

@Dao
interface GameDao {

    @Query("SELECT * FROM games ORDER BY name COLLATE NOCASE")
    suspend fun getAllGames(): List<Game>

    @Query("SELECT * FROM games WHERE id = :id")
    suspend fun getGameById(id: Long): Game?

    @Query("SELECT * FROM games WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun getGameByName(name: String): Game?

    @Query("SELECT COUNT(*) FROM games")
    suspend fun countGames(): Int

    @Query("SELECT COUNT(*) FROM games WHERE name = :name COLLATE NOCASE")
    suspend fun gameExists(name: String): Int

    @Insert
    suspend fun insertGame(game: Game): Long

    @Update
    suspend fun updateGame(game: Game)

    @Query("DELETE FROM games WHERE id IN (:ids)")
    suspend fun deleteGames(ids: List<Long>)

    // The paths of rows without a picture are filtered out: a null path has no file to delete,
    // and a non-null result type is what Room actually guarantees.
    @Query("SELECT image_path FROM games WHERE id IN (:ids) AND image_path IS NOT NULL")
    suspend fun getImagePathsOfGames(ids: List<Long>): List<String>

    @Query("UPDATE games SET image_path = :path WHERE id = :id")
    suspend fun updateGameImage(id: Long, path: String?)

    @Query("UPDATE categories SET gameName = :newName WHERE gameId = :gameId")
    suspend fun renameCategoriesOfGame(gameId: Long, newName: String)
}

@Dao
interface CategoryDao {

    @Query("SELECT * FROM categories WHERE gameId = :gameId ORDER BY position")
    suspend fun getCategories(gameId: Long): List<Category>

    @Query("SELECT * FROM categories WHERE id IN (:ids)")
    suspend fun getCategoriesByIds(ids: List<Long>): List<Category>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun getCategoryById(id: Long): Category?

    @Query(
        "SELECT * FROM categories " +
                "WHERE gameName = :gameName COLLATE NOCASE " +
                "AND name = :categoryName COLLATE NOCASE LIMIT 1"
    )
    suspend fun getCategoryByName(gameName: String, categoryName: String): Category?

    /**
     * Every category a game has under one name. More than one is possible in database written
     * before the import learned to reuse them, and an import that names that category has to
     * fold them back into a single row instead of keeping the copies alive.
     */
    @Query(
        "SELECT * FROM categories " +
                "WHERE gameName = :gameName COLLATE NOCASE " +
                "AND name = :categoryName COLLATE NOCASE ORDER BY id"
    )
    suspend fun getCategoriesByName(gameName: String, categoryName: String): List<Category>

    @Query("SELECT COUNT(*) FROM categories WHERE gameId = :gameId AND name = :name COLLATE NOCASE")
    suspend fun categoryExists(gameId: Long, name: String): Int

    @Query("SELECT COUNT(*) FROM categories WHERE gameId = :gameId")
    suspend fun countCategories(gameId: Long): Int

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM categories WHERE gameId = :gameId")
    suspend fun nextCategoryPosition(gameId: Long): Int

    @Insert
    suspend fun insertCategory(category: Category): Long

    @Update
    suspend fun updateCategory(category: Category)

    @Query("UPDATE categories SET name = :name, bestTime = :bestTime, runCount = :runCount WHERE id = :id")
    suspend fun updateCategoryData(id: Long, name: String, bestTime: Long, runCount: Int)

    /** Only the best time, so a new personal best doesn't disturb the run count that recordAttempt owns. */
    @Query("UPDATE categories SET bestTime = :bestTime WHERE id = :id")
    suspend fun updateCategoryBestTime(id: Long, bestTime: Long)

    @Query("UPDATE categories SET runCount = runCount + 1 WHERE id = :id")
    suspend fun incrementRunCount(id: Long)

    @Query("UPDATE categories SET bestTime = :bestTime, playTime = :playTime WHERE id = :id")
    suspend fun updateCategoryTotals(id: Long, bestTime: Long, playTime: Long)

    @Query("UPDATE categories SET bestTime = :bestTime, runCount = :runCount, playTime = :playTime WHERE id = :id")
    suspend fun updateCategoryStats(id: Long, bestTime: Long, runCount: Int, playTime: Long)

    @Query("DELETE FROM categories WHERE id IN (:ids)")
    suspend fun deleteCategories(ids: List<Long>)
}

@Dao
interface AttemptDao {

    @Query("SELECT * FROM attempts WHERE categoryId = :categoryId ORDER BY id")
    suspend fun getAttempts(categoryId: Long): List<Attempt>

    @Query("SELECT COALESCE(SUM(duration), 0) FROM attempts WHERE categoryId = :categoryId")
    suspend fun sumAttemptDurations(categoryId: Long): Long

    /** Drops a category's whole attempt history, so a re-imported run can take its place. */
    @Query("DELETE FROM attempts WHERE categoryId = :categoryId")
    suspend fun deleteAttemptsOfCategory(categoryId: Long)

    @Insert
    suspend fun insertAttempt(attempt: Attempt): Long
}

@Dao
interface SplitDao {

    @Query("SELECT * FROM splits WHERE categoryId = :categoryId ORDER BY position")
    suspend fun getSplits(categoryId: Long): List<Split>

    @Query("SELECT * FROM splits WHERE id = :id")
    suspend fun getSplitById(id: Long): Split?

    @Query("SELECT DISTINCT categoryId FROM splits WHERE id IN (:ids)")
    suspend fun getCategoryIdsOfSplits(ids: List<Long>): List<Long>

    @Query("SELECT COUNT(*) FROM splits WHERE categoryId = :categoryId AND name = :name COLLATE NOCASE")
    suspend fun splitExists(categoryId: Long, name: String): Int

    @Insert
    suspend fun insertSplit(split: Split): Long

    @Update
    suspend fun updateSplit(split: Split)

    @Query("UPDATE splits SET position = :position WHERE id = :id")
    suspend fun updateSplitPosition(id: Long, position: Int)

    @Query("DELETE FROM splits WHERE id IN (:ids)")
    suspend fun deleteSplits(ids: List<Long>)

    @Query("UPDATE splits SET pbTime = 0, bestTime = 0 WHERE categoryId = :categoryId")
    suspend fun clearSplits(categoryId: Long)

    /** Drops a category's splits entirely, so a re-imported run can put its own in place. */
    @Query("DELETE FROM splits WHERE categoryId = :categoryId")
    suspend fun deleteSplitsOfCategory(categoryId: Long)

    @Query("SELECT image_path FROM splits WHERE id IN (:ids) AND image_path IS NOT NULL")
    suspend fun getImagePathsOfSplits(ids: List<Long>): List<String>

    @Query(
        "SELECT image_path FROM splits WHERE categoryId IN (:categoryIds) " +
                "AND image_path IS NOT NULL"
    )
    suspend fun getImagePathsOfSplitsOfCategories(categoryIds: List<Long>): List<String>

    @Query("UPDATE splits SET image_path = :path WHERE id = :id")
    suspend fun updateSplitImage(id: Long, path: String?)

    @Query(
        "SELECT image_path FROM splits " +
                "WHERE categoryId IN (SELECT id FROM categories WHERE gameId IN (:gameIds)) " +
                "AND image_path IS NOT NULL"
    )
    suspend fun getImagePathsOfSplitsOfGames(gameIds: List<Long>): List<String>
}