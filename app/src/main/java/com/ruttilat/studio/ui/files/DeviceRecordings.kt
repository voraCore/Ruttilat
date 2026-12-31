package com.ruttilat.studio.ui.files

import android.os.StatFs
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.ruttilat.studio.data.DeviceRecordingChanges
import com.ruttilat.studio.data.QuranPageAudioRepository
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.DeviceRecordingLibrary
import com.ruttilat.studio.ui.listening.DeviceRecordingOrigin
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.deviceRecordingLibrary
import com.ruttilat.studio.ui.listening.listeningIdentity
import com.ruttilat.studio.ui.listening.withDownloadedReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class DeviceRecordingState(val library: DeviceRecordingLibrary?, val failed: Boolean, val free: Long, val retry: () -> Unit) {
    /** Every stored byte counted once, under whoever keeps it. */
    fun storage(vm: RuttilatViewModel): Map<DeviceRecordingOrigin, Long> {
        val pages = library?.pages.orEmpty().distinctBy { it.key }
        return mapOf(
            DeviceRecordingOrigin.PLAYER to vm.listening.downloads.inventory.values.flatMap { it.entries }.associate { it.key to it.value }.values.sum(),
            DeviceRecordingOrigin.STUDIO to pages.filter { it.projectOwned }.sumOf { it.bytes },
            DeviceRecordingOrigin.TELEVISION to pages.filter { !it.projectOwned }.sumOf { it.bytes } + vm.televisionLibraryState.cycles.sumOf { it.sourceBytes },
            DeviceRecordingOrigin.CHAPTER_PACK to vm.offlinePackages.sumOf { it.bytes },
        ).filterValues { it > 0 }
    }
}

/** What the stores hold, read again whenever one of them says it changed. */
@Composable
internal fun rememberDeviceRecordings(vm: RuttilatViewModel): DeviceRecordingState {
    val context = LocalContext.current.applicationContext
    val listening = vm.listening
    val pages = remember(context) { QuranPageAudioRepository(context) }
    val revision by DeviceRecordingChanges.revision.collectAsState()
    val projects = vm.projects
    val cycles = vm.televisionLibraryState.cycles
    val surahs = vm.repository?.surahs.orEmpty()
    var library by remember { mutableStateOf<DeviceRecordingLibrary?>(null) }
    var free by remember { mutableLongStateOf(-1L) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(context, revision, projects, cycles, surahs, vm.offlinePackages, retry) {
        failed = false
        try {
            library = deviceRecordingLibrary(context, projects, cycles, surahs.associate { it.id to it.publishedName }, pages)
            free = withContext(Dispatchers.IO) { runCatching { StatFs(context.filesDir.path).availableBytes }.getOrDefault(-1L) }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { failed = true }
    }
    val directory = (listening.catalog as? ListeningLoad.Ready)?.value?.readers.orEmpty()
    val editions = listening.readerEditions
    val native = vm.studioReciters
    val resolved = remember(library, directory, editions, native) {
        val readers = native.map { it.listeningIdentity() } + directory + editions.values.flatMap { (it as? ListeningLoad.Ready)?.value.orEmpty() }
        val byId = readers.associateBy { it.key }
        library?.let { source ->
            source.copy(lists = source.lists.map { group ->
                group.copy(items = group.items.map { recording ->
                    val id = recording.track.id
                    recording.copy(track = recording.track.withDownloadedReader(byId["${id.sourceId}:${id.readerId}"]))
                })
            })
        }
    }
    return DeviceRecordingState(resolved, failed, free) { retry++ }
}
