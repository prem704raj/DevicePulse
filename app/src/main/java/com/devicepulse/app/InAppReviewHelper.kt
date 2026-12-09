package com.devicepulse.app

import android.app.Activity
import com.google.android.play.core.review.ReviewManagerFactory
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Triggers Google Play In-App Review at most once per app session, and ONLY after a user
 * completes a high-value local action (finishing a 15s Cable & Charger Test). Uses Play Store
 * binder IPC without requiring INTERNET permission and degrades silently on non-Play-Store or
 * sideloaded installs.
 */
internal object InAppReviewHelper {
    private val requestedThisSession = AtomicBoolean(false)

    fun maybeRequestReview(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (!requestedThisSession.compareAndSet(false, true)) return
        val prefs = activity.getSharedPreferences("review_cadence", android.content.Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val firstUse = prefs.getLong("first_success", now)
        if (!prefs.contains("first_success")) prefs.edit().putLong("first_success", now).apply()
        val successes = prefs.getInt("successes", 0) + 1
        prefs.edit().putInt("successes", successes).apply()
        if (successes < 3 || now - firstUse < 3L * 86_400_000 || now - prefs.getLong("last_request", 0) < 90L * 86_400_000) return
        prefs.edit().putLong("last_request", now).apply()
        runCatching {
            val manager = ReviewManagerFactory.create(activity)
            manager.requestReviewFlow().addOnCompleteListener { task ->
                if (!task.isSuccessful) return@addOnCompleteListener
                if (activity.isFinishing || activity.isDestroyed) return@addOnCompleteListener
                val reviewInfo = task.result ?: return@addOnCompleteListener
                runCatching { manager.launchReviewFlow(activity, reviewInfo) }
            }
        }
    }
}
