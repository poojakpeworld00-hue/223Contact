package com.contacts.phone.sms.call.blocker

import android.app.Application
import io.lighthouse.push.LightHouse
import io.lighthouse.push.LightHouseConfig
import io.lighthouse.push.extended.LightHouseRichPush
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.data.local.applyNightMode
import com.contacts.phone.sms.call.blocker.di.AppContainer

class ContactsApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(AppLocale.wrap(base))

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        applyNightMode(container.settings.theme.value)
        Analytics.launch(this)
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            private var leftAt = 0L
            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) {
                leftAt = android.os.SystemClock.elapsedRealtime()
                Analytics.log(this@ContactsApp, "app_exit", "reason" to if (Ads.skipNextAppOpen) "ad_click" else "home")
            }
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) {
                if (leftAt > 0) Analytics.log(this@ContactsApp, "app_return", "away_s" to (android.os.SystemClock.elapsedRealtime() - leftAt) / 1000)
            }
        })
        Ads.install(this)
        com.contacts.phone.sms.call.blocker.notify.Comeback.install(this)
        LightHouseRichPush.setActivities(
            splashActivity = MainActivity::class.java,
            richPushActivity = com.contacts.phone.sms.call.blocker.call.AfterCallActivity::class.java,
        )
        // Debug installs count as paid, so the paid half of the ad config is what gets tested ("organic" for the other half).
        if (BuildConfig.DEBUG) LightHouse.debugForceInstallSource("paid")
        LightHouse.initialize(
            this,
            LightHouseConfig(
                apiKey = Keys.unmask(BuildConfig.LH_API_KEY),
                baseUrl = "https://api.falconpush.com",
                richPushActivity = com.contacts.phone.sms.call.blocker.call.AfterCallActivity::class.java,
                onRemoteConfigSync = { com.contacts.phone.sms.call.blocker.ads.AdConfig.ingest(this) },
            )
        )
    }
}
