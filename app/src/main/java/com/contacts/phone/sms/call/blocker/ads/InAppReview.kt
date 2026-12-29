package com.contacts.phone.sms.call.blocker.ads

import android.app.Activity
import androidx.core.content.edit
import com.contacts.phone.sms.call.blocker.Analytics
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * Play in-app review from RC (`In_App_Review_Show`, `In_App_Review_Interval` = sessions between asks, `In_App_Review_Max`).
 * Call [ask] right after the user finishes a main task, never on the first launch, in onboarding or over an ad.
 */
object InAppReview {
    fun ask(activity: Activity) {
        if (!AdConfig.bool(activity, "In_App_Review_Show") || Ads.showing || activity.isFinishing) return
        val p = activity.getSharedPreferences("ad_counters", android.content.Context.MODE_PRIVATE)
        val sessions = p.getInt("review_sessions", 0) + 1
        val asked = p.getInt("review_asked", 0)
        p.edit { putInt("review_sessions", sessions) }
        val max = AdConfig.int(activity, "In_App_Review_Max", 3)
        if (sessions < 2 || asked >= max || (sessions - 2) % AdConfig.int(activity, "In_App_Review_Interval", 3).coerceAtLeast(1) != 0) return
        val manager = ReviewManagerFactory.create(activity)
        manager.requestReviewFlow().addOnSuccessListener { info ->
            if (activity.isFinishing || activity.isDestroyed) return@addOnSuccessListener
            p.edit { putInt("review_asked", asked + 1) }
            Analytics.log(activity, "review_requested")
            Ads.skipNextAppOpen = true
            manager.launchReviewFlow(activity, info).addOnCompleteListener { Analytics.log(activity, "review_flow_done") }
        }
    }
}
