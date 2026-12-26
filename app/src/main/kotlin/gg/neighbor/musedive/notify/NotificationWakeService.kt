// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.notify

import android.app.Notification
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import gg.neighbor.musedive.museDive

/**
 * Watches for notifications from the apps the owner chose on the notification-wake page and hands them
 * to [NotifyWake]. Anything from an app the owner did not choose is ignored without its content being
 * read; the same goes for MuseDive's own notifications, ongoing ones and group summaries.
 */
class NotificationWakeService : NotificationListenerService() {

    override fun onListenerConnected() {
        NotifyWake.onLinkReady(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName || sbn.isOngoing) return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val prefs = museDive.prefs
        if (!prefs.notifyEnabled.value || prefs.policy.value.paused || !prefs.agreed.value) return
        if (pkg !in prefs.notifyApps.value || pkg in prefs.policy.value.blockedPackages) return

        val extras = sbn.notification.extras
        val title = firstText(extras, Notification.EXTRA_CONVERSATION_TITLE, Notification.EXTRA_TITLE)
        val text = longestText(extras)
        if (title.isBlank() && text.isBlank()) return
        val label = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
        NotifyWake.offer(
            this,
            NotifyWake.Item(
                key = sbn.key,
                packageName = pkg,
                appLabel = label,
                title = title,
                text = text,
                withPreview = pkg !in prefs.notifyQuietApps.value,
                atMs = sbn.postTime,
            ),
        )
    }

    private fun firstText(extras: Bundle, vararg keys: String): String =
        keys.firstNotNullOfOrNull { extras.getCharSequence(it)?.toString()?.trim()?.takeIf(String::isNotEmpty) }
            .orEmpty()

    /** The most complete preview the notification carries: messaging style, big text, then plain text. */
    private fun longestText(extras: Bundle): String {
        val candidates = mutableListOf<String>()
        // MessagingStyle messages arrive as bundles with "text" (and "sender") entries.
        @Suppress("DEPRECATION")
        val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        messages?.lastOrNull()?.let { last ->
            (last as? Bundle)?.getCharSequence("text")?.toString()?.let(candidates::add)
        }
        extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.let(candidates::add)
        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.joinToString("\n") { it.toString() }?.let(candidates::add)
        extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.let(candidates::add)
        extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.let(candidates::add)
        return candidates.map { it.trim() }.filter { it.isNotEmpty() }.maxByOrNull { it.length }.orEmpty()
    }
}
