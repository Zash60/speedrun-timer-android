package il.ronmad.speedruntimer

import il.ronmad.speedruntimer.web.Failure
import il.ronmad.speedruntimer.web.MAX_GAME_SUGGESTIONS
import il.ronmad.speedruntimer.web.Src
import il.ronmad.speedruntimer.web.Success
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

class SrcTests {

    @Test
    fun testGame140() {
        runBlocking {
            when (val game140Res = Src().fetchGameData("140")) {
                is Success -> {
                    with(game140Res.value) {
                        assertEquals("140", name)
                        assertEquals("Any%", categories[0].name)
                        assertTrue(categories[0].subCategories.isEmpty())
                    }
                }
                is Failure -> fail()
            }
        }
    }

    @Test
    fun testGameThoth() {
        runBlocking {
            when (val gameThothRes = Src().fetchGameData("Thoth")) {
                is Success -> {
                    with(gameThothRes.value) {
                        assertEquals("THOTH", name)
                        assertEquals("Standard", categories[0].name)
                        // Mode and Version apply to every category, so they get a field each
                        // rather than being folded into the category name.
                        assertEquals(
                            listOf("Mode", "Version"),
                            globalVariables.map { it.name }
                        )
                        assertEquals("Solo", globalVariables[0].values[0].label)
                    }
                }
                is Failure -> fail()
            }
        }
    }

    @Test
    fun testGlobalVariables() {
        runBlocking {
            when (val game140Res = Src().fetchGameData("140")) {
                is Success -> {
                    // The subcategory-scoped "Level Order" must not leak in here.
                    assertEquals(1, game140Res.value.globalVariables.size)
                    val version = game140Res.value.globalVariables.single()
                    assertEquals("Version", version.name)
                    assertEquals(
                        listOf("2017", "2016", "2013"),
                        version.values.map { it.label }
                    )
                }
                is Failure -> fail()
            }
        }
    }

    @Test
    fun testVariablesForCategory() {
        runBlocking {
            when (val gameRes = Src().fetchGameData("Granny: Legacy")) {
                is Success -> {
                    val game = gameRes.value
                    // These three apply to every category of the game.
                    val globalNames = game.globalVariables.map { it.name }
                    assertEquals(3, globalNames.size, "unexpected game-wide variables: $globalNames")
                    assertTrue(
                        globalNames.containsAll(
                            listOf("Platform Sub-category", "Game Version", "Seed System")
                        ),
                        "unexpected game-wide variables: $globalNames"
                    )
                    // Picking a category adds the variables restricted to it, which together with
                    // the game-wide ones is the full set of filters speedrun.com shows for that
                    // leaderboard.
                    val withCategory = game.variablesFor("ve1.8")
                    assertEquals(
                        listOf(
                            "Platform Sub-category", "Game Version", "Seed System",
                            "Sub-category", "Difficulty", "Grandpa", "Ending"
                        ),
                        withCategory.map { it.name }
                    )
                    // A variable shared by several categories must not be offered twice.
                    assertEquals(
                        withCategory.map { it.id }.distinct().size,
                        withCategory.size,
                        "duplicate variables for $withCategory"
                    )
                }
                is Failure -> fail()
            }
        }
    }

    @Test
    fun testUnknownCategoryKeepsOnlyGlobalVariables() {
        runBlocking {
            when (val gameRes = Src().fetchGameData("140")) {
                is Success -> assertEquals(
                    listOf("Version"),
                    gameRes.value.variablesFor("a category speedrun.com does not have")
                        .map { it.name }
                )
                is Failure -> fail()
            }
        }
    }

    @Test
    fun testAccentInsensitiveLookup() {
        runBlocking {
            when (val gameRes = Src().fetchGameData("Pokemon")) {
                is Success -> assertTrue(
                    gameRes.value.name.contains("é"),
                    "expected an accented game name, got ${gameRes.value.name}"
                )
                is Failure -> fail()
            }
        }
    }

    @Test
    fun testSearchGames() {
        runBlocking {
            when (val searchRes = Src().searchGames("pkmn")) {
                is Success -> {
                    // The name search is fuzzy and ordered by similarity, so the best match leads.
                    assertTrue(
                        searchRes.value.any { it.contains("é") },
                        "expected accented results, got ${searchRes.value}"
                    )
                    assertTrue(searchRes.value.size <= MAX_GAME_SUGGESTIONS)
                }
                is Failure -> fail()
            }
        }
    }

    @Test
    fun testOnlyVersionAppliesToEveryCelesteCategory() {
        runBlocking {
            when (val gameRes = Src().fetchGameData("Celeste")) {
                is Success -> assertEquals(
                    listOf("Version"),
                    gameRes.value.globalVariables.map { it.name }
                )
                is Failure -> fail()
            }
        }
    }

    @Test
    fun testPlaceholderLabels() {
        // Both phrasings speedrun.com actually uses to pad a variable.
        assertTrue("Please select the right version.".isPlaceholderLabel())
        assertTrue("Select the correct version".isPlaceholderLabel())
        // And values that are real leaderboards, which must survive.
        assertFalse("1.4.0.0".isPlaceholderLabel())
        assertFalse("Practice".isPlaceholderLabel())
        assertFalse("Super Mario World".isPlaceholderLabel())
        assertFalse("Any% Glitchless".isPlaceholderLabel())
    }
}
