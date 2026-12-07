package com.xaarlox.keytlin.data.security

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.xaarlox.keytlin.data.VaultRepository
import com.xaarlox.keytlin.data.settings.AutoLockSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Locks the vault when the app has been in the background longer than the chosen timeout
 *
 * Subscribed to the whole-process lifecycle (ProcessLifecycleOwner): ON_STOP comes when the
 * last screen of the app is hidden (home button, another app), not on screen rotation.
 * Two mechanisms, because Android may freeze a background process and the timer would be late:
 * - a timer in the background locks exactly on time if the process is running;
 * - on return, the elapsed time is checked before the content is shown again
 */
class AutoLockManager(
    private val repository: VaultRepository,
    private val settings: AutoLockSettings,
    private val scope: CoroutineScope,
    private val elapsedRealtime: () -> Long
) : DefaultLifecycleObserver {

    private var backgroundSince: Long? = null
    private var lockAfterMs = 0L
    private var lockJob: Job? = null
    private var expectingExternalActivity = false

    /**
     * The app is about to open a system screen (file picker for export/import).
     * The next trip to the background then gets at least [EXTERNAL_ACTIVITY_GRACE_MS],
     * so "Immediately" does not lock the vault while the user is choosing a file
     */
    fun expectExternalActivity() {
        expectingExternalActivity = true
    }

    override fun onStop(owner: LifecycleOwner) = onAppBackground()

    override fun onStart(owner: LifecycleOwner) = onAppForeground()

    fun onAppBackground() {
        val external = expectingExternalActivity
        expectingExternalActivity = false

        val timeout = settings.timeout.value.millis ?: return // Never
        val lockAfter = if (external) maxOf(timeout, EXTERNAL_ACTIVITY_GRACE_MS) else timeout
        if (lockAfter == 0L) {
            repository.lock()
            return
        }

        backgroundSince = elapsedRealtime()
        lockAfterMs = lockAfter
        lockJob?.cancel()
        lockJob = scope.launch {
            delay(lockAfter)
            repository.lock()
        }
    }

    fun onAppForeground() {
        expectingExternalActivity = false
        lockJob?.cancel()
        lockJob = null

        val since = backgroundSince ?: return
        backgroundSince = null
        if (elapsedRealtime() - since >= lockAfterMs) repository.lock()
    }

    companion object {
        const val EXTERNAL_ACTIVITY_GRACE_MS = 2 * 60_000L
    }
}