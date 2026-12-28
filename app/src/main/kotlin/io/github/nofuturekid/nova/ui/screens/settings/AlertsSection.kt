package io.github.nofuturekid.nova.ui.screens.settings

import androidx.compose.ui.platform.LocalResources
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.appResources
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.nofuturekid.nova.data.alerts.ALERT_INTERVALS_MIN
import io.github.nofuturekid.nova.data.alerts.AlertLevel
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.SectionLabel
import io.github.nofuturekid.nova.ui.components.Tone
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.components.UnraidCard
import io.github.nofuturekid.nova.ui.theme.UnraidDims
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val TIPS_URL = "https://dontkillmyapp.com"
private const val INSTANT_ALERTS_URL = "https://github.com/hellwand/nova#alerts-outside-the-app"

/**
 * Settings, Notifications: the switch for alerts outside the app (ADR-0048) and its choices.
 * Emits its own label and card into the Settings column.
 *
 * The permission flow lives here because the system's request needs the activity: the switch
 * opens an explanation, "Turn on" asks Android for the permission (Android 13 and later, when it
 * is not granted yet) and only a granted answer reaches [AlertsViewModel.onPermissionResult] as
 * true, which is the one place that schedules anything. A denial leaves the switch off.
 */
@Composable
fun AlertsSection(vm: AlertsViewModel = hiltViewModel()) {
    val res = LocalResources.current
    val ui by vm.state.collectAsState()
    val ctx = LocalContext.current
    var showExplanation by remember { mutableStateOf(false) }
    var resumes by remember { mutableIntStateOf(0) }

    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.onPermissionResult(granted)
    }

    // Coming back from Android's settings: the notification block or the battery setting may have changed.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshNotificationsAllowed()
                resumes++
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    val t = UnraidTheme.colors
    val settings = ui.settings
    SectionLabel(res.getString(R.string.notifications))
    UnraidCard(padding = UnraidTheme.tokens.pad) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(res.getString(R.string.alerts_title), color = t.text, style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = if (settings.enabled) {
                            res.getString(R.string.alerts_on, intervalPhrase(settings.intervalMinutes))
                        } else {
                            res.getString(R.string.alerts_off)
                        },
                        color = t.muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Toggle(value = settings.enabled, onChange = { on -> if (on) showExplanation = true else vm.turnOff() })
            }

            if (ui.blocked || ui.channelBlocked) {
                Text(
                    text = if (ui.channelBlocked) {
                        res.getString(R.string.channels_blocked)
                    } else if (settings.enabled) {
                        res.getString(R.string.notifications_blocked)
                    } else {
                        res.getString(R.string.allow_notifications)
                    },
                    color = t.warn,
                    style = MaterialTheme.typography.bodyMedium,
                )
                UnraidButton(
                    onClick = { ctx.open(notificationSettingsIntent(ctx)) },
                    label = res.getString(R.string.notification_settings),
                    variant = BtnVariant.Tonal,
                )
            }

            if (ui.hasDemoServer) {
                Text(
                    text = res.getString(R.string.demo_not_checked),
                    color = t.muted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            if (settings.enabled) {
                Option(res.getString(R.string.interval), res.getString(R.string.interval_hint)) {
                    Segmented(
                        value = settings.intervalMinutes,
                        options = ALERT_INTERVALS_MIN,
                        label = ::intervalLabel,
                        onChange = vm::setInterval,
                    )
                }
                Option(res.getString(R.string.alert_level), res.getString(R.string.alert_level_hint)) {
                    Segmented(
                        value = settings.level,
                        options = listOf(AlertLevel.AlertsAndWarnings, AlertLevel.AlertsOnly),
                        label = { if (it == AlertLevel.AlertsOnly) res.getString(R.string.alerts_only) else res.getString(R.string.alerts_warnings) },
                        onChange = vm::setLevel,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SettingRow(label = res.getString(R.string.wifi_only)) {
                        Toggle(value = settings.unmeteredOnly, onChange = vm::setUnmeteredOnly)
                    }
                    Text(res.getString(R.string.wifi_hint), color = t.muted, style = MaterialTheme.typography.bodySmall)
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = res.getString(R.string.test_alert_hint),
                        color = t.muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    UnraidButton(
                        onClick = vm::sendTest,
                        label = res.getString(R.string.send_test),
                        variant = BtnVariant.Tonal,
                        enabled = ui.canTest && !ui.testing && !ui.blocked,
                    )
                    ui.testMessage?.let {
                        Text(it(), color = t.text, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                if (ui.servers.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(res.getString(R.string.last_check), color = t.muted, style = MaterialTheme.typography.labelLarge)
                        ui.servers.forEach { (server, lastCheck) ->
                            val line = serverCheckLine(server, lastCheck)
                            Column {
                                Text(line.name, color = t.text, style = MaterialTheme.typography.labelLarge)
                                Text(
                                    text = line.text.replaceFirstChar { it.uppercase() } +
                                        (line.atEpochMs?.let { " · ${formatCheckTime(it)}" } ?: ""),
                                    color = t.muted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }

                val batteryOptimised = remember(resumes) { ctx.isBatteryOptimised() }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = res.getString(R.string.background_delay) +
                            if (batteryOptimised) " " + res.getString(R.string.battery_delay) else "",
                        color = t.muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (batteryOptimised) {
                            TextButton(onClick = { ctx.open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) {
                                Text(res.getString(R.string.battery_settings), color = t.accent)
                            }
                        }
                        TextButton(onClick = { ctx.open(Intent(Intent.ACTION_VIEW, Uri.parse(TIPS_URL))) }) {
                            Text(res.getString(R.string.phone_tips), color = t.accent)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = res.getString(R.string.ntfy_hint),
                        color = t.muted,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { ctx.open(Intent(Intent.ACTION_VIEW, Uri.parse(INSTANT_ALERTS_URL))) }) {
                        Text(res.getString(R.string.how), color = t.accent)
                    }
                }
            }
        }
    }

    if (showExplanation) {
        ExplanationDialog(
            intervalMinutes = settings.intervalMinutes,
            onTurnOn = {
                showExplanation = false
                if (needsPermissionRequest(ctx)) {
                    permissionRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    vm.onPermissionResult(true)
                }
            },
            onDismiss = { showExplanation = false },
        )
    }
}

@Composable
private fun Option(label: String, help: String, control: @Composable () -> Unit) {
    val t = UnraidTheme.colors
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = t.muted, style = MaterialTheme.typography.labelLarge)
        control()
        Text(help, color = t.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ExplanationDialog(intervalMinutes: Int, onTurnOn: () -> Unit, onDismiss: () -> Unit) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(UnraidDims.radDialog),
        containerColor = t.surface2,
        titleContentColor = t.text,
        textContentColor = t.muted,
        title = { Text(res.getString(R.string.enable_alerts_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            Text(
                text = res.getString(R.string.enable_alerts_body, intervalPhrase(intervalMinutes)),
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
            )
        },
        confirmButton = { UnraidButton(onClick = onTurnOn, label = res.getString(R.string.turn_on), variant = BtnVariant.Text) },
        dismissButton = {
            UnraidButton(
                onClick = onDismiss,
                label = res.getString(R.string.not_now),
                variant = BtnVariant.Text,
                tone = Tone.Neutral,
            )
        },
    )
}

/** Android 13 and later need the runtime permission; before that the channel or app setting is all there is. */
private fun needsPermissionRequest(ctx: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

private fun notificationSettingsIntent(ctx: Context): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)

private fun Context.isBatteryOptimised(): Boolean =
    !getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

/** Starts [intent]; a phone without a matching app (no browser, no settings page) is not worth a crash. */
private fun Context.open(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // Nothing to open it with.
    }
}

private fun intervalLabel(minutes: Int): String = when (minutes) {
    60 -> appResources.getString(R.string.one_hour)
    180 -> appResources.getString(R.string.three_hours)
    else -> appResources.getString(R.string.interval_minutes, minutes)
}

private fun intervalPhrase(minutes: Int): String = when (minutes) {
    60 -> appResources.getString(R.string.time_hour)
    180 -> appResources.getString(R.string.time_three_hours)
    else -> appResources.getQuantityString(R.plurals.time_minutes, minutes, minutes)
}

/** "today 14:05", or the date and time for an older check. */
private fun formatCheckTime(epochMs: Long): String {
    val at = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
    val locale = appResources.configuration.locales[0]
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(at)
    return if (at.toLocalDate() == LocalDate.now(at.zone)) appResources.getString(R.string.today, time) else {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).format(at)
    }
}
