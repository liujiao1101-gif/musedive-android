// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive

import android.content.Context
import java.util.UUID
import gg.neighbor.musedive.core.command.OwnerPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The owner's choices. Nothing secret lives here (pairing tokens are in [gg.neighbor.musedive.link.PairingStore]). */
class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var setupStep: String?
        get() = prefs.getString("setup_step", null)
        set(value) = prefs.edit().putString("setup_step", value).apply()

    // Persist before sending the first note so a process restart cannot split the conversation.
    @Synchronized
    fun voiceChat(): UUID? = sideChat("voice_side_chat")

    /** The notification-wake conversation, kept apart from the voice one. */
    @Synchronized
    fun notifyChat(): UUID? = sideChat("notify_side_chat")

    private fun sideChat(key: String): UUID? {
        val saved = prefs.getString(key, null)
        if (saved != null) return runCatching { UUID.fromString(saved) }.getOrNull()
            ?.takeIf { it.version() == 4 && it.variant() == 2 && it.toString() == saved }
        val id = UUID.randomUUID()
        return id.takeIf { prefs.edit().putString(key, id.toString()).commit() }
    }

    private val resident = MutableStateFlow(prefs.getBoolean("resident", true))
    val showAvatar = resident.asStateFlow()

    fun setAvatar(value: Boolean) {
        prefs.edit().putBoolean("resident", value).apply()
        resident.value = value
    }

    private val _policy = MutableStateFlow(
        OwnerPolicy(prefs.getBoolean(PAUSED, false), prefs.getStringSet(BLOCKED, emptySet()).orEmpty().toSet()),
    )
    val policy: StateFlow<OwnerPolicy> = _policy.asStateFlow()

    private val _agreed = MutableStateFlow(prefs.getBoolean(AGREED, false))
    /** The prominent disclosure was accepted; no accessibility step comes before it. */
    val agreed: StateFlow<Boolean> = _agreed.asStateFlow()

    /** The owner pressed Start and has not quit: the link comes back after a reboot. */
    var shouldRun: Boolean
        get() = prefs.getBoolean(SHOULD_RUN, false)
        set(value) = prefs.edit().putBoolean(SHOULD_RUN, value).apply()

    fun setPaused(paused: Boolean) {
        prefs.edit().putBoolean(PAUSED, paused).apply()
        _policy.value = _policy.value.copy(paused = paused)
    }

    fun setBlocked(packages: Set<String>) {
        prefs.edit().putStringSet(BLOCKED, packages).apply()
        _policy.value = _policy.value.copy(blockedPackages = packages)
    }

    fun setAgreed(agreed: Boolean) {
        prefs.edit().putBoolean(AGREED, agreed).apply()
        _agreed.value = agreed
    }

    // --- Notification wake: which apps' notifications may wake Muse, and how the last one went. ---

    private val _notifyEnabled = MutableStateFlow(prefs.getBoolean(NOTIFY_ENABLED, true))
    /** Master switch for forwarding chosen apps' notifications to Muse. On by default; QQ is the only
     *  app chosen until the owner picks more, and nothing happens without notification access. */
    val notifyEnabled: StateFlow<Boolean> = _notifyEnabled.asStateFlow()

    fun setNotifyEnabled(value: Boolean) {
        prefs.edit().putBoolean(NOTIFY_ENABLED, value).apply()
        _notifyEnabled.value = value
    }

    // Absent key (never chosen) means the default, QQ only; a stored empty set means the owner chose none.
    private val _notifyApps = MutableStateFlow(
        if (prefs.contains(NOTIFY_APPS)) prefs.getStringSet(NOTIFY_APPS, emptySet()).orEmpty().toSet()
        else setOf(QQ_PACKAGE),
    )
    /** Packages whose notifications wake Muse. Only these are ever read. */
    val notifyApps: StateFlow<Set<String>> = _notifyApps.asStateFlow()

    fun setNotifyApps(packages: Set<String>) {
        prefs.edit().putStringSet(NOTIFY_APPS, packages).apply()
        _notifyApps.value = packages
    }

    private val _notifyQuietApps = MutableStateFlow(
        prefs.getStringSet(NOTIFY_QUIET_APPS, emptySet()).orEmpty().toSet(),
    )
    /** Chosen packages forwarded as "new message" only, without sender or preview text. */
    val notifyQuietApps: StateFlow<Set<String>> = _notifyQuietApps.asStateFlow()

    fun setNotifyQuietApps(packages: Set<String>) {
        prefs.edit().putStringSet(NOTIFY_QUIET_APPS, packages).apply()
        _notifyQuietApps.value = packages
    }

    /** The last notification-wake attempt: when, which app, whether it reached Muse, and why not.
     *  Never the notification's own text. */
    data class NotifyLast(val atMs: Long, val appLabel: String, val ok: Boolean, val reason: String)

    private val _notifyLast = MutableStateFlow(
        prefs.getLong(NOTIFY_LAST_AT, 0L).takeIf { it > 0 }?.let { at ->
            NotifyLast(
                at,
                prefs.getString(NOTIFY_LAST_APP, "").orEmpty(),
                prefs.getBoolean(NOTIFY_LAST_OK, false),
                prefs.getString(NOTIFY_LAST_REASON, "").orEmpty(),
            )
        },
    )
    val notifyLast: StateFlow<NotifyLast?> = _notifyLast.asStateFlow()

    fun setNotifyLast(last: NotifyLast) {
        prefs.edit()
            .putLong(NOTIFY_LAST_AT, last.atMs)
            .putString(NOTIFY_LAST_APP, last.appLabel)
            .putBoolean(NOTIFY_LAST_OK, last.ok)
            .putString(NOTIFY_LAST_REASON, last.reason)
            .apply()
        _notifyLast.value = last
    }

    companion object {
        const val QQ_PACKAGE = "com.tencent.mobileqq"
        private const val PAUSED = "paused"
        private const val BLOCKED = "blocked_packages"
        private const val AGREED = "disclosure_agreed"
        private const val SHOULD_RUN = "should_run"
        private const val NOTIFY_ENABLED = "notify_wake_enabled"
        private const val NOTIFY_APPS = "notify_wake_apps"
        private const val NOTIFY_QUIET_APPS = "notify_wake_quiet_apps"
        private const val NOTIFY_LAST_AT = "notify_wake_last_at"
        private const val NOTIFY_LAST_APP = "notify_wake_last_app"
        private const val NOTIFY_LAST_OK = "notify_wake_last_ok"
        private const val NOTIFY_LAST_REASON = "notify_wake_last_reason"
    }
}
