package com.restalker.mobile.web

import android.app.Presentation
import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * 1.1.15 - the pages the app watches and buys on are really DRAWN now (owner, 2026-12-04: "We have already figured out the page
 * detection process with the pc version ... Both devices should basically be seeing the same thing, so unless you have a good
 * reason, they shouldn't be different").
 *
 * What was: the app's browser pages belonged to no window at all. A browser treats such a page as hidden - like a tab in the
 * background: its timers tick once a second at most, nothing is ever painted, and parts of a store page that wait until they are
 * shown (prices, buttons that are filled in when drawn) never arrive. The PC's pages are real, drawn windows - the very same page
 * part read a price there and nothing here (GameStop: "the price is not shown" on every page), and every wait of a checkout ran
 * in one-second steps (a Walmart checkout took 82 s on the phone).
 *
 * What is: a small screen of the app's own that nobody sees (Android's "virtual display" - no permission, nothing is recorded or
 * mirrored, it shows only this app's own pages) with one window on it; the pages live in that window at their full desktop size.
 * To the browser they are shown pages now. Only a corner of 64 x 64 dots is ever painted, so drawing costs next to nothing. When
 * the phone cannot make such a screen, the pages stay as they were until 1.1.14 (never drawn) and the report says so.
 */
object PageHost {
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var pres: Presentation? = null
    private var box: FrameLayout? = null
    private var thread: HandlerThread? = null
    @Volatile var on = false; private set
    @Volatile var why = "not started"; private set
    /** Off: the pages stay undrawn, as until 1.1.14 (a test compares both). */
    @Volatile var allowed = true

    /** Main thread. -> true when the pages have their own (never shown) screen. */
    fun start(ctx: Context): Boolean {
        if (on) return true
        if (!allowed) { why = "switched off"; return false }
        try {
            val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val t = HandlerThread("restalker-pages").also { it.start() }
            val r = ImageReader.newInstance(SIDE, SIDE, PixelFormat.RGBA_8888, 2)
            // (what is painted is thrown away at once - nothing of a page is kept, read or sent anywhere)
            r.setOnImageAvailableListener({ rd -> try { rd.acquireLatestImage()?.close() } catch (e: Throwable) { } }, Handler(t.looper))
            val dpi = ctx.resources.displayMetrics.densityDpi.coerceAtLeast(120)
            val d = dm.createVirtualDisplay("restalker-pages", SIDE, SIDE, dpi, r.surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION)
            val p = Presentation(ctx, d.display)
            p.window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            val f = FrameLayout(p.context)
            f.clipChildren = true
            p.setContentView(f, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            p.setCancelable(false)
            p.show()
            display = d; reader = r; pres = p; box = f; thread = t; on = true; why = ""
        } catch (e: Throwable) {
            why = (e.javaClass.simpleName + ": " + (e.message ?: "")).take(140)
            stop()
        }
        return on
    }

    /** Main thread. The page gets its place in the hidden window, at its full desktop size ([wPx] x [hPx] dots). */
    fun attach(v: View, wPx: Int, hPx: Int): Boolean {
        val b = box ?: return false
        return try {
            (v.parent as? ViewGroup)?.removeView(v)
            b.addView(v, FrameLayout.LayoutParams(wPx, hPx, Gravity.TOP or Gravity.START))
            true
        } catch (e: Throwable) { why = "a page could not be placed: " + (e.message ?: e.javaClass.simpleName).take(100); false }
    }

    fun holds(v: View): Boolean = box != null && v.parent === box

    /** Main thread. */
    fun stop() {
        on = false
        try { box?.removeAllViews() } catch (e: Throwable) { }
        try { pres?.dismiss() } catch (e: Throwable) { }
        try { display?.release() } catch (e: Throwable) { }
        try { reader?.close() } catch (e: Throwable) { }
        try { thread?.quitSafely() } catch (e: Throwable) { }
        box = null; pres = null; display = null; reader = null; thread = null
    }

    fun text(): String = if (on) "The watched pages are drawn (1.1.15: on a small screen of the app's own that is never shown - a page that is not drawn runs slowly and leaves parts out)"
        else "The watched pages are NOT drawn on this phone ($why) - they work as until 1.1.14"

    private const val SIDE = 64
}
