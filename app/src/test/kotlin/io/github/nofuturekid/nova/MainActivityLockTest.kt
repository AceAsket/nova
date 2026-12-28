package io.github.nofuturekid.nova

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.EXTRA_SERVER_ID
import io.github.nofuturekid.nova.data.alerts.EXTRA_TARGET
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.FakeAndroidKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.lock.LOCK_AFTER_MS
import io.github.nofuturekid.nova.data.lock.LockState
import io.github.nofuturekid.nova.data.model.AttentionTarget
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.ui.lock.endsTheAttempt
import io.github.nofuturekid.nova.ui.nav.ServerSheetViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowSystemClock
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.time.Duration

/**
 * WHY (#323): with the app lock on, nothing of NOVA may be on screen or readable by a screen reader
 * before the user has authenticated, and nothing they were doing may be lost over it.
 *
 * Runs the real activity with the real dependency graph. Authentication takes the Android 8 path
 * ([io.github.nofuturekid.nova.ui.lock.DeviceAuth.credentialScreenOnly]), whose screen is an activity that Robolectric can answer for.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MainActivityLockTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val compose = createEmptyComposeRule()

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val store = SettingsStore(ctx)
    private val keyguard = shadowOf(ctx.getSystemService(KeyguardManager::class.java))
    private val proxies = ProxySelector.getDefault()
    private val demo = DemoFixtures.server
    private val other = Server("lock-test", "Server B", "second.example", "https://second.example", "")
    private lateinit var app: ActivityController<MainActivity>

    // The stored settings outlive a test class: say what this one starts from, and leave nothing behind.
    @Before fun setUp() {
        store(lock = true, servers = listOf(demo, other))
        keyguard.setIsDeviceSecure(true)
        // The app asks GitHub for updates when it becomes visible; a test must not.
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI?) = listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("127.0.0.1", 9)))
            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: java.io.IOException?) = Unit
        })
    }

    @After fun tearDown() {
        if (::app.isInitialized) runCatching { app.pause().stop().destroy() }
        ProxySelector.setDefault(proxies)
        store(lock = false, servers = emptyList())
    }

    private fun store(lock: Boolean, servers: List<Server>) = runBlocking {
        store.setAppLockEnabled(lock)
        store.setServers(servers)
        store.setActiveServer(servers.firstOrNull()?.id)
    }

    private val activity get() = app.get()
    private val lockState get() = activity.appLock.state.value
    private fun activeServer() = runBlocking { store.activeServerId.first() }
    private fun until(what: String, cond: () -> Boolean) = compose.waitUntil(what, 10_000) { compose.waitForIdle(); cond() }
    private fun shows(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes(false).isNotEmpty()
    private val settingsIcon = hasContentDescription("Settings")
    private val unlockButton = hasText("Unlock") and hasClickAction()

    private fun create(intent: Intent = Intent(Intent.ACTION_MAIN), state: Bundle? = null) {
        app = Robolectric.buildActivity(MainActivity::class.java, intent).create(state)
        activity.auth.credentialScreenOnly = true
    }

    private fun open(intent: Intent = Intent(Intent.ACTION_MAIN), state: Bundle? = null) {
        create(intent, state)
        app.start().resume().visible()
    }

    private fun leave() { app.pause().stop() }
    private fun idle(ms: Long) = ShadowSystemClock.advanceBy(Duration.ofMillis(ms))

    /** What Android asked the user for, or null. */
    private fun question(): Intent? {
        compose.waitForIdle()
        return shadowOf(activity).nextStartedActivityForResult?.intent?.also { lastQuestion = it }
    }
    private var lastQuestion: Intent? = null
    private fun answer(result: Int) = compose.runOnUiThread { shadowOf(activity).receiveResult(lastQuestion, result, null) }

    private fun unlock() {
        until("NOVA asks") { question() != null }
        answer(Activity.RESULT_OK)
        until("the app is there") { shows(settingsIcon) }
    }

    /** Only the lock screen: one root, no dialog, and not a word of the app. */
    private fun assertOnlyTheLockScreen() {
        assertEquals(listOf("NOVA is locked", "Unlock"), textsInTheWindow())
        assertTrue("a dialog is still a window", ShadowDialog.getShownDialogs().none { it.isShowing })
        assertSecure(true)
    }
    private val explanation = setOf(ctx.getString(R.string.app_lock_no_screen_lock), "Open security settings")

    /** What a screen reader could read. The compose rule itself sees only a resumed activity. */
    private fun textsInTheWindow(): List<String> {
        fun owners(view: View): List<ViewRootForTest> = when (view) {
            is ViewRootForTest -> listOf(view)
            is ViewGroup -> (0 until view.childCount).flatMap { owners(view.getChildAt(it)) }
            else -> emptyList()
        }
        return owners(activity.window.decorView)
            .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false) }
            .flatMap { node ->
                node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } +
                    node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
            }
    }

    private fun assertSecure(secure: Boolean) = assertEquals(secure, activity.window.attributes.flags and FLAG_SECURE != 0)

    @Test fun startsLockedAndShowsNothingUntilTheUserHasAuthenticated() {
        create()
        // Before the setting is read the lock could be on: already then there must be nothing of the app.
        assertEquals(emptyList<String>(), textsInTheWindow() - "NOVA is locked" - "Unlock")
        app.start().resume().visible()
        until("the lock screen") { lockState == LockState.Locked && shows(unlockButton) }
        assertOnlyTheLockScreen()
        unlock()
        compose.onAllNodesWithText("NOVA is locked").assertCountEquals(0)
        assertSecure(true) // the recent apps and screenshots stay blank while the lock is on
    }

    @Test fun withoutTheLockNothingChanges() {
        store(lock = false, servers = listOf(demo))
        open()
        until("the app") { shows(settingsIcon) }
        assertSecure(false)
        leave(); idle(10 * LOCK_AFTER_MS); app.restart().resume()
        assertTrue(shows(settingsIcon))
        assertNull(question())
    }

    @Test fun aCancelledAttemptStaysLockedAndWaitsForTheButton() {
        open()
        until("NOVA asks") { question() != null }
        answer(Activity.RESULT_CANCELED)
        app.pause().resume() // as after Android's PIN screen
        assertNull("asked again by itself", question())
        assertOnlyTheLockScreen()

        compose.onNode(unlockButton).performClick()
        unlock()
    }

    @Test fun aShortTripToTheBackgroundKeepsEverythingAsItWas() {
        open(); unlock()
        openStopArrayDialog()
        leave(); idle(LOCK_AFTER_MS - 1_000); app.restart().resume()
        compose.waitForIdle()
        assertTrue(shows(isDialog()))
        assertNull(question())
    }

    /** WHY: the frame after coming back would still draw the old content if the lock only took effect with it. */
    @Test fun afterAMinuteTheAppIsGoneBeforeItsNextFrame() {
        open(); unlock()
        openStopArrayDialog()
        val dialog = ShadowDialog.getShownDialogs().last { it.isShowing }
        leave()
        idle(LOCK_AFTER_MS)
        compose.mainClock.autoAdvance = false // no frame from here on
        app.restart()
        assertFalse("the dialog is still a window", dialog.isShowing)
        assertOnlyTheLockScreen()

        compose.mainClock.autoAdvance = true
        app.resume()
        unlock()
        assertFalse("a command must not wait behind the lock", shows(isDialog()))
        compose.onNode(hasText("Array", substring = true) and isSelectable()).assertIsSelected()
    }

    /**
     * WHY: on the way back Android can draw a dialog before `onStart`, and one that has drawn stays on
     * screen until the opening animation ends, even if it is removed at once. An API key was readable
     * that way. So while NOVA is away a dialog may have nothing to draw, whatever happens later.
     */
    @Test fun whileTheAppIsAwayADialogHasNothingToDraw() {
        open(); unlock()
        openStopArrayDialog()
        val dialog = dialogWindow()
        leave()
        assertEquals(View.INVISIBLE, dialog.visibility)
        app.restart().resume() // within the minute: everything as it was
        assertEquals(View.VISIBLE, dialog.visibility)
        assertTrue(shows(isDialog()))
    }

    @Test fun withoutTheLockADialogIsLeftAlone() {
        store(lock = false, servers = listOf(demo))
        open()
        until("the app") { shows(settingsIcon) }
        openStopArrayDialog()
        leave()
        assertEquals(View.VISIBLE, dialogWindow().visibility)
    }

    /** WHY: a second instance that is closed stops after this one has started again, and must not blank it. */
    @Test fun aSecondInstanceLeavesTheDialogsOfTheFirstAlone() {
        open(); unlock()
        openStopArrayDialog()
        val second = Robolectric.buildActivity(MainActivity::class.java).create(Bundle()).start().resume().visible()
        second.pause().stop().destroy()
        assertEquals(View.VISIBLE, dialogWindow().visibility)
    }

    private fun dialogWindow() = WindowInspector.getGlobalWindowViews().single { it.rootView !== activity.window.decorView }

    private fun openStopArrayDialog() {
        compose.onNode(hasText("Array", substring = true) and isSelectable()).performClick()
        val stop = hasText("Stop") and hasClickAction()
        until("the Array tab") { shows(stop) }
        compose.onAllNodes(stop).onFirst().performScrollTo().performClick()
        until("the confirmation") { shows(isDialog()) }
    }

    @Test fun anOpenServerFormComesBackWithWhatWasTyped() {
        store(lock = true, servers = emptyList())
        open(); unlock()
        compose.onAllNodes(hasText("Add server") and hasClickAction()).onFirst().performClick()
        val fields = hasSetTextAction() and hasAnyAncestor(isDialog())
        until("the form") { shows(fields) }
        compose.onAllNodes(fields).onFirst().performTextInput("Half-typed")
        compose.waitForIdle()

        leave(); idle(LOCK_AFTER_MS); app.restart()
        assertOnlyTheLockScreen()
        app.resume()
        unlock()
        until("the form is back") { shows(hasText("Half-typed")) }
        // The next one starts empty.
        compose.onNode(hasContentDescription("Close")).performClick()
        // Still known as unsaved input after the lock, so closing asks first (#388).
        until("the question") { shows(hasText("Discard") and hasClickAction()) }
        compose.onNode(hasText("Discard") and hasClickAction()).performClick()
        until("the form is closed") { !shows(isDialog()) }
        compose.onAllNodes(hasText("Add server") and hasClickAction()).onFirst().performClick()
        until("a new form") { shows(fields) }
        compose.onAllNodes(hasText("Half-typed")).assertCountEquals(0)
    }

    /**
     * WHY: the save can end after the app has left the screen. The form is then closed, but the lock still
     * finds it in the composition. The next form must not take it for its own: it showed the first server
     * under the second one's Edit, and Delete named the second and removed the first.
     */
    @Test fun aSaveThatEndsInTheBackgroundLeavesNothingToTheNextForm() {
        FakeAndroidKeyStore.install()
        val first = Server("lock-first", "Server A", "first.example", "https://first.example", "")
        try {
            store(lock = true, servers = listOf(first, other))
            open(); unlock()
            compose.onAllNodes(hasText("Server A") and hasClickAction()).onFirst().performClick()
            until("the server list") { shows(hasContentDescription("Edit Server A")) }
            compose.onNode(hasContentDescription("Edit Server A")).performClick()
            val fields = hasSetTextAction() and hasAnyAncestor(isDialog())
            until("the first form") { shows(fields and hasText("Server A")) }
            compose.onAllNodes(fields).onFirst().performTextReplacement("Renamed")
            compose.onAllNodes(fields).onLast().performTextReplacement("example")
            compose.waitForIdle()

            compose.mainClock.autoAdvance = false // no frame from here on: the app leaves with the form on screen
            compose.onNode(hasText("Save") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
            leave()
            val sheet = ViewModelProvider(activity)[ServerSheetViewModel::class.java]
            untilWithoutAFrame { sheet.target.value == null }
            idle(LOCK_AFTER_MS); app.restart()
            assertOnlyTheLockScreen()
            compose.mainClock.autoAdvance = true
            app.resume()
            until("NOVA asks") { question() != null }
            answer(Activity.RESULT_OK)
            until("the list with the new name") { shows(hasContentDescription("Edit Renamed")) }

            compose.onNode(hasContentDescription("Edit Server B")).performClick()
            until("the second form") { shows(hasText("Delete") and hasClickAction()) }
            compose.waitForIdle()
            compose.onAllNodes(fields).onFirst().assertTextContains("Server B")
            compose.onNode(hasText("Delete") and hasClickAction()).performScrollTo().performClick()
            until("the question") { shows(hasText("Delete Server B?")) }
            compose.onAllNodes(hasText("Delete") and hasClickAction()).onLast().performClick()
            until("the form is closed") { !shows(isDialog()) }
            assertEquals(listOf("Renamed"), runBlocking { store.servers.first() }.map { it.name })
        } finally {
            runBlocking { ApiKeyStore(ctx).remove(first.id) }
            FakeAndroidKeyStore.uninstall()
        }
    }

    private fun untilWithoutAFrame(cond: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!cond()) {
            assertTrue("timed out", System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private fun alertOf(server: Server) = Intent(Intent.ACTION_MAIN)
        .putExtra(EXTRA_SERVER_ID, server.id).putExtra(EXTRA_TARGET, AttentionTarget.Notifications.name)

    private fun assertAlertReached() {
        until("the server of the alert") { activeServer() == other.id }
        until("the notifications") { shows(hasText("Unread", substring = true) and isSelectable()) }
        compose.onNode(hasText("Unread", substring = true) and isSelectable()).assertIsSelected()
    }

    @Test fun anAlertThatStartsTheLockedAppWaitsForTheUnlock() {
        open(alertOf(other))
        until("the lock screen") { shows(unlockButton) }
        compose.waitForIdle()
        assertOnlyTheLockScreen()
        assertEquals("switched behind the lock", demo.id, activeServer())
        unlock()
        assertAlertReached()
    }

    /** From another screen than the main one, and with the intent before the start, as older Android sends it. */
    @Test fun anAlertTappedAfterAMinuteLocksFirstAndThenReachesItsTarget() {
        open(); unlock()
        compose.onNode(settingsIcon).performClick()
        until("the settings") { shows(hasText("App lock")) }
        leave(); idle(LOCK_AFTER_MS)
        app.newIntent(alertOf(other))
        assertOnlyTheLockScreen()
        app.restart().resume()
        compose.waitForIdle()
        assertEquals("switched behind the lock", demo.id, activeServer())
        unlock()
        assertAlertReached()
    }

    @Test fun aNewProcessIsLockedAndStillKnowsTheAlert() {
        open(alertOf(other))
        until("NOVA asks") { question() != null }
        val state = Bundle()
        app.pause().stop().saveInstanceState(state).destroy()
        activity.appLock.promptAgain()

        open(state = throughAParcel(state))
        assertOnlyTheLockScreen()
        unlock()
        assertAlertReached()
    }

    @Test fun theOpenScreenSurvivesTheEndOfTheProcessBehindTheLock() {
        open(); unlock()
        compose.onNode(settingsIcon).performClick()
        until("the settings") { shows(hasText("App lock")) }
        leave(); idle(LOCK_AFTER_MS); app.restart().resume()
        assertOnlyTheLockScreen()
        until("NOVA asks") { question() != null }
        val state = Bundle()
        app.pause().stop().saveInstanceState(state).destroy()
        activity.appLock.promptAgain()

        create(state = throughAParcel(state))
        app.start().resume().visible()
        until("NOVA asks") { question() != null }
        answer(Activity.RESULT_OK)
        until("the settings are back") { shows(hasText("App lock")) }
    }

    private fun throughAParcel(state: Bundle): Bundle {
        val parcel = Parcel.obtain()
        parcel.writeBundle(state)
        parcel.setDataPosition(0)
        return parcel.readBundle(ctx.classLoader)!!.also { parcel.recycle() }
    }

    /** WHY: opening would make "remove the PIN" the way around the lock; a dead end would lock the owner out. */
    @Test fun aRemovedScreenLockKeepsNovaLockedAndSaysTheWayOut() {
        keyguard.setIsDeviceSecure(false)
        open()
        val wayOut = hasText("Open security settings") and hasClickAction()
        until("the explanation") { shows(wayOut) }
        assertFalse(shows(unlockButton))
        assertEquals(listOf("NOVA is locked") + explanation, textsInTheWindow())
        assertSecure(true)
        assertNull(question())
        compose.onNode(wayOut).performClick()
        assertEquals(Settings.ACTION_SECURITY_SETTINGS, shadowOf(activity).nextStartedActivity.action)

        leave()
        keyguard.setIsDeviceSecure(true) // set up again
        app.restart().resume()
        unlock()
    }

    private val lockSwitch = isToggleable() and SemanticsMatcher("the App lock switch") { node ->
        // The switch right of the "App lock" text: the nearest one below its top edge.
        val label = compose.onNodeWithText("App lock").fetchSemanticsNode().boundsInRoot
        node.boundsInRoot.center.y in label.top..(label.bottom + 200) && node.boundsInRoot.left > label.left
    }

    private fun openSettings() {
        until("the app") { shows(settingsIcon) }
        compose.onNode(settingsIcon).performClick()
        until("the settings") { shows(hasText("App lock")) }
        compose.onNodeWithText("App lock").performScrollTo()
        compose.waitForIdle()
    }

    @Test fun theSwitchMovesOnlyAfterAnAuthentication() {
        store(lock = false, servers = listOf(demo))
        open(); openSettings()
        compose.onNode(lockSwitch).assertIsOff().performClick()
        assertNotNull(question())
        answer(Activity.RESULT_CANCELED)
        compose.onNode(lockSwitch).assertIsOff().performClick()
        assertNotNull(question())
        assertFalse(runBlocking { store.appLockEnabled.first() })
        assertSecure(false)
        answer(Activity.RESULT_OK)
        until("switched on") { lockState == LockState.Unlocked }
        compose.waitForIdle()
        assertSecure(true)

        compose.onNode(lockSwitch).assertIsOn().performClick()
        assertNotNull(question())
        answer(Activity.RESULT_CANCELED)
        compose.waitForIdle()
        compose.onNode(lockSwitch).assertIsOn().performClick()
        assertTrue(runBlocking { store.appLockEnabled.first() })
        assertNotNull(question())
        answer(Activity.RESULT_OK)
        until("switched off") { lockState == LockState.Off }
        compose.waitForIdle()
        assertSecure(false)
    }

    @Test fun withoutAScreenLockTheSwitchIsUnavailableAndSaysWhy() {
        store(lock = false, servers = listOf(demo))
        keyguard.setIsDeviceSecure(false)
        open(); openSettings()
        compose.onNode(lockSwitch).assertIsNotEnabled()
        compose.onNode(hasText("This needs a screen lock", substring = true)).assertExists()
    }

    /** WHY: a phone whose sensor is broken, empty or locked out must still get to the PIN (Android 9 and 10). */
    @Test fun onlyGivingUpEndsAnAttempt() {
        assertTrue(endsTheAttempt(BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED))
        assertTrue(endsTheAttempt(BiometricPrompt.BIOMETRIC_ERROR_CANCELED))
        assertTrue(endsTheAttempt(BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT))
        assertFalse(endsTheAttempt(BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS))
        assertFalse(endsTheAttempt(BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT))
        assertFalse(endsTheAttempt(BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT))
        assertFalse(endsTheAttempt(BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT))
    }
}
