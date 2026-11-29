package il.ronmad.speedruntimer.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Game::class, Category::class, Split::class, Attempt::class],
    version = 3,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun gameDao(): GameDao
    abstract fun categoryDao(): CategoryDao
    abstract fun splitDao(): SplitDao
    abstract fun attemptDao(): AttemptDao

    companion object {
        private const val NAME = "speedrun-timer.db"

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: build(context.applicationContext).also { instance = it }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE games ADD COLUMN image_path TEXT")
                db.execSQL("ALTER TABLE splits ADD COLUMN image_path TEXT")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE categories ADD COLUMN playTime INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `attempts` (" +
                            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`categoryId` INTEGER NOT NULL, " +
                            "`startedAt` INTEGER, " +
                            "`endedAt` INTEGER, " +
                            "`time` INTEGER NOT NULL, " +
                            "`duration` INTEGER NOT NULL, " +
                            "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) " +
                            "ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_attempts_categoryId` ON `attempts` (`categoryId`)"
                )
            }
        }

        private fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}