package com.ruttilat.studio.ui.more

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.advice.AdviceStore
import com.ruttilat.studio.data.AppPreferences
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.khatma.KhatmaStore
import com.ruttilat.studio.data.mushaf.MushafEdition
import com.ruttilat.studio.data.mushaf.MushafStore
import com.ruttilat.studio.data.mushaf.VerseMap
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.told
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.data.numerals
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.ListeningPlaylistStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Saves everything a person made to one file, and brings it back without removing what is already here. */
@Composable
internal fun BackupSheet(vm: RuttilatViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by rememberSaveable { mutableStateOf<String?>(null) }
    fun work(block: suspend () -> String) {
        if (busy) return
        busy = true
        result = null
        scope.launch {
            result = try { block() } catch (cancel: CancellationException) { throw cancel }
                catch (error: Exception) { error.told() ?: say(R.string.file_cannot_reached_choose_another_place) }
                finally { busy = false }
        }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let { work { saveBackup(context, vm, it) } } }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { work { restoreBackup(context, vm, it) } } }
    RuttilatSheet(onDismiss, title = say(R.string.backup), scrolls = true) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 28.dp).testTag("backup-sheet"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(say(R.string.backup_about), style = MaterialTheme.typography.bodyLarge)
            Text(say(R.string.backup_excludes), style = MaterialTheme.typography.bodySmall, color = Muted)
            AnimatedVisibility(busy) { WorkingLine(say(R.string.working)) }
            result?.let { Text(it, Modifier.testTag("backup-result").semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmall) }
            Button({ saver.launch("ruttilat-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.json") }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("save-backup"), enabled = !busy) { Text(say(R.string.save_backup)) }
            OutlinedButton({ opener.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("restore-backup"), enabled = !busy) { Text(say(R.string.restore_from_file)) }
        }
    }
}

internal suspend fun currentBackup(context: android.content.Context, vm: RuttilatViewModel): RuttilatBackup = withContext(Dispatchers.IO) {
    val preferences = AppPreferences(context)
    val mushaf = MushafStore.from(context).state.value
    RuttilatBackup(System.currentTimeMillis(), preferences.projects(), KhatmaStore.from(context).state.value, mushaf.bookmarks, mushaf.lastPage?.let { VerseMap.page(it, mushaf.edition, MushafEdition.madinah(mushaf.riwayah)) }, mushaf.chosen,
        ListeningPlaylistStore(context).load(), preferences.favoriteReciters(), preferences.defaultSettings(),
        vm.televisionLibrary?.saved().orEmpty(), preferences.televisionPlaces(), preferences.televisionBackground().portable.takeIf { preferences.hasTelevisionBackground() }, preferences.televisionLabels().takeIf { preferences.hasTelevisionLabels() }, preferences.ownLooks(),
        AdviceStore.from(context).state.value.own, preferences.sourceOrder())
}

private suspend fun saveBackup(context: android.content.Context, vm: RuttilatViewModel, uri: Uri): String {
    val backup = currentBackup(context, vm)
    withContext(Dispatchers.IO) {
        val bytes = backup.encode().toByteArray(Charsets.UTF_8)
        (context.contentResolver.openOutputStream(uri, "wt") ?: throw ToldIOException(say(R.string.file_could_not_created_there))).use { it.write(bytes) }
        // The file is read back, so "saved" is said only about a copy that opens.
        val written = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        if (written == null || !written.contentEquals(bytes)) throw ToldIOException(say(R.string.backup_not_written_full_choose_another))
    }
    return say(R.string.backup_saved, contents(backup.projects.size, backup.bookmarks.size, backup.playlists.size, backup.khatma.active != null, backup.television.size, backup.defaults?.activeOverrides?.isNotEmpty() == true, backup.looks.size, backup.advice.size))
}

private suspend fun restoreBackup(context: android.content.Context, vm: RuttilatViewModel, uri: Uri): String {
    val backup = withContext(Dispatchers.IO) {
        val bytes = (context.contentResolver.openInputStream(uri) ?: throw ToldIOException(say(R.string.file_cannot_opened))).use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > RuttilatBackup.LIMIT) throw ToldIOException(say(R.string.file_too_large_ruttilat_backup))
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        RuttilatBackup.decode(bytes.toString(Charsets.UTF_8))
    }
    return restore(context, vm, backup)
}

internal suspend fun restore(context: android.content.Context, vm: RuttilatViewModel, backup: RuttilatBackup): String {
    val preferences = AppPreferences(context)
    val mushaf = MushafStore.from(context)
    val khatma = KhatmaStore.from(context)
    val hadKhatma = khatma.state.value.active != null
    val before = mushaf.state.value.bookmarks.size
    val projects = withContext(Dispatchers.IO) { preferences.restoreProjects(backup.projects) }
    mushaf.restore(backup.bookmarks, backup.lastPage, backup.riwayah)
    khatma.restore(backup.khatma)
    khatma.setPrint(mushaf.state.value.edition)
    val playlists = vm.listening.restorePlaylists(backup.playlists)
    vm.listening.restoreFavorites(backup.favorites)
    if (preferences.sourceOrder().isUsual && !backup.sources.isUsual) vm.listening.arrangeSources(backup.sources)
    // Settings changed on this device stay. Those of the file are taken where nothing was changed yet.
    val settings = backup.defaults?.takeIf { it.activeOverrides.isNotEmpty() && vm.defaultSettings.activeOverrides.isEmpty() }?.also(vm::setDefaultSettings)
    val cycles = vm.televisionLibrary?.restore(backup.television) ?: 0
    vm.restoreTelevisionPlaces(backup.televisionPlaces, backup.television.mapTo(hashSetOf()) { it.id })
    backup.televisionLabels?.takeIf { !preferences.hasTelevisionLabels() }?.let(vm::chooseTelevisionLabels)
    backup.televisionBackground?.takeIf { !preferences.hasTelevisionBackground() }?.let(vm::chooseTelevisionBackground)
    val looks = vm.restoreLooks(backup.looks)
    val advices = AdviceStore.from(context).let { store -> val had = store.state.value.own.size; store.restore(backup.advice); store.state.value.own.size - had }
    vm.refreshProjects()
    val added = contents(projects, mushaf.state.value.bookmarks.size - before, playlists, !hadKhatma && backup.khatma.active != null, cycles, settings != null, looks, advices)
    return if (added == NOTHING) say(R.string.already_have_everything_backup) else say(R.string.restored, added)
}

private val NOTHING get() = say(R.string.nothing_yet)
private fun contents(projects: Int, bookmarks: Int, playlists: Int, khatma: Boolean, cycles: Int, settings: Boolean, looks: Int, advices: Int): String = listOfNotNull(
    say(R.string.projects, projects).takeIf { projects > 0 }, say(R.string.khatma_in_backup).takeIf { khatma }, say(R.string.bookmarks_more, bookmarks).takeIf { bookmarks > 0 }, say(R.string.lists_more, playlists).takeIf { playlists > 0 },
    say(R.string.television_cycles_more, cycles).takeIf { cycles > 0 }, say(R.string.project_settings).takeIf { settings }, say(R.string.looks_in_backup, looks).takeIf { looks > 0 }, say(R.string.advice_in_backup, advices).takeIf { advices > 0 },
).joinToString(say(R.string.list_separator)).ifEmpty { NOTHING }.numerals()
