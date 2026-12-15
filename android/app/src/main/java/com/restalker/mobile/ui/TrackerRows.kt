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

/** Settings, "Trackers on this phone". 1.1.19 (owner, 2026-12-14: "There is no context for what this is or why it is needed ... it
 *  shouldn't say it lists all trackers on the phone"): one line of what it is, EVERY tracker app on this phone with its switch and
 *  its numbers (alerts heard, about a product you watch), and "Add an app" for one Restalker does not know. Only tracker apps are
 *  read; nothing of an alert is kept. */
@Composable
fun TrackerRows() {
    val ctx = LocalContext.current
    val tick by produceState(0L) { while (true) { value = System.currentTimeMillis(); kotlinx.coroutines.delay(1500) } }
    val allowed = remember(tick) { Trackers.allowed(ctx) }
    val apps = remember(tick) { Trackers.apps(ctx) }
    var adding by remember { mutableStateOf(false) }
    Text("Restock alerts from your tracker apps make this phone look at once. Only tracker apps are read.", fontSize = 13.sp, color = Look.Muted, lineHeight = 18.sp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).testTag("trackers"))
    if (!allowed) {
        Row(Modifier.fillMaxWidth().clickable { try { ctx.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { } }
            .padding(horizontal = 16.dp, vertical = 14.dp).heightIn(min = 24.dp).testTag("trackers-allow"), verticalAlignment = Alignment.CenterVertically) {
            Text("Allow (switch Restalker on)", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = Look.Muted)
        }
    } else {
        if (apps.isEmpty()) Text("No tracker app found on this phone.", fontSize = 13.sp, color = Look.Muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("trackers-none"))
        apps.forEach { (pkg, label, on) ->
            val (h, m) = Trackers.counts(pkg)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, fontSize = 15.sp)
                    Text("Heard $h · matched $m", fontSize = 12.sp, color = Look.Muted, modifier = Modifier.testTag("tracker-n-$pkg"))
                }
                Switch(on, { v -> Trackers.choose(pkg, label, v) }, Modifier.testTag("tracker-$pkg"), colors = Look.sw())
            }
        }
        TextButton(onClick = { adding = true }, modifier = Modifier.padding(horizontal = 8.dp).testTag("trackers-add")) { Text("Add an app") }
    }
    if (adding) {
        val more = remember(tick) { Trackers.addable() }
        AlertDialog(onDismissRequest = { adding = false }, modifier = Modifier.testTag("trackers-add-list"),
            title = { Text("Add a tracker app") },
            text = { Column {
                if (more.isEmpty()) Text("Apps appear here after they send a notification.", fontSize = 13.sp, color = Look.Muted)
                more.take(40).forEach { (pkg, label) ->
                    Text(label, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable { Trackers.choose(pkg, label, true); adding = false }.padding(vertical = 10.dp).testTag("trackers-add-$pkg"))
                }
            } },
            confirmButton = { TextButton(onClick = { adding = false }) { Text("Close") } })
    }
}
