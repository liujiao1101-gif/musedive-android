// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import gg.neighbor.musedive.R
import gg.neighbor.musedive.a11y.AppLauncher
import gg.neighbor.musedive.core.command.LauncherApp
import gg.neighbor.musedive.museDive
import gg.neighbor.musedive.ui.theme.ActionRow
import gg.neighbor.musedive.ui.theme.Module
import gg.neighbor.musedive.ui.theme.MuseType
import gg.neighbor.musedive.ui.theme.PageTop
import gg.neighbor.musedive.ui.theme.SectionHeading
import gg.neighbor.musedive.ui.theme.Space
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Which apps' notifications may wake Muse. The owner switches apps on here; only those are ever read.
 * Each chosen app either forwards its preview text or only reminds Muse that a message arrived.
 */
@Composable
fun NotifyScreen(resumes: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.museDive
    val enabled by app.prefs.notifyEnabled.collectAsState()
    val chosen by app.prefs.notifyApps.collectAsState()
    val quiet by app.prefs.notifyQuietApps.collectAsState()
    val policy by app.prefs.policy.collectAsState()
    val last by app.prefs.notifyLast.collectAsState()
    // Re-read after a trip to Settings, like the setup state.
    val accessGranted = remember(resumes) {
        Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            ?.split(':')?.any { it.startsWith(context.packageName + "/") } == true
    }
    val apps = remember {
        AppLauncher(context).apps()
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
    }
    var query by remember { mutableStateOf("") }
    val shown = apps
        .filter { query.isBlank() || it.label.contains(query, ignoreCase = true) }
        .sortedWith(compareByDescending<LauncherApp> { it.packageName in chosen }.thenBy { it.label.lowercase() })

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 560.dp).fillMaxSize().padding(horizontal = Space.side)) {
            item {
                PageTop(stringResource(R.string.notify_title), onBack)
                Text(stringResource(R.string.notify_body), style = MuseType.note)
                SectionHeading("01", stringResource(R.string.notify_master))
                Module {
                    NotifyToggle(stringResource(R.string.notify_master), enabled, app.prefs::setNotifyEnabled)
                    Text(
                        stringResource(
                            if (accessGranted) R.string.notify_access_on else R.string.notify_access_off,
                        ),
                        style = MuseType.note,
                        color = if (accessGranted) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.error,
                    )
                    if (!accessGranted) {
                        ActionRow(stringResource(R.string.notify_access_open), {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        })
                    }
                }
                SectionHeading("02", stringResource(R.string.notify_title))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.notify_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(bottom = Space.s),
                )
            }
            items(shown, key = { it.packageName }) { launcher ->
                val blocked = launcher.packageName in policy.blockedPackages
                val on = launcher.packageName in chosen && !blocked
                Row(
                    Modifier.fillMaxWidth().padding(vertical = Space.xs),
                    horizontalArrangement = Arrangement.spacedBy(Space.m),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(launcher.packageName)
                    Column(Modifier.weight(1f)) {
                        Text(launcher.label)
                        when {
                            blocked -> Text(
                                stringResource(R.string.notify_blocked),
                                style = MuseType.small,
                                color = MaterialTheme.colorScheme.error,
                            )
                            on -> Text(
                                stringResource(
                                    if (launcher.packageName in quiet) R.string.notify_preview_off
                                    else R.string.notify_preview_on,
                                ),
                                style = MuseType.small,
                                modifier = Modifier.clickable(role = Role.Button) {
                                    val quietApps = app.prefs.notifyQuietApps.value
                                    app.prefs.setNotifyQuietApps(
                                        if (launcher.packageName in quietApps) quietApps - launcher.packageName
                                        else quietApps + launcher.packageName,
                                    )
                                }.padding(vertical = Space.xs),
                            )
                        }
                    }
                    Switch(
                        checked = on,
                        enabled = !blocked,
                        onCheckedChange = { checked ->
                            val packages = app.prefs.notifyApps.value
                            app.prefs.setNotifyApps(
                                if (checked) packages + launcher.packageName else packages - launcher.packageName,
                            )
                        },
                    )
                }
            }
            item {
                SectionHeading("03", stringResource(R.string.notify_last))
                Module {
                    val record = last
                    if (record == null) {
                        Text(stringResource(R.string.notify_last_none), style = MuseType.note)
                    } else {
                        val time = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(record.atMs))
                        Text(
                            if (record.ok) stringResource(R.string.notify_last_ok, time, record.appLabel)
                            else stringResource(R.string.notify_last_failed, time, record.appLabel, record.reason),
                            style = MuseType.note,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NotifyToggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change)
            .padding(vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MuseType.note)
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
private fun AppIcon(packageName: String) {
    val context = LocalContext.current
    val bitmap = remember(packageName) {
        runCatching {
            context.packageManager.getApplicationIcon(packageName).toBitmap(96)
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.size(36.dp))
    } else {
        Box(Modifier.size(36.dp))
    }
}

private fun Drawable.toBitmap(sizePx: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    setBounds(0, 0, sizePx, sizePx)
    draw(canvas)
    return bitmap
}
