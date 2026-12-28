package io.github.nofuturekid.nova.extensions.server

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.ProbeResult
import io.github.nofuturekid.nova.data.alerts.ServerProbe
import io.github.nofuturekid.nova.data.local.ServerSnapshot
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.extensions.ExtensionData
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h720dp-night-320dpi")
class ServerMonitorLifecycleTest {
    @get:Rule val rule = createComposeRule()

    @Test fun stoppingTheHostCancelsTheProbeBeforeAnotherCompositionOrRequest() {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        val servers = listOf(
            Server("a", "One", "", "https://one.example", ""),
            Server("b", "Two", "", "https://two.example", ""),
        )
        val snapshot = ServerSnapshot(servers, "a", ConnectionMode.Local, emptyMap())
        val contacted = mutableListOf<String>()
        val reply = CompletableDeferred<ProbeResult>()
        lateinit var inFlight: Job
        val probe = object : ServerProbe {
            override suspend fun probe(server: Server, pin: String?): ProbeResult {
                contacted += server.id
                inFlight = currentCoroutineContext().job
                return reply.await()
            }
        }
        rule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                UnraidTheme {
                    ServerProfiles(ExtensionData("a", false), snapshot, servers.size, probe) {}
                }
            }
        }
        rule.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        rule.onNodeWithText("Check now").performClick()
        rule.runOnIdle {
            assertEquals(listOf("a"), contacted)
            // No frame between stopping and the first probe completing (Home).
            owner.lifecycle.currentState = Lifecycle.State.CREATED
            assertTrue(inFlight.isCancelled)
            reply.complete(ProbeResult.Unreachable)
        }
        rule.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        rule.runOnIdle { assertEquals(listOf("a"), contacted) }
    }
}
