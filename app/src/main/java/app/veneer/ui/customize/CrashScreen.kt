package app.veneer.ui.customize

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.veneer.apps.AppEntry
import app.veneer.data.LauncherState
import app.veneer.system.CrashGuard
import app.veneer.ui.common.NoteText
import app.veneer.ui.common.SettingCard

/**
 * Customize → Last crash: what went wrong the last time Veneer crashed, froze or the island stopped,
 * with a Copy button, so it can be pasted into a message without a computer.
 */
@Composable
fun LastCrashScreen(state: LauncherState, apps: List<AppEntry>, onBack: () -> Unit) {
    val context = LocalContext.current
    var details by remember { mutableStateOf(CrashGuard.lastCrash(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { details = CrashGuard.lastCrash(context) }
    SettingsPage("Last crash", onBack, state, apps, preview = null, section = Section.Crash) {
        val text = details
        if (text == null) {
            item {
                NoteText("No crashes so far. If Veneer ever stops working, freezes, or the island stops after an error, what went wrong shows up here, ready to copy.")
            }
            return@SettingsPage
        }
        item { NoteText("What went wrong the last time. Copy it and paste it into a message to whoever is helping you.") }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = {
                        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Veneer crash", text))
                        Toast.makeText(context, "Crash details copied", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag("copyCrash"),
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Copy")
                }
                OutlinedButton(onClick = {
                    CrashGuard.clear(context)
                    details = null
                }) { Text("Clear") }
            }
        }
        item {
            SettingCard {
                SelectionContainer {
                    Text(
                        text,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(16.dp).testTag("crashText"),
                    )
                }
            }
        }
    }
}
