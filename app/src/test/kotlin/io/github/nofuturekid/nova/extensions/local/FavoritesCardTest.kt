package io.github.nofuturekid.nova.extensions.local

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.extensions.ExtensionActions
import io.github.nofuturekid.nova.extensions.ExtensionData
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h720dp-night-320dpi")
class FavoritesCardTest {
    @get:Rule val rule = createComposeRule()

    private val data = ExtensionData(
        serverId = DemoFixtures.SERVER_ID, isDemo = true, containers = DemoFixtures.containers,
        stats = DemoFixtures.stats,
    )

    @Test fun tappingAStarredRowOpensTheContainerInsteadOfTheDockerTab() {
        var opened: String? = null
        val actions = ExtensionActions(openDocker = { error("Opened Docker") }, openContainer = { opened = it.id })
        rule.setContent {
            UnraidTheme { FavoritesExtension().Card(data.copy(favorites = setOf("plex")), actions) }
        }
        rule.onNodeWithText("plex").assertIsDisplayed().performClick()
        rule.onNodeWithText("sonarr").assertDoesNotExist()
        rule.runOnIdle { assertEquals("plex", opened) }
    }

    @Test fun starsFollowExactNamesAcrossRecreation() {
        val plex = DemoFixtures.containers.single { it.name == "plex" }.copy(id = "new")
        val starred = data.copy(favorites = setOf("plex", "SONARR", "gone"))
        assertNull(starred.copy(containers = null).favoriteContainers())
        assertEquals(listOf(plex), starred.copy(containers = listOf(plex)).favoriteContainers())
        assertEquals(listOf("plex"), starred.favoriteContainers()?.map { it.name })
    }
}
