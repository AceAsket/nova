package io.github.nofuturekid.nova

import android.app.Application
import android.content.res.Configuration as AndroidConfiguration
import android.content.res.Resources
import android.os.LocaleList
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import io.github.nofuturekid.nova.data.alerts.AlertNotifier
import javax.inject.Inject

/** Application resources for workers and formatters outside composition. Never cache resolved text. */
internal lateinit var appResources: Resources
    private set

/**
 * Also WorkManager's [Configuration.Provider]: WorkManager is initialised on demand, the
 * first time alerts are switched on or a scheduled check runs, never at app start. The
 * automatic initializer is removed in the manifest (ADR-0048).
 */
@HiltAndroidApp
class NovaApp : Application(), Configuration.Provider {
    @Inject lateinit var alertNotifier: AlertNotifier
    private var channelLocales: LocaleList? = null

    override fun onCreate() {
        appResources = resources
        super.onCreate()
        refreshChannelLabels()
    }

    override fun onConfigurationChanged(newConfig: AndroidConfiguration) {
        super.onConfigurationChanged(newConfig)
        refreshChannelLabels()
    }

    // Android keeps channel labels across app updates. Refresh on each cold start and
    // on locale changes in a running process, without enabling alerts or starting work.
    private fun refreshChannelLabels() {
        val locales = resources.configuration.locales
        if (channelLocales == locales) return
        alertNotifier.refreshExistingChannels()
        channelLocales = locales
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()
}
