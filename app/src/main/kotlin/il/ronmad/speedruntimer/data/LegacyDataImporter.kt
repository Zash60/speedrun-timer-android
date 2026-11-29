package il.ronmad.speedruntimer.data

import android.content.Context
import android.util.Log
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import il.ronmad.speedruntimer.R
import io.realm.DynamicRealm
import io.realm.DynamicRealmObject
import io.realm.Realm
import io.realm.RealmConfiguration
import java.io.File

/**
 * One-shot import of the data written by older versions of the app.
 *
 * Up to version 4.25 everything lived in a local Realm database (and, before that, as JSON in
 * the default SharedPreferences). Both are read once, on the first launch after the update, and
 * then the source is left alone.
 *
 * Realm is only used here, through [DynamicRealm], so no Realm model classes or the Realm Gradle
 * plugin are needed - the schema is read straight out of the file.
 */
internal object LegacyDataImporter {

    private const val TAG = "LegacyDataImport"
    private const val LEGACY_REALM_VERSION = 4L

    suspend fun importIfNeeded(context: Context) {
        if (GameRepository.countGames() > 0) return
        val imported = importLegacyRealm(context) || importLegacyPrefsJson(context)
        if (imported) Log.i(TAG, "importIfNeeded: legacy data imported")
    }

    private suspend fun importLegacyRealm(context: Context): Boolean = runCatching {
        val files = context.filesDir.listFiles { file -> file.name.endsWith(".realm") }.orEmpty()
        files.sumOf { file -> readRealmFile(context, file) }
    }.getOrElse {
        Log.w(TAG, "importLegacyRealm: no legacy Realm data readable", it)
        0
    } > 0

    private suspend fun readRealmFile(context: Context, file: File): Int {
        Realm.init(context)
        val config = RealmConfiguration.Builder()
            .directory(context.filesDir)
            .name(file.name)
            .schemaVersion(LEGACY_REALM_VERSION)
            .build()
        val realm = DynamicRealm.getInstance(config)
        try {
            var gamesImported = 0
            for (legacyGame in realm.where("Game").findAll()) {
                val game = GameRepository.addGame(legacyGame.getString("name"))
                importCategories(game, legacyGame.getList("categories"))
                importTimerPosition(game, legacyGame.getObject("timerPosition"))
                gamesImported++
            }
            return gamesImported
        } finally {
            realm.close()
        }
    }

    private suspend fun importCategories(game: Game, legacyCategories: List<DynamicRealmObject>) {
        legacyCategories.forEach { legacyCategory ->
            val category = GameRepository.addCategory(game, legacyCategory.getString("name"))
            GameRepository.updateCategory(
                category,
                category.name,
                legacyCategory.getLong("bestTime"),
                legacyCategory.getInt("runCount")
            )
            legacyCategory.getList("splits").forEachIndexed { position, legacySplit ->
                val split = GameRepository.addSplit(
                    categoryId = category.id,
                    name = legacySplit.getString("name"),
                    position = position
                )
                GameRepository.updateSplit(
                    split,
                    split.name,
                    legacySplit.getLong("pbTime"),
                    legacySplit.getLong("bestTime")
                )
            }
        }
    }

    private suspend fun importTimerPosition(game: Game, legacyPosition: DynamicRealmObject?) {
        if (legacyPosition == null) return
        GameRepository.setTimerPosition(game.id, legacyPosition.getInt("x"), legacyPosition.getInt("y"))
    }

    private suspend fun importLegacyPrefsJson(context: Context): Boolean = runCatching {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val json = prefs.getString(context.getString(R.string.key_games), "").orEmpty()
        if (json.isEmpty()) return@runCatching false
        var gamesImported = 0
        for (gameElement in JsonParser.parseString(json).asJsonArray) {
            val gameObject = gameElement.asJsonObject
            val game = GameRepository.addGame(gameObject.string("name"))
            gameObject.categories().forEach { categoryElement ->
                val categoryObject = categoryElement.asJsonObject
                val category = GameRepository.addCategory(game, categoryObject.string("name"))
                GameRepository.updateCategory(
                    category,
                    category.name,
                    categoryObject.optLong("bestTime"),
                    categoryObject.optInt("runCount")
                )
                categoryObject.array("splits").forEachIndexed { position, splitElement ->
                    val splitObject = splitElement.asJsonObject
                    val split = GameRepository.addSplit(
                        category.id, splitObject.string("name"), position
                    )
                    GameRepository.updateSplit(
                        split,
                        split.name,
                        splitObject.optLong("pbTime"),
                        splitObject.optLong("bestTime")
                    )
                }
            }
            gamesImported++
        }
        prefs.edit { remove(context.getString(R.string.key_games)) }
        gamesImported > 0
    }.getOrElse {
        Log.w(TAG, "importLegacyPrefsJson: failed", it)
        false
    }
}

/**
 * The very first version of the app stored categories as a `name -> bestTime` object rather than
 * as a list, so both shapes have to be understood here.
 */
private fun JsonObject.categories(): List<JsonElement> {
    val element = get("categories") ?: return emptyList()
    if (element.isJsonArray) return element.asJsonArray.toList()
    if (!element.isJsonObject) return emptyList()
    return element.asJsonObject.entrySet().map { (name, bestTime) ->
        JsonObject().apply {
            addProperty("name", name)
            addProperty("bestTime", bestTime.asLong)
        }
    }
}

private fun JsonObject.array(name: String): List<JsonElement> =
    get(name)?.takeIf { it.isJsonArray }?.asJsonArray?.toList().orEmpty()

private fun JsonObject.string(name: String): String = get(name)?.asString.orEmpty()

private fun JsonObject.optLong(name: String): Long = get(name)?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L

private fun JsonObject.optInt(name: String): Int = get(name)?.takeIf { it.isJsonPrimitive }?.asInt ?: 0