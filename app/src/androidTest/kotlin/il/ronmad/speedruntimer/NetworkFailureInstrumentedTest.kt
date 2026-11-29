package il.ronmad.speedruntimer

import androidx.test.ext.junit.runners.AndroidJUnit4
import il.ronmad.speedruntimer.web.Failure
import il.ronmad.speedruntimer.web.Src
import il.ronmad.speedruntimer.web.SrcAPI
import il.ronmad.speedruntimer.web.SrcGame
import il.ronmad.speedruntimer.web.SrcGameNames
import il.ronmad.speedruntimer.web.Success
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.Response

/**
 * The audit found that the network layer no longer caught transport and parse failures, so being
 * offline, or getting a 200 with a body Gson can't read, took the whole process down. The only way
 * to be sure that is fixed is to actually make it happen, which is what these do: they drive the
 * real [Src] through an API that fails, rather than through the live speedrun.com.
 */
@RunWith(AndroidJUnit4::class)
class NetworkFailureInstrumentedTest {

    private class FailingApi(
        private val failure: () -> Unit = {},
        private val response: () -> Response<*> = { Response.success(Unit) }
    ) : SrcAPI {

        @Suppress("UNCHECKED_CAST")
        override suspend fun searchGames(
            name: String,
            bulk: String,
            max: Int
        ): Response<SrcGameNames> {
            failure()
            @Suppress("UNCHECKED_CAST")
            return response() as Response<SrcGameNames>
        }

        @Suppress("UNCHECKED_CAST")
        override suspend fun game(name: String, embed: String): Response<SrcGame> {
            failure()
            return response().let { it as Response<SrcGame> }
        }
    }

    @Test
    fun aTransportFailureIsAFailureAndNotACrash() = runBlocking {
        val src = Src.withApi(FailingApi(failure = { throw IOException("offline") }))

        val game = try {
            src.fetchGameData("Super Metroid")
        } catch (t: Throwable) {
            fail("fetchGameData threw ${t::class.simpleName} instead of returning a Failure: $t")
        }
        assertTrue(game is Failure<*>)

        val names = try {
            src.searchGames("Super Metroid")
        } catch (t: Throwable) {
            fail("searchGames threw ${t::class.simpleName} instead of returning a Failure: $t")
        }
        assertTrue(names is Failure<*>)
    }

    /**
     * speedrun.com does answer 200 with an empty body now and then, which reaches the deserializer
     * as JsonNull and used to abort parsing with an IllegalStateException.
     */
    @Test
    fun anEmptySuccessBodyIsAFailureAndNotACrash() = runBlocking {
        val src = Src.withApi(
            FailingApi(
                failure = {},
                response = { Response.success(null as SrcGame?) as Response<*> }
            )
        )

        val game = try {
            src.fetchGameData("Super Metroid")
        } catch (t: Throwable) {
            fail("fetchGameData threw ${t::class.simpleName} instead of returning a Failure: $t")
        }
        assertTrue(game is Failure<*>)
    }

    /** A well-formed response still has to come back as a Success, or the fix broke the happy path. */
    @Test
    fun aCachedGameIsStillASuccess() = runBlocking {
        val game = SrcGame("Super Metroid", emptyList(), emptyList())
        var call = 0
        val api = object : SrcAPI {
            override suspend fun searchGames(name: String, bulk: String, max: Int) =
                Response.success(SrcGameNames(listOf("Super Metroid")))

            override suspend fun game(name: String, embed: String): Response<SrcGame> {
                call++
                return Response.success(game)
            }
        }
        val src = Src.withApi(api)

        assertTrue(src.fetchGameData("Super Metroid") is Success)
        // The second call is served from the cache, so the API is only hit once.
        assertTrue(src.fetchGameData("Super Metroid") is Success)
        assertTrue("the game cache is not being used", call == 1)
    }
}