package com.restalker.mobile.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.restalker.mobile.Trackers

/** Settings, "Trackers on this phone". 1.1.9 (owner, 2026-11-28: every tracker on by default, "a settings option should be available
 *  to turn each one off"): the user allows Restalker to hear notifications once (Android's own switch); from then on every app's
 *  restock alerts are heard, and each app that has shown a notification has a switch here to turn it off. Only a notification that
 *  reads like a restock alert about a watched product does anything, and nothing of it is kept. */
@Composable
fun TrackerRows() {
    val ctx = LocalContext.current
    val tick by produceState(0L) { while (true) { value = System.currentTimeMillis(); kotlinx.coroutines.delay(1500) } }
    val allowed = remember(tick) { Trackers.allowed(ctx) }
    val apps = remember(tick) { Trackers.apps() }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).testTag("trackers")) {
        Text("When another app on this phone (TrackaLacker, a Discord server ...) alerts for a product you watch, this phone looks at " +
            "that product at once. Nothing of the alert is kept. Each app that sent a restock alert gets a switch here.", fontSize = 13.sp, color = Look.Muted, lineHeight = 18.sp)
    }
    if (!allowed) {
        Row(Modifier.fillMaxWidth().clickable { try { ctx.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { } }
            .padding(horizontal = 16.dp, vertical = 14.dp).heightIn(min = 24.dp).testTag("trackers-allow"), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Allow Restalker to read alerts", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text("Opens Android's \"Notification access\" - switch Restalker on there. That is all: every tracker app is heard from then on", fontSize = 13.sp, color = Look.Muted)
            }
            Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = Look.Muted)
        }
    } else {
        if (apps.isEmpty()) Text("On - every app's restock alerts are heard. No app has sent one yet.",
            fontSize = 13.sp, color = Look.Muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("trackers-none"))
        apps.forEach { (pkg, label, on) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), fontSize = 15.sp)
                Switch(on, { v -> Trackers.choose(pkg, label, v) }, Modifier.testTag("tracker-$pkg"), colors = Look.sw())
            }
        }
        if (Trackers.last.isNotEmpty()) Text("Last alert about a product you watch: ${Trackers.last}",
            fontSize = 12.sp, color = Look.Muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("trackers-count"))
    }
}
