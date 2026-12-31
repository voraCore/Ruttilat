package com.ruttilat.studio.ui.shell

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewTimeline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatSheet

/** What each place is for, once, after the narration is chosen. The studio leads, as it is what the app is made for. */
@Composable
internal fun FirstLook(onStart: () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing).testTag("first-look"), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).widthIn(max = 720.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            Text(say(R.string.in_ruttilat), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
            Line(Place.STUDIO.icon, say(R.string.studio), say(R.string.first_studio))
            Line(Place.MUSHAF.icon, say(R.string.mushaf), say(R.string.first_mushaf))
            Line(Place.PLAYER.icon, say(R.string.player), say(R.string.first_player))
            Line(Place.TODAY.icon, say(R.string.khatma), say(R.string.first_khatma))
            Line(Place.MORE.icon, say(R.string.more), say(R.string.first_downloads))
        }
        Button(onStart, Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(16.dp).heightIn(min = 56.dp).testTag("first-look-start")) { Text(say(R.string.start_now)) }
    }
}

@Composable
private fun Line(icon: ImageVector, title: String?, detail: String) = Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = if (title == null) Alignment.CenterVertically else Alignment.Top) {
    IconSeat(icon)
    Column(Modifier.weight(1f)) {
        if (title != null) Text(title, style = MaterialTheme.typography.titleLarge)
        Text(detail, style = MaterialTheme.typography.bodyLarge, color = if (title == null) MaterialTheme.colorScheme.onSurface else Muted)
    }
}

/** The way through the studio, shown over the first project that is opened on this device. */
@Composable
internal fun StudioFirstLook(wanted: Boolean) {
    val context = LocalContext.current
    val store = context.getSharedPreferences("ruttilat.introductions.v1", Context.MODE_PRIVATE)
    var shown by rememberSaveable { mutableStateOf(wanted && !store.getBoolean("studio", false)) }
    if (!shown) return
    fun close() { store.edit().putBoolean("studio", true).apply(); shown = false }
    RuttilatSheet(::close, Modifier.testTag("studio-first-look"), title = say(R.string.how_studio_works), scrolls = true) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Line(Icons.Outlined.PlayArrow, null, say(R.string.studio_step_preview))
            Line(Icons.Outlined.Tune, null, say(R.string.studio_step_tools))
            Line(Icons.Outlined.ViewTimeline, null, say(R.string.studio_step_frame))
            Line(Icons.Outlined.FileUpload, null, say(R.string.studio_step_export))
            Button(::close, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("studio-first-look-close")) { Text(say(R.string.understood)) }
        }
    }
}
