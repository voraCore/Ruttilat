package com.ruttilat.studio.ui.shell

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.ProgressRing
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.studio.editors.PhoneExport
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.text
import com.ruttilat.studio.ui.studio.Steps

/** The project of a program on this phone is made. What is done next is one touch where the program allows it, and is written out where it does not. */
@Composable
private fun PhoneProjectReady(vm: RuttilatViewModel, program: PhoneExport) {
    val context = LocalContext.current
    val name = say(program.label)
    val made = vm.handedOver
    val home = remember(program) { context.packageManager.getLaunchIntentForPackage(program.packageName) }
    val close = { vm.soundExported = false }
    fun go(intent: Intent) { close(); runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { vm.message = say(R.string.no_app_can_receive_file) } }
    AlertDialog(close, modifier = Modifier.testTag("phone-project-ready"), icon = { Icon(Icons.Outlined.TaskAlt, null, Modifier.size(40.dp), tint = Accent) }, title = { Text(say(R.string.project_of_ready, name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                made?.folder?.let { Text(say(R.string.saved_in_folder, "\u2066$it\u2069")) }
                Steps(program, name)
            }
        },
        confirmButton = {
            when {
                home == null -> Button({ go(Intent(Intent.ACTION_VIEW, program.page.toUri())) }, Modifier.testTag("program-page")) { Text(say(R.string.page_of_program, name)) }
                program.opensFiles && made?.file != null -> Button({ go(Intent(Intent.ACTION_VIEW).setDataAndType(made.file, made.mime).setPackage(program.packageName).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }, Modifier.testTag("open-in-program")) { Text(say(R.string.open_in_program, name)) }
                else -> Button({ go(home) }, Modifier.testTag("open-program")) { Text(say(R.string.open_program, name)) }
            }
        }, dismissButton = { TextButton(close) { Text(say(R.string.done)) } })
}

/** Waiting, failure and success of studio work. Each one reports what really happened to the file. */
@Composable
internal fun StudioDialogs(vm: RuttilatViewModel) {
    if (vm.projectOpening) AlertDialog(onDismissRequest = {}, title = { Text(say(R.string.preparing_project)) },
        text = { WorkingLine(say(R.string.preparing_text_surah_checking_files)) }, confirmButton = {})
    vm.projectOpenError?.let { error ->
        AlertDialog({ vm.projectOpenError = null }, icon = { Icon(Icons.Outlined.ErrorOutline, null) }, title = { Text(say(R.string.project_could_not_opened)) }, text = { Text(error) },
            confirmButton = { TextButton({ vm.projectOpenError = null }) { Text(say(R.string.understood)) } })
    }
    vm.message?.let { text ->
        AlertDialog({ vm.message = null }, title = { Text(say(R.string.note)) }, text = { Text(text) }, confirmButton = { TextButton({ vm.message = null }) { Text(say(R.string.understood)) } })
    }
    vm.exportProgress?.let { progress ->
        AlertDialog(onDismissRequest = {}, modifier = Modifier.testTag("export-progress"), title = { Text(say(if (vm.soundExport != null) R.string.making_sound_files else if (vm.exportsPicture) R.string.making_picture else R.string.making_video)) }, text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (progress <= 0) CircularProgressIndicator(Modifier.size(96.dp), strokeWidth = 8.dp)
                else ProgressRing(progress / 100f, Modifier.size(112.dp), track = MaterialTheme.colorScheme.surfaceVariant, color = Accent) { Text(say(R.string.percent, numeral(progress)), style = MaterialTheme.typography.headlineMedium) }
                Text(if (progress <= 0) say(if (vm.soundExport == null) R.string.preparing_scenes_sound else R.string.preparing_sound) else say(R.string.can_leave_app_progress_shows_notifications), textAlign = TextAlign.Center, color = Muted)
            }
        }, confirmButton = { TextButton(vm::cancelExport) { Text(say(R.string.cancel_export)) } })
    }
    vm.exportError?.let { text ->
        AlertDialog({ vm.exportError = null }, icon = { Icon(Icons.Outlined.ErrorOutline, null) }, title = { Text(say(R.string.export_did_not_finish)) }, text = { Text(text) },
            confirmButton = { TextButton({ vm.exportError = null; vm.soundExport?.let(vm::exportSound) ?: vm.exportAgain() }) { Text(say(R.string.try_again)) } }, dismissButton = { TextButton({ vm.exportError = null }) { Text(say(R.string.close)) } })
    }
    if (vm.soundExported) {
        val context = LocalContext.current
        val made = vm.soundExport
        val phone = made?.program as? PhoneExport
        if (phone != null) PhoneProjectReady(vm, phone) else AlertDialog({ vm.soundExported = false }, modifier = Modifier.testTag("sound-exported"), icon = { Icon(Icons.Outlined.TaskAlt, null, Modifier.size(40.dp), tint = Accent) }, title = { Text(say(R.string.sound_files_ready)) },
            text = { Text(say(R.string.sound_files_begin_with_guide)) },
            confirmButton = {
                if (made != null && !made.folder) Button({
                    vm.soundExported = false
                    runCatching {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, made.destination).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), say(R.string.share)))
                    }.onFailure { vm.message = say(R.string.no_app_can_receive_file) }
                }) { Text(say(R.string.share)) } else TextButton({ vm.soundExported = false }) { Text(say(R.string.done)) }
            }, dismissButton = if (made?.folder == false) { { TextButton({ vm.soundExported = false }) { Text(say(R.string.done)) } } } else null)
    }
    vm.exportedUri?.let { uri ->
        val context = LocalContext.current
        val picture = vm.exportsPicture
        AlertDialog({ vm.exportedUri = null }, modifier = Modifier.testTag("export-ready"), icon = { Icon(Icons.Outlined.TaskAlt, null, Modifier.size(40.dp), tint = Accent) },
            title = { Text(say(if (picture) R.string.picture_ready else R.string.video_ready)) },
            text = { Text(say(when { Build.VERSION.SDK_INT < 29 -> R.string.saved_in_the_place_you_chose; picture -> R.string.picture_saved_folder; else -> R.string.mp4_file_saved_movies_folder_device })) },
            confirmButton = {
                Button({
                    runCatching {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(if (picture) "image/png" else "video/mp4").putExtra(Intent.EXTRA_STREAM, uri).apply {
                            if (!picture) putExtra(Intent.EXTRA_TEXT, say(R.string.quran_recitation_quran_com_quran_foundation))
                        }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), say(if (picture) R.string.share else R.string.share_video)))
                    }.onFailure { vm.message = say(R.string.no_app_can_receive_video_saved) }
                }) { Text(say(if (picture) R.string.share else R.string.share_video)) }
            }, dismissButton = { TextButton({ vm.exportedUri = null }) { Text(say(R.string.done)) } })
    }
}
