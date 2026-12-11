package com.onyx.app.ui.chat

import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.RoutineNote
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.HouseSheet
import com.onyx.app.ui.design.OnyxTextField
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/**
 * **Make This a Routine** (R6; the reference's `RoutineSheet`): its name —
 * prefilled from what was asked — and how often it runs. Making it does two
 * things, as the reference does: a `[redde-notify]` job where it runs on a
 * schedule, and the message in the chat that carries the note asking the
 * agent to keep what it did as a skill.
 */
@Composable
fun RoutineSheet(
    initialName: String,
    onDismiss: () -> Unit,
    onMake: (name: String, often: RoutineNote.Often, hour: Int, minute: Int, weekday: Int) -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val context = LocalContext.current
    var name by remember { mutableStateOf(initialName) }
    var often by remember { mutableStateOf(RoutineNote.Often.ASKED) }
    var hour by remember { mutableIntStateOf(8) }
    var minute by remember { mutableIntStateOf(0) }
    var weekday by remember { mutableIntStateOf(2) } // Monday, as the reference starts its week picker.

    HouseSheet(onDismiss = onDismiss, title = OnyxLocalization["Make This a Routine"]) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(
                    OnyxLocalization["Name"],
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(theme.fill)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    OnyxTextField(value = name, onValueChange = { name = it })
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(
                    OnyxLocalization["Run It"],
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RoutineNote.Often.entries.forEach { choice ->
                        val picked = often == choice
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (picked) theme.accent else theme.fill)
                                .onyxClickable { often = choice }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            BasicText(
                                OnyxLocalization[choice.label],
                                style = TextStyle(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (picked) Color.White else theme.secondaryText,
                                ),
                            )
                        }
                    }
                }
            }
            if (often == RoutineNote.Often.WEEKLY) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat").forEachIndexed { index, label ->
                        val day = index + 1
                        val picked = weekday == day
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (picked) theme.accent else theme.fill)
                                .onyxClickable { weekday = day }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        ) {
                            BasicText(
                                OnyxLocalization[label],
                                style = TextStyle(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (picked) Color.White else theme.secondaryText,
                                ),
                            )
                        }
                    }
                }
            }
            if (often != RoutineNote.Often.ASKED) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(theme.fill)
                        .onyxClickable {
                            TimePickerDialog(
                                context,
                                { _, h, m -> hour = h; minute = m },
                                hour, minute, false,
                            ).show()
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "%02d:%02d".format(hour, minute),
                        style = TextStyle(fontSize = 15.sp, color = theme.primaryText),
                    )
                }
            }
            BasicText(
                OnyxLocalization["Make It"],
                style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.accent),
                modifier = Modifier.onyxClickable {
                    if (name.isNotBlank()) onMake(name.trim(), often, hour, minute, weekday)
                },
            )
        }
    }
}
