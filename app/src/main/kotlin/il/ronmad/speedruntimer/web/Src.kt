package il.ronmad.speedruntimer.web

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonDeserializer
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import il.ronmad.speedruntimer.SRC_API
import il.ronmad.speedruntimer.toResult
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.*

const val MAX_GAME_SUGGESTIONS = 10

interface SrcAPI {
    @GET("games")
    suspend fun searchGames(
            @Query("name") name: String,
            @Query("_bulk") bulk: String = "yes",
            @Query("max") max: Int = MAX_GAME_SUGGESTIONS
    ): Response<SrcGameNames>

    @GET("games")
    suspend fun game(
            @Query("name") name: String,
            @Query("embed") embed: String = "categories.variables,variables"
    ): Response<SrcGame>
}

data class SrcGameNames(val names: List<String>)

data class SrcGame(
        val name: String,
        val categories: List<SrcCategory>,
        /**
         * The variables that apply to every category of the game, as opposed to
         * [SrcCategory.subCategories], which are restricted to one. Either kind may also be what
         * speedrun.com calls a subcategory; that flag only decides how the site draws the
         * leaderboard, not whether the variable is game-wide.
         */
        val globalVariables: List<SrcVariable>
) {

    companion object {

        val EMPTY_GAME = SrcGame("", emptyList(), emptyList())
    }
}

data class SrcCategory(val name: String, val subCategories: List<SrcVariable>)

data class SrcVariable(val id: String, val name: String, val values: List<SrcValue>)

private data class ParsedVariable(val variable: SrcVariable, val isSubcategory: Boolean)

data class SrcValue(val id: String, val label: String)

/**
 * Builds the Gson the API is parsed with. It lives outside the class so the singleton's lazy
 * initialiser can build one without first having an instance to call a method on.
 */
private fun setupGson(): Gson {
    fun parseVariable(variableObj: JsonObject): SrcVariable {
        val valuesObj = variableObj.getAsJsonObject("values")?.getAsJsonObject("values")
        return SrcVariable(
                variableObj.get("id")?.asString.orEmpty(),
                variableObj.get("name")?.asString.orEmpty(),
                valuesObj?.entrySet()?.map {
                    SrcValue(it.key, it.value.asJsonObject.get("label")?.asString.orEmpty())
                }.orEmpty()
        )
    }

    /**
     * `is-subcategory` is what speedrun.com uses to decide whether a variable shows up as its
     * own leaderboard, so each variable is returned alongside that flag. A variable that
     * doesn't carry the flag is not a subcategory, rather than a parse error.
     */
    fun variablesDeserializer(json: JsonArray): List<ParsedVariable> {
        return json.map { variableElement ->
            val variableObj = variableElement.asJsonObject
            ParsedVariable(
                    parseVariable(variableObj),
                    variableObj.get("is-subcategory")?.asBoolean ?: false
            )
        }
    }

    val gameNamesDeserializer = JsonDeserializer { json, _, _ ->
        // The search happily returns distinct games that share a title, so names are deduped.
        SrcGameNames(
                json.asJsonObject.getAsJsonArray("data").map { gameElement ->
                    gameElement.asJsonObject
                            .getAsJsonObject("names").get("international")?.asString.orEmpty()
                }.distinct()
        )
    }

    val gamesDeserializer = JsonDeserializer { json, _, _ ->
        val gameArray = json.asJsonObject.getAsJsonArray("data")
        if (gameArray.isEmpty)
            return@JsonDeserializer SrcGame.EMPTY_GAME
        val gameObj = gameArray[0].asJsonObject
        val name = gameObj.getAsJsonObject("names").get("international")?.asString.orEmpty()

        // A variable applies to every category when it carries no category id, whether or not
        // speedrun.com also splits the leaderboard by it. Both kinds get a field of their own,
        // so they are pulled out here instead of being folded into the category names. The
        // embed repeats each variable once per category it belongs to, hence the dedupe.
        val gameVariableObjs = gameObj
                .getAsJsonObject("variables")?.getAsJsonArray("data")
                ?.map { it.asJsonObject }
                .orEmpty()
                .filter { it.get("category").isJsonNull }
                .associateBy { it.get("id")?.asString.orEmpty() }
                .values
        val globalVariables = gameVariableObjs.map { parseVariable(it) }
        val globalVariableIds = globalVariables.map { it.id }.toSet()

        val categories = gameObj.getAsJsonObject("categories")?.getAsJsonArray("data")
                ?.map { categoryElement ->
                    val categoryObj = categoryElement.asJsonObject
                    SrcCategory(
                            categoryObj.get("name")?.asString.orEmpty(),
                            variablesDeserializer(
                                    categoryObj.getAsJsonObject("variables")
                                            ?.getAsJsonArray("data")
                                            ?: JsonArray()
                            ).filter { it.isSubcategory && it.variable.id !in globalVariableIds }
                                    .map { it.variable }
                    )
                }.orEmpty()
        SrcGame(name, categories, globalVariables)
    }

    return GsonBuilder()
            .registerTypeAdapter(SrcGameNames::class.java, gameNamesDeserializer)
            .registerTypeAdapter(SrcGame::class.java, gamesDeserializer)
            .create()
}

private fun setupApi(gson: Gson): SrcAPI = Retrofit.Builder()
    .addConverterFactory(GsonConverterFactory.create(gson))
    .baseUrl(SRC_API)
    .build()
    .create(SrcAPI::class.java)

class Src private constructor(private val api: SrcAPI) {

    // Fetches run on Dispatchers.IO, whose pool has more than one thread, and the singleton is
    // shared, so the cache has to be safe to touch from several of them at once.
    private val gameCache: MutableMap<String, SrcGame> = ConcurrentHashMap()

    /**
     * The name search is fuzzy and, per the API docs, ordered by similarity when searching by name,
     * so the first hit is the best one. There's deliberately no check that it equals [gameName]
     * back: a strict comparison would make an unaccented guess like "Pokemon" look like a game
     * that isn't there, when the real title is "Pokémon X/Y".
     *
     * Every way the call can go wrong - no connection, a body Gson can't read - is turned into a
     * [Failure] instead of being thrown, because these are called straight from the UI's coroutine
     * and an uncaught exception there takes the process down.
     */
    suspend fun fetchGameData(gameName: String): Result<SrcGame> = try {
        gameCache[gameName] ?: api.game(gameName).body()
                ?.takeIf { it != SrcGame.EMPTY_GAME }
                ?.also { gameCache[gameName] = it }
    } catch (e: CancellationException) {
        // Cancellation is control flow, not a failure: the caller has moved on.
        throw e
    } catch (e: IOException) {
        null
    } catch (e: JsonParseException) {
        null
    } catch (e: IllegalStateException) {
        // A malformed payload reaches the deserializers, which assume the documented shape.
        null
    }.toResult()

    /** Names of the games whose title or abbreviation is similar to [query], best match first. */
    suspend fun searchGames(query: String): Result<List<String>> = try {
        api.searchGames(query).body()?.names
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        null
    } catch (e: JsonParseException) {
        null
    } catch (e: IllegalStateException) {
        null
    }.toResult()

    companion object {

        private val instance by lazy { Src(setupApi(setupGson())) }

        operator fun invoke() = instance

        /** Builds an instance over a given API, so the failure paths can be exercised directly. */
        internal fun withApi(api: SrcAPI) = Src(api)
    }
}