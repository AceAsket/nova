package io.github.nofuturekid.nova.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.repository.ErrorReason
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** WHY (#410): in a low window (split screen) the way back to the certificate question was squeezed to nothing. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w400dp-h150dp")
class ErrorStateLowWindowTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val compose = createComposeRule()

    @Test fun theReviewButtonCanBeReached() {
        var asked = false
        compose.setContent {
            UnraidTheme {
                CompositionLocalProvider(LocalReviewCertificate provides { asked = true }) {
                    ErrorState("Confirm the certificate to connect.", reason = ErrorReason.CertificateUnconfirmed)
                }
            }
        }
        compose.onNodeWithText("Review certificate").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(asked)
    }
}
