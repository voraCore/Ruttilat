package com.ruttilat.studio.ui.studio

import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.FilterStrip
import com.ruttilat.studio.design.FilterWord
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.overMargin
import com.ruttilat.studio.design.rememberListOrder
import com.ruttilat.studio.design.ListOrderChoice
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.ordered
import com.ruttilat.studio.data.ListOrder
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material3.*
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.OwnPlace
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.HeroSurface
import com.ruttilat.studio.design.LocalReducedMotion
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.ScreenTitle
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.data.numerals
import com.ruttilat.studio.design.depthTransition
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.files.DeviceFilesScreen
import com.ruttilat.studio.ui.listening.action
import com.ruttilat.studio.ui.listening.text
import com.ruttilat.studio.ui.own.OwnContentDoor
import com.ruttilat.studio.ui.own.OwnContentPage
import com.ruttilat.studio.ui.more.AboutRuttilatIcon

@Composable
internal fun StudioHome(vm: RuttilatViewModel, repo: QuranRepository?, onCreate: () -> Unit) {
    var downloads by rememberSaveable { mutableStateOf(false) }
    var own by rememberSaveable { mutableStateOf(false) }
    val reduced = LocalReducedMotion.current
    BackHandler(downloads) { downloads = false }
    BackHandler(own) { own = false }
    AnimatedContent(if (repo == null) 0 else if (downloads) 1 else if (own) 2 else 0, Modifier.fillMaxSize(), transitionSpec = { depthTransition(targetState != 0, reduced) }, label = "studio") { shown ->
        if (shown == 1 && repo != null) DeviceFilesScreen(vm, repo, onBack = { downloads = false })
        else if (shown == 2) OwnContentPage(vm, OwnPlace.STUDIO, onBack = { own = false })
        else ProjectShelf(vm, repo, onCreate, onOwn = { own = true }) { downloads = true }
    }
}

@Composable
private fun ProjectShelf(vm: RuttilatViewModel, repo: QuranRepository?, onCreate: () -> Unit, onOwn: () -> Unit, onDownloads: () -> Unit) {
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val grid = rememberLazyGridState()
    val projects = vm.projects
    var order by rememberListOrder("projects", ListOrder.projects)
    var narration by rememberSaveable { mutableStateOf<Riwayah?>(null) }
    val narrations = remember(projects) { Riwayah.entries.filter { one -> projects.any { it.riwayah == one } } }
    val narrowed = narration?.takeIf { it in narrations && narrations.size > 1 }
    val matches = remember(projects, query, repo, order, narrowed) { projects.filter { (narrowed == null || it.riwayah == narrowed) && it.matches(query, repo) }.ordered(order) }
    fun closeSearch() { searching = false; query = "" }
    BackHandler(searching) { closeSearch() }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importProjectFromUri) }
    Column(Modifier.fillMaxSize().testTag("studio-home")) {
        ScreenTitle(say(R.string.studio)) {
            if (searching || projects.isNotEmpty()) IconButton({ if (searching) closeSearch() else searching = true }) {
                Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, if (searching) say(R.string.close_search) else say(R.string.search_my_projects))
            }
            IconButton({ importer.launch(arrayOf("application/json", "text/*")) }, enabled = repo != null) { Icon(Icons.Outlined.FileOpen, say(R.string.import_project)) }
            IconButton(onDownloads, Modifier.testTag("get-recordings"), enabled = repo != null) { Icon(Icons.Outlined.DownloadForOffline, say(R.string.manage_downloads)) }
        }
        AnimatedVisibility(searching) { SearchField(query, { query = it }, say(R.string.project_surah_or_number), Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("project-search"), opened = true) }
        if (repo == null) {
            val error = vm.startupError
            if (error == null) Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                AboutRuttilatIcon()
                Text(say(R.string.preparing_list_surahs), Modifier.padding(top = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium)
            }
            else StateNotice(error, detail = say(R.string.studio_needs_connection_first_time_mushaf), icon = if (vm.online) Icons.Outlined.CloudOff else Icons.Outlined.WifiOff,
                action = say(R.string.try_again), onAction = { vm.refreshConnection(); vm.loadQuran() })
            return@Column
        }
        LazyVerticalGrid(GridCells.Adaptive(152.dp), Modifier.fillMaxSize().testTag("project-grid"), grid, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!searching) item("create", span = { GridItemSpan(maxLineSpan) }) { CreateBanner(compact = projects.isNotEmpty(), onCreate) }
            if (!searching) item("own", span = { GridItemSpan(maxLineSpan) }) { RowGroup(Modifier.overMargin()) { OwnContentDoor(vm, OwnPlace.STUDIO, onOpen = onOwn) } }
            if (projects.size > 1) item("order", span = { GridItemSpan(maxLineSpan) }) {
                FilterStrip(Modifier.overMargin()) {
                    ListOrderChoice("projects", ListOrder.projects, order, { order = it })
                    if (narrations.size > 1) narrations.forEach { one -> FilterWord(one.shortLabel, narrowed == one, { narration = one.takeIf { narrowed != one } }, Modifier.testTag("projects-${one.storageValue}")) }
                }
            }
            if (!searching && vm.unreadProjects > 0) item("unread", span = { GridItemSpan(maxLineSpan) }) {
                Text(say(R.string.projects_not_read, numeral(vm.unreadProjects)), Modifier.testTag("projects-unread"), style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            if (searching && matches.isEmpty()) item("none", span = { GridItemSpan(maxLineSpan) }) {
                StateNotice(say(R.string.no_matching_projects), action = say(R.string.show_all_projects), onAction = ::closeSearch)
            }
            items(matches, key = { it.id }) { project -> ProjectTile(project, onOpen = { vm.openProject(project) }, onRename = { renaming = project.id }, onCopy = { vm.duplicateProject(project.id) }, onDelete = { deleting = project.id }) }
        }
    }
    projects.firstOrNull { it.id == renaming }?.let { project ->
        var title by rememberSaveable(project.id) { mutableStateOf(project.title) }
        val ready = title.isNotBlank() && title.length <= 120
        fun rename() { if (ready) { vm.renameProject(project.id, title); renaming = null } }
        AlertDialog({ renaming = null }, title = { Text(say(R.string.project_name)) },
            text = { OutlinedTextField(title, { title = it.take(120) }, Modifier.fillMaxWidth().testTag("project-name"), singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { rename() })) },
            confirmButton = { TextButton({ rename() }, Modifier.testTag("save-project-name"), enabled = ready) { Text(say(R.string.save)) } }, dismissButton = { TextButton({ renaming = null }) { Text(say(R.string.cancel)) } })
    }
    deleting?.let { id ->
        AlertDialog({ deleting = null }, title = { Text(say(R.string.delete_project)) },
            text = { Text(say(R.string.will_deleted_from_device_exported_videos, projects.firstOrNull { it.id == id }?.title.orEmpty())) },
            confirmButton = { TextButton({ vm.deleteProject(id); deleting = null }) { Text(say(R.string.delete), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ deleting = null }) { Text(say(R.string.cancel)) } })
    }
}

@Composable
private fun CreateBanner(compact: Boolean, onCreate: () -> Unit) {
    HeroSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(say(R.string.studio_line), style = MaterialTheme.typography.headlineMedium)
            if (!compact) Text(say(R.string.studio_about), style = MaterialTheme.typography.bodyMedium, color = palette.onHeroMuted)
            Button(onCreate, Modifier.heightIn(min = 52.dp).testTag("create-project"), colors = ButtonDefaults.buttonColors(palette.heroGold, Color(0xFF2A1D04))) {
                Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.new_video))
            }
        }
    }
}

@Composable
private fun ProjectTile(project: StudioProject, onOpen: () -> Unit, onRename: () -> Unit, onCopy: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        ProjectCover(project, Modifier.fillMaxWidth().height(200.dp), onOpen)
        Box(Modifier.align(Alignment.TopEnd)) {
            IconButton({ menu = true }) { Icon(Icons.Outlined.MoreVert, say(R.string.options_for, project.title), tint = Color.White) }
            DropdownMenu(menu, { menu = false }) {
                Text(say(R.string.changed, DateUtils.getRelativeTimeSpanString(project.updatedAt).toString().numerals()), Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = Muted)
                DropdownMenuItem({ Text(say(R.string.open)) }, { menu = false; onOpen() }, leadingIcon = { Icon(Icons.Outlined.Edit, null) })
                DropdownMenuItem({ Text(say(R.string.rename)) }, { menu = false; onRename() }, Modifier.testTag("rename-project"), leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) })
                DropdownMenuItem({ Text(say(R.string.make_copy_player)) }, { menu = false; onCopy() }, Modifier.testTag("copy-project"), leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) })
                DropdownMenuItem({ Text(say(R.string.delete), color = MaterialTheme.colorScheme.error) }, { menu = false; onDelete() }, leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) })
            }
        }
    }
}
