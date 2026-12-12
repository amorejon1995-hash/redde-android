package com.onyx.app.ui.briefings

import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.serve.CronJob
import com.onyx.app.data.model.serve.RoutineWhen
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.HouseSheet
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.OnyxTextField
import com.onyx.app.ui.design.OnyxToggleRow
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/**
 * **When a job runs, picked** (the reference's `WhenPicker`, as the app's own
 * schedule editor draws it): how often, at what time, on which days — or every few
 * hours. A schedule it can't read is kept as it stands, said so on its face.
 */
@Composable
fun WhenEditor(
    when_: RoutineWhen,
    custom: String?,
    onChange: (RoutineWhen) -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = LocalOnyxTheme.current
    val context = LocalContext.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RoutineWhen.Repeat.entries.filter { it != RoutineWhen.Repeat.ONCE }.forEach { repeat ->
                val picked = when_.repeats == repeat
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (picked) theme.accent else theme.fill)
                        .onyxClickable { onChange(when_.copy(repeats = repeat)) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    BasicText(
                        repeat.title,
                        style = TextStyle(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (picked) androidx.compose.ui.graphics.Color.White else theme.secondaryText,
                        ),
                    )
                }
            }
        }
        if (custom != null) {
            BasicText(
                OnyxLocalization["Kept as it stands — Redde can't read this schedule."],
                style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText),
            )
        } else if (when_.repeats == RoutineWhen.Repeat.HOURS) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BasicText(
                    OnyxLocalization["Every"],
                    style = TextStyle(fontSize = 15.sp, color = theme.textColor),
                )
                StepperButton("−", when_.everyHours > 1) { onChange(when_.copy(everyHours = when_.everyHours - 1)) }
                BasicText(
                    "${when_.everyHours}h",
                    style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.textColor),
                )
                StepperButton("+", when_.everyHours < 12) { onChange(when_.copy(everyHours = when_.everyHours + 1)) }
            }
        } else {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(theme.fill)
                    .onyxClickable {
                        TimePickerDialog(
                            context,
                            { _, hour, minute -> onChange(when_.copy(hour = hour, minute = minute)) },
                            when_.hour, when_.minute, false,
                        ).show()
                    }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OnyxIcon(Symbols.Clock, tint = theme.secondaryText, size = 15.dp)
                BasicText(
                    clockText(
                        java.time.LocalDate.now()
                            .atTime(when_.hour, when_.minute)
                            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                    ),
                    style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = theme.textColor),
                )
            }
            if (when_.repeats == RoutineWhen.Repeat.WEEKLY) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("S", "M", "T", "W", "T", "F", "S").forEachIndexed { day, letter ->
                        val picked = when_.days.contains(day)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (picked) theme.accent else theme.fill)
                                .onyxClickable {
                                    val days = if (picked) when_.days - day else when_.days + day
                                    if (days.isNotEmpty()) onChange(when_.copy(days = days))
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        ) {
                            BasicText(
                                letter,
                                style = TextStyle(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (picked) androidx.compose.ui.graphics.Color.White else theme.secondaryText,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepperButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(theme.fill)
            .onyxClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = theme.textColor))
    }
}

/** Change Time…: when the briefing's job runs, and nothing else about it. */
@Composable
fun JobTimeSheet(
    job: CronJob,
    onDismiss: () -> Unit,
    onSave: (RoutineWhen) -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val parsed = remember(job.id) {
        RoutineWhen.parse(job.scheduleExpr.ifEmpty { job.schedule })
            ?.let { com.onyx.app.data.model.CronTime.localWhen(job, it) }
    }
    var when_ by remember(job.id) { mutableStateOf(parsed ?: RoutineWhen()) }
    val custom = if (parsed == null) job.scheduleExpr.ifEmpty { job.schedule } else null
    HouseSheet(onDismiss = onDismiss, title = job.title) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            WhenEditor(when_ = when_, custom = custom, onChange = { when_ = it })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(theme.accent)
                        .onyxClickable { onSave(when_) }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    BasicText(
                        OnyxLocalization["Save"],
                        style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = androidx.compose.ui.graphics.Color.White),
                    )
                }
            }
        }
    }
}

/**
 * **A job, edited whole** (`JobEditSheet`): its time, what it is asked (where the
 * job is the person's own to word), whether it runs, and its end. Save sends each
 * only if it changed.
 */
@Composable
fun JobEditSheet(
    job: CronJob,
    asksEditable: Boolean,
    isPaused: Boolean,
    editsOf: (RoutineWhen, String?, String, Boolean) -> BriefingsViewModel.JobEdits,
    onDismiss: () -> Unit,
    onSave: (BriefingsViewModel.JobEdits) -> Unit,
    onDelete: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val parsed = remember(job.id) {
        RoutineWhen.parse(job.scheduleExpr.ifEmpty { job.schedule })
            ?.let { com.onyx.app.data.model.CronTime.localWhen(job, it) }
    }
    var when_ by remember(job.id) { mutableStateOf(parsed ?: RoutineWhen()) }
    val custom = if (parsed == null) job.scheduleExpr.ifEmpty { job.schedule } else null
    var prompt by remember(job.id) { mutableStateOf(job.prompt) }
    var paused by remember(job.id) { mutableStateOf(isPaused) }
    var confirmingDelete by remember(job.id) { mutableStateOf(false) }
    val edits = editsOf(when_, custom, prompt, paused)
    val changed = edits.schedule != null || edits.prompt != null || edits.paused != null

    HouseSheet(onDismiss = onDismiss, title = job.title) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            WhenEditor(when_ = when_, custom = custom, onChange = { when_ = it })
            if (asksEditable) {
                OnyxTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    placeholder = OnyxLocalization["What it is asked to do"],
                    singleLine = false,
                    maxLines = 6,
                )
            }
            OnyxToggleRow(
                label = OnyxLocalization["Paused"],
                checked = paused,
                onCheckedChange = { paused = it },
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (confirmingDelete) {
                    BasicText(
                        OnyxLocalization["Delete this job?"],
                        style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.warning),
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(theme.warning)
                            .onyxClickable(onClick = onDelete)
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    ) {
                        BasicText(
                            OnyxLocalization["Delete"],
                            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = androidx.compose.ui.graphics.Color.White),
                        )
                    }
                } else {
                    BasicText(
                        OnyxLocalization["Delete Job"],
                        style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = theme.warning),
                        modifier = Modifier
                            .onyxClickable { confirmingDelete = true }
                            .padding(vertical = 6.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (changed) theme.accent else theme.fill)
                            .onyxClickable(enabled = changed) { onSave(edits) }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                    ) {
                        BasicText(
                            OnyxLocalization["Save"],
                            style = TextStyle(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (changed) androidx.compose.ui.graphics.Color.White else theme.tertiaryText,
                            ),
                        )
                    }
                }
            }
        }
    }
}
