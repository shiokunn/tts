package dev.irodori.tts

import android.app.Activity
import android.app.Application
import android.os.Bundle
import dev.irodori.tts.core.AppContainer

class IrodoriApp : Application() {

    lateinit var container: AppContainer
        private set

    /** Number of started activities (main thread only); drives foreground checks. */
    @Volatile
    private var startedActivityCount: Int = 0

    /** True while at least one activity is started (app is in the foreground). */
    val isInForeground: Boolean
        get() = startedActivityCount > 0

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivityCount++
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivityCount--
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}
