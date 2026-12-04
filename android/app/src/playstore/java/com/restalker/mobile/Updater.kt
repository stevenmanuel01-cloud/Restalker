package com.restalker.mobile

import android.content.Context
import com.restalker.mobile.core.UpdatePlan

/** 1.0.7, the Google Play edition: this app never updates itself - Google Play does (its rule: an app from the store may be updated by
 *  the store alone). This stand-in has the same shape as the GitHub edition's updater (src/github) so the rest of the app is the same
 *  code; it looks for nothing, downloads nothing and installs nothing, and the app holds no permission to. */
object Updater {
    val state: String = ""
    val available: UpdatePlan.Offer? = null
    /** (never set here: there is no update of its own that could fail) */
    @Volatile var failed: String? = null
    val running = false
    fun allowed(@Suppress("UNUSED_PARAMETER") ctx: Context): Boolean = true
    fun mode(@Suppress("UNUSED_PARAMETER") ctx: Context): String = "play"
    fun modeText(@Suppress("UNUSED_PARAMETER") m: String): String = "New versions come from Google Play. When one is there, the app says so on the Watch page - one tap installs it (Google Play does the installing)."
    /** A version from Google Play is the version everyone has: never marked beta. */
    fun beta(@Suppress("UNUSED_PARAMETER") ctx: Context): Boolean = false
    // 1.1.14 (owner, 2026-12-03: "My devices do not automatically update. I have to go into the play store for each one and manually
    // search and update the app"): the app ASKS Google Play whether a newer version is there for this device (Google's own way for
    // apps from the store - "in-app updates"), shows "A new version is ready" on the Watch page, and one tap lets GOOGLE PLAY
    // install it. The app still downloads nothing and installs nothing itself, and holds no permission to.
    /** The version number Google Play has for this device when it is newer than this one, else 0. */
    @Volatile var playReady: Int = 0; private set
    @Volatile private var askedAt = 0L
    @Volatile private var info: com.google.android.play.core.appupdate.AppUpdateInfo? = null
    fun tick(ctx: Context, force: Boolean = false, @Suppress("UNUSED_PARAMETER") explicit: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - askedAt < UpdatePlan.CHECK_EVERY_MS) return
        askedAt = now
        try {
            com.google.android.play.core.appupdate.AppUpdateManagerFactory.create(ctx.applicationContext).appUpdateInfo
                .addOnSuccessListener { i ->
                    val av = i.updateAvailability()
                    val there = av == com.google.android.play.core.install.model.UpdateAvailability.UPDATE_AVAILABLE ||
                        av == com.google.android.play.core.install.model.UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
                    info = if (there) i else null
                    val was = playReady
                    playReady = if (there) i.availableVersionCode() else 0
                    if (playReady != was) { if (playReady > 0) RkApp.store().log("Google Play has a newer version for this device (number $playReady) - the Watch page offers it."); RkApp.changed() }
                }
                .addOnFailureListener { }                    // (no Google Play on this device, or it did not answer: asked again later)
        } catch (e: Throwable) { }
    }
    /** One tap: Google Play's own update screen for this app. false = Google Play could not be asked (its page for the app is opened instead). */
    fun playStart(a: android.app.Activity): Boolean {
        val i = info ?: return false
        return try {
            com.google.android.play.core.appupdate.AppUpdateManagerFactory.create(a.applicationContext).startUpdateFlowForResult(i, a,
                com.google.android.play.core.appupdate.AppUpdateOptions.newBuilder(com.google.android.play.core.install.model.AppUpdateType.IMMEDIATE).build(), 4711)
        } catch (e: Throwable) { false }
    }
}
