package io.github.nofuturekid.nova.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import io.github.nofuturekid.nova.data.alerts.AlertNotifier
import io.github.nofuturekid.nova.data.alerts.AlertScheduler
import io.github.nofuturekid.nova.data.alerts.SettingsAlertStateStore
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.api.ApolloClientFactory
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.FakeAndroidKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.ParityHistoryEntry
import io.github.nofuturekid.nova.data.model.ParityOutcome
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.model.UserShare
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/**
 * WHY (#324): both lists go through the real client, parser, classifier and mapper here, against
 * answers shaped like the ones of a real server. The API's documentation is wrong about the units
 * of a parity run's speed and silent about what a share's `used` means, so the shapes are pinned.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class SharesAndParityHistoryTest {
    @get:Rule val stallWatch = StallWatch()
    private lateinit var http: HttpServer
    private lateinit var repo: UnraidRepository
    private val requests = CopyOnWriteArrayList<String>()

    /** Status and body per operation name. */
    private val answers = mutableMapOf<String, Pair<Int, String>>()

    @Before fun setUp() = runBlocking {
        FakeAndroidKeyStore.install()
        http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/graphql") { exchange ->
            val request = exchange.requestBody.readBytes().decodeToString()
            requests += request
            val (status, body) = answers.entries.first { "\"${it.key}\"" in request }.value
            exchange.responseHeaders.add("Content-Type", "application/graphql-response+json; charset=utf-8")
            exchange.sendResponseHeaders(status, body.toByteArray().size.toLong())
            exchange.responseBody.use { it.write(body.toByteArray()) }
        }
        http.start()

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(ctx)
        val keys = ApiKeyStore(ctx)
        val servers = ServerRepository(
            store, keys, AlertScheduler(ctx, store, SettingsAlertStateStore(store), AlertNotifier(ctx)),
        )
        // The stored servers outlive a test class inside one JVM: replace them all.
        val url = "http://127.0.0.1:${http.address.port}"
        keys.put("lists", "test-key")
        store.setServers(listOf(Server("lists", "Tower", "tower.example", url, "")))
        store.setActiveServer("lists")
        repo = UnraidRepository(servers, ApolloClientFactory())
    }

    @After fun tearDown() {
        http.stop(0)
        FakeAndroidKeyStore.uninstall()
    }

    private fun <T> load(stream: Flow<DomainState<T>>): DomainState<T> = runBlocking { withTimeout(10_000) { stream.first() } }

    private fun <T> loaded(stream: Flow<DomainState<List<T>>>): List<T> {
        val state = load(stream)
        assertTrue("expected content, got $state", state is DomainState.Content)
        return (state as DomainState.Content).value
    }

    private fun shares(body: String): List<UserShare> {
        answers["GetShares"] = 200 to """{"data":{"shares":[$body]}}"""
        return loaded(repo.sharesStream())
    }

    private fun history(body: String): List<ParityHistoryEntry> {
        answers["GetParityHistory"] = 200 to """{"data":{"parityHistory":[$body]}}"""
        return loaded(repo.parityHistoryStream())
    }

    private fun error(code: String, message: String, status: Int = 200, data: String = ""): Pair<Int, String> =
        status to """{"errors":[{"message":"$message","extensions":{"code":"$code"}}]$data}"""

    // WHY: #382 was a factor of 1.024. The server converts a share's figures to 1000-byte units, like
    // the array's capacity, so 1,500,000,000 is 1.5 TB and not 1.536 TB.
    @Test fun shareSpaceCountsThousandByteUnits() {
        val share = shares("""{"name":"media","comment":" Films ","free":2500000000,"used":1500000000}""").single()
        assertEquals(UserShare("media", "Films", usedTb = 1.5, freeTb = 2.5), share)
    }

    // WHY: an exported disk is in the same list. It is not a user share, and it arrives without `used`.
    @Test fun exportedDisksAreLeftOut_andSharesAreSortedByName() {
        val names = shares(
            """{"name":"system","comment":"","free":1,"used":1},{"name":"disk1","comment":null,"free":5,"used":null},
               {"name":"Backups","comment":null,"free":1,"used":0}""",
        )
        assertEquals(listOf("Backups", "system"), names.map { it.name })
        assertTrue("an empty comment is no comment", names.all { it.comment == null })
    }

    // WHY: the server leaves the non-null `id` out for an exported disk; asking for it would turn the
    // whole list into an error on every server that exports one.
    @Test fun theShareIdIsNeverRequested() {
        shares("")
        assertFalse(requests.single(), Regex("""\bid\b""").containsMatchIn(requests.single()))
    }

    // WHY: the API documents MB/s but sends bytes per second. Read as documented, the app would
    // show 150,000,000 MB/s.
    @Test fun aRunCarriesDateDurationSpeedAndErrors() {
        val run = history(
            """{"date":"2026-11-01T03:30:00.000Z","duration":12600,"speed":"150400000","status":"COMPLETED","errors":2}""",
        ).single()
        assertEquals(
            ParityHistoryEntry(Instant.parse("2026-11-01T03:30:00Z"), 12_600, 150.4, ParityOutcome.Completed, 2), run,
        )
    }

    // WHY: other spellings must not be off by a million either: the documented MB/s, the text form
    // of old Unraid versions, and the two ways to say "unknown".
    @Test fun otherSpeedFormsAreUnderstood() {
        fun speed(raw: String) =
            history("""{"date":"2026-11-01T03:30:00.000Z","duration":60,"speed":$raw,"status":"COMPLETED","errors":0}""")
                .single().speedMbps
        assertEquals(154.0, speed("\"154\"")!!, 0.0)
        assertEquals(104.9, speed("\"104.9 MB/s\"")!!, 0.0)
        assertNull(speed("\"0\""))
        assertNull(speed("\"Unavailable\""))
        assertNull(speed("null"))
    }

    @Test fun runsAreNewestFirst_whateverTheServersOrder() {
        fun run(date: String, status: String) =
            """{"date":"$date","duration":60,"speed":"0","status":"$status","errors":0}"""
        val runs = history(
            listOf(
                run("2026-09-01T00:00:00.000Z", "COMPLETED"),
                run("2026-11-01T00:00:00.000Z", "CANCELLED"),
                run("2026-10-01T00:00:00.000Z", "FAILED"),
            ).joinToString(","),
        )
        assertEquals(listOf(ParityOutcome.Cancelled, ParityOutcome.Failed, ParityOutcome.Completed), runs.map { it.outcome })
    }

    // WHY: "never ran" reaches the app in two odd forms: an empty log is one FAILED entry without a
    // date, a missing log is an error. Both must read as "nothing yet", not as a failed check or a fault.
    @Test fun aServerWithoutAnyRunHasAnEmptyHistory() {
        assertEquals(
            emptyList<ParityHistoryEntry>(),
            history("""{"date":null,"duration":0,"speed":"Unavailable","status":"FAILED","errors":0}"""),
        )
        answers["GetParityHistory"] =
            error("INTERNAL_SERVER_ERROR", "Parity history file not found: /boot/config/parity-checks.log", data = ""","data":null""")
        assertEquals(emptyList<ParityHistoryEntry>(), loaded(repo.parityHistoryStream()))
    }

    // WHY: any other server error stays an error; an empty list would claim that nothing ever ran.
    @Test fun anotherServerErrorIsNotAnEmptyHistory() {
        answers["GetParityHistory"] = error("INTERNAL_SERVER_ERROR", "boom", data = ""","data":null""")
        assertEquals(ErrorReason.ServerError, (load(repo.parityHistoryStream()) as DomainState.Error).reason)
    }

    // WHY: shares need SHARE:READ_ANY, the history ARRAY:READ_ANY. A key with only one of them still
    // gets that list, which holds only while they are separate requests.
    @Test fun aKeyWithoutTheShareRight_stillReadsTheHistory() {
        answers["GetShares"] = error("FORBIDDEN", "Forbidden resource", data = ""","data":null""")
        assertEquals(ErrorReason.Forbidden, (load(repo.sharesStream()) as DomainState.Error).reason)
        assertEquals(1, history("""{"date":"2026-11-01T03:30:00.000Z","duration":60,"speed":"0","status":"CANCELLED","errors":0}""").size)
    }

    @Test fun anOldServerIsNamedAsTheReason() {
        answers["GetShares"] = error("GRAPHQL_VALIDATION_FAILED", "Cannot query field shares on type Query.", status = 400)
        answers["GetParityHistory"] = error("GRAPHQL_VALIDATION_FAILED", "Cannot query field parityHistory on type Query.", status = 400)
        assertEquals(ErrorReason.ApiTooOld, (load(repo.sharesStream()) as DomainState.Error).reason)
        assertEquals(ErrorReason.ApiTooOld, (load(repo.parityHistoryStream()) as DomainState.Error).reason)
    }
}
