package il.ronmad.speedruntimer.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "games", indices = [Index(value = ["name"], unique = true)])
data class Game(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Horizontal offset of the timer overlay from the right edge, in pixels. */
    @ColumnInfo(name = "timer_x") val timerX: Int = 0,
    /** Vertical offset of the timer overlay from the bottom edge, in pixels. */
    @ColumnInfo(name = "timer_y") val timerY: Int = 0,
    /** Absolute path of the game's background image inside the app's private storage, if any. */
    @ColumnInfo(name = "image_path") val imagePath: String? = null
)

@Entity(
    tableName = "categories",
    foreignKeys = [
        ForeignKey(
            entity = Game::class,
            parentColumns = ["id"],
            childColumns = ["gameId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("gameId")]
)
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val gameId: Long,
    /** Denormalized copy of the owning game's name, kept in sync on rename. */
    val gameName: String,
    val name: String,
    val position: Int = 0,
    val bestTime: Long = 0,
    val runCount: Int = 0,
    /** Total time the category has been played for, summed over every recorded attempt. */
    val playTime: Long = 0
)

@Entity(
    tableName = "splits",
    foreignKeys = [
        ForeignKey(
            entity = Category::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("categoryId")]
)
data class Split(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryId: Long,
    val name: String,
    val position: Int = 0,
    val pbTime: Long = 0,
    val bestTime: Long = 0,
    /** Absolute path of the split's picture inside the app's private storage, if any. */
    @ColumnInfo(name = "image_path") val imagePath: String? = null
)

/**
 * One run of a category, kept the way LiveSplit keeps its attempt history.
 *
 * [startedAt] and [endedAt] are wall clock instants in epoch milliseconds, and are only known for
 * attempts that were timed in the app. [time] is the final time of the run, or zero when the
 * attempt was reset before finishing. [duration] is how long the attempt took from start to end,
 * which is what the category's playtime is built from.
 */
@Entity(
    tableName = "attempts",
    foreignKeys = [
        ForeignKey(
            entity = Category::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("categoryId")]
)
data class Attempt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryId: Long,
    val startedAt: Long? = null,
    val endedAt: Long? = null,
    val time: Long = 0,
    val duration: Long = 0
)