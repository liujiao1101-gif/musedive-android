// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.ui

import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import gg.neighbor.musedive.R
import gg.neighbor.musedive.ui.theme.ActionRow
import gg.neighbor.musedive.ui.theme.Module
import gg.neighbor.musedive.ui.theme.MuseType
import gg.neighbor.musedive.ui.theme.PageTop
import gg.neighbor.musedive.ui.theme.SectionHeading
import gg.neighbor.musedive.ui.theme.Space

/**
 * The MuseDive keyboard: why it exists, whether it is enabled and selected, and the two
 * system doors (enable in Settings, switch with the picker). Re-read after a trip to
 * Settings, like the notification-wake page.
 */
@Composable
fun ImeScreen(resumes: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val imm = remember { context.getSystemService(InputMethodManager::class.java) }
    val enabled = remember(resumes) {
        imm?.enabledInputMethodList?.any { it.packageName == context.packageName } == true
    }
    val current = remember(resumes) {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith(context.packageName + "/") == true
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.side),
        ) {
            PageTop(stringResource(R.string.ime_title), onBack)
            Text(stringResource(R.string.ime_body), style = MuseType.note)
            SectionHeading("01", stringResource(R.string.ime_state))
            Module {
                Text(
                    stringResource(if (enabled) R.string.ime_enabled_on else R.string.ime_enabled_off),
                    style = MuseType.note,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.error,
                )
                Text(
                    stringResource(if (current) R.string.ime_current_on else R.string.ime_current_off),
                    style = MuseType.note,
                )
                if (!enabled) {
                    ActionRow(stringResource(R.string.ime_open_settings), {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    })
                }
                if (enabled && !current) {
                    ActionRow(stringResource(R.string.ime_pick), {
                        runCatching { imm?.showInputMethodPicker() }
                    })
                }
            }
            SectionHeading("02", stringResource(R.string.ime_how))
            Module {
                Text(stringResource(R.string.ime_how_body), style = MuseType.note)
            }
        }
    }
}
