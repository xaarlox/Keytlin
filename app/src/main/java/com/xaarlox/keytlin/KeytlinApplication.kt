package com.xaarlox.keytlin

import android.app.Application
import androidx.lifecycle.ProcessLifecycleOwner
import com.xaarlox.keytlin.data.security.AutoLockManager
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/** Hilt entry point: the application-level dependency graph is created here */
@HiltAndroidApp
class KeytlinApplication : Application() {

    @Inject
    lateinit var autoLockManager: AutoLockManager

    override fun onCreate() {
        super.onCreate() // Hilt injects the fields here
        // Foreground/background of the whole app, not of a single screen
        ProcessLifecycleOwner.get().lifecycle.addObserver(autoLockManager)
    }
}