package com.itemshop.app.platform

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.pico.spatial.ui.foundation.dsl.launch
import com.itemshop.app.content.LyricRuntime
import com.itemshop.app.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // 退到后台 / 关掉店铺就把正片播放器放掉，别让它一个人在后台接着唱
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {
                runCatching { LyricRuntime.stopAll() }
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {
                runCatching { LyricRuntime.stopAll() }
            }
        })
        launch(::mainApp)
    }
}
