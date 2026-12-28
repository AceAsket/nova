package io.github.nofuturekid.nova.ui.screens.docker

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.local.LayoutMode
import io.github.nofuturekid.nova.data.model.Access
import io.github.nofuturekid.nova.data.model.Container
import io.github.nofuturekid.nova.data.model.ContainerStatus
import io.github.nofuturekid.nova.data.model.ContainerUpdateStatus
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w432dp-h768dp-night-400dpi")
class DockerFavoritesTest {
    @get:Rule val rule = createComposeRule()

    private val plex = Container(
        id = "old", name = "plex", image = "media/server", status = ContainerStatus.Running,
        autoStart = false, iconColorHex = null, iconUrl = null, cpu = 0.0, memMb = 0,
        ports = emptyList(), volumes = emptyList(), updateStatus = ContainerUpdateStatus.Unknown,
        webUiUrl = null, networkIp = null, composeProject = "media",
    )
    private val db = plex.copy(id = "db", name = "db", image = "postgres")

    @Test
    @Config(sdk = [35], qualifiers = "en-rUS-w320dp-h720dp-night-320dpi")
    fun narrowRowsKeepTheStarSeparateFromTheServerControls() {
        var favorites by mutableStateOf(emptySet<String>())
        rule.setContent {
            UnraidTheme {
                DockerTab(
                    state = DomainState.Content(listOf(plex.copy(updateStatus = ContainerUpdateStatus.RebuildReady)), serverId = "tower"),
                    view = LayoutMode.List, query = "", onQueryChange = {}, onAddServer = {},
                    onOpenContainer = { error("Opened container") }, onStart = { error("Started") },
                    onRestart = { error("Restarted") }, onStop = { error("Stopped") },
                    onUpdateAll = {}, control = Access.Allowed,
                    favorites = favorites, favoritesOnly = favorites.isNotEmpty(), onToggleFavorite = { favorites = setOf(it) },
                )
            }
        }
        rule.onNodeWithText("Tap to update all").assertIsDisplayed()
        rule.onNodeWithContentDescription("Add plex to favorites").assertIsDisplayed().performClick()
        rule.onNodeWithText("Tap to update all").assertDoesNotExist()
        rule.onNodeWithContentDescription("Remove plex from favorites").assertIsDisplayed()
        rule.onNodeWithContentDescription("Restart plex").assertIsDisplayed()
        rule.onNodeWithContentDescription("Stop plex").assertIsDisplayed()
    }

    @Test fun localStarsWorkWithReadOnlyAccessInEveryLayoutAndSurviveNewIds() {
        var view by mutableStateOf(LayoutMode.List)
        var favorites by mutableStateOf(emptySet<String>())
        var only by mutableStateOf(false)
        var current by mutableStateOf(plex)
        var query by mutableStateOf("")
        rule.setContent {
            UnraidTheme {
                DockerTab(
                    state = DomainState.Content(listOf(current, db), serverId = "tower"),
                    view = view, query = query, onQueryChange = { query = it }, onAddServer = {},
                    onOpenContainer = { error("Starring must not open the sheet") },
                    onStart = {}, onRestart = {}, onStop = {}, onUpdateAll = {}, control = Access.Denied,
                    favorites = favorites, favoritesOnly = only, onFavoritesOnlyChange = { only = it },
                    onToggleFavorite = { favorites = if (it in favorites) favorites - it else favorites + it },
                )
            }
        }

        rule.onNodeWithContentDescription("Add plex to favorites").performClick()
        rule.onNodeWithContentDescription("Favorites only (1)").assertIsOff().performClick()
        current = plex.copy(id = "new")
        LayoutMode.entries.forEach { mode ->
            view = mode
            rule.onNodeWithContentDescription("Favorites only (1)").assertIsOn()
            rule.onNodeWithContentDescription("Remove plex from favorites").assertIsDisplayed()
            rule.onNodeWithText("db").assertDoesNotExist()
        }

        // A search should narrow the selection, never bring a non-favorite back.
        query = "postgres"
        rule.onNodeWithText("db").assertDoesNotExist()
        rule.onNodeWithContentDescription("Remove plex from favorites").assertDoesNotExist()
        query = "media/server"
        rule.onNodeWithContentDescription("Remove plex from favorites").performClick()
        rule.onNodeWithText("No favorites yet").assertIsDisplayed()
        rule.onNodeWithContentDescription("Favorites only (0)").assertIsOn().performClick()
        rule.onNodeWithContentDescription("Add plex to favorites").assertIsDisplayed()
    }
}
