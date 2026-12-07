package com.restalker.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.restalker.mobile.core.Product
import org.junit.Test
import org.junit.runner.RunWith

/** 1.1.16: not a test of its own - it puts one watched product into the app so that ci/phone.sh can check, from OUTSIDE the app
 *  (nothing of the test kit running), that a tracker app's alert is still heard right after the app has updated itself. */
@RunWith(AndroidJUnit4::class)
class PrepTests {
    @Test fun trackerProduct() {
        val s = RkApp.store()
        s.products().filter { it.asin == "B0TRACK777" }.forEach { s.remove(it.id) }
        s.setSettings { it.copy(crowd = false, watching = true) }
        s.add(Product(id = "trk777", asin = "B0TRACK777", name = "Update Check Collector Booster Box", cap = 50.0, watch = true, buy = false))
        Trackers.reset()
        s.flushLog()
    }
}
