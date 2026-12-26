package com.shubham.photoresizer

import android.app.Application
import android.content.ComponentCallbacks2
import com.shubham.photoresizer.core.common.dispatchers.AppDispatchers
import com.shubham.photoresizer.core.common.logging.AppLogger
import com.shubham.photoresizer.core.data.recovery.CrashRecoveryCoordinator
import com.shubham.photoresizer.di.appModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class PhotoUtilityApp : Application() {
    private val appScope by lazy {
        val dispatchers: AppDispatchers = get()
        CoroutineScope(SupervisorJob() + dispatchers.io)
    }

    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@PhotoUtilityApp)
            modules(appModule)
        }
        val recoveryCoordinator: CrashRecoveryCoordinator = get()
        appScope.launch {
            recoveryCoordinator.runStartupRecovery()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN || level == ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            val logger: AppLogger = get()
            logger.debug("PhotoUtilityApp", "Memory trim signal received (level=$level)")
        }
    }
}
