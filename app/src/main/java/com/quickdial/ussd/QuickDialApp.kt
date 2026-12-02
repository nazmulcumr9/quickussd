package com.quickdial.ussd

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.quickdial.ussd.service.AppLockManager
import com.quickdial.ussd.service.DialerSessionManager

class QuickDialApp : Application(), Application.ActivityLifecycleCallbacks {

    private var startedActivities = 0

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        if (startedActivities == 0) {
            AppLockManager.onAppForegrounded(this)
        }
        startedActivities++
    }

    override fun onActivityStopped(activity: Activity) {
        startedActivities = (startedActivities - 1).coerceAtLeast(0)
        if (startedActivities == 0) {
            // Do not start lock countdown while an automated USSD dial session is active
            if (!DialerSessionManager.isSessionActive()) {
                AppLockManager.onAppBackgrounded()
            }
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
