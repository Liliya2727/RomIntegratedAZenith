package com.android.azenithspace

import android.app.Application
import android.content.Context
import android.os.Build
import org.lsposed.hiddenapibypass.HiddenApiBypass

class AZenithSpaceApp : Application() {
    companion object {
        @Volatile
        lateinit var appContext: Context
            private set

        fun isInitialized(): Boolean = ::appContext.isInitialized
    }

    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
        }
    }

    override fun onCreate() {
        super.onCreate()
        appContext = applicationContext
    }
}
