package com.ruttilat.studio.ui.studio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaMetadataRetriever
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.ruttilat.studio.R
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.requireTold
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.told
import com.ruttilat.studio.studio.BackgroundGeometry
import com.ruttilat.studio.studio.SceneRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The same crop and Media3 effects used by the exporter, in physical source coordinates. */
@OptIn(UnstableApi::class)
@Composable
fun BackgroundPreview(project:StudioProject,time:Long,playing:Boolean,modifier:Modifier=Modifier, muteForPausedRecitation: Boolean = false) {
    val context=LocalContext.current
    var error by remember(project.backgroundImageUri,project.backgroundVideoUri){mutableStateOf<String?>(null)}
    Box(modifier.background(Color(project.background.toInt()))) {
        val uri=project.backgroundVideoUri
        if(uri!=null) {
            val b=project.backgroundSettings
            val geometry=b.copy(videoStartMs=0,videoEndMs=null,videoMuted=true,videoVolume=1f,videoLoop=true)
            val player=remember(uri){ExoPlayer.Builder(context).build().apply {
                repeatMode=if(b.videoLoop)Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                volume=if(b.videoMuted || muteForPausedRecitation)0f else b.videoVolume
                setVideoEffects(BackgroundGeometry.videoEffects(project.copy(exportResolution=project.previewResolution)))
            }}
            val lifecycle=LocalLifecycleOwner.current.lifecycle
            val foreground=previewVideoInForeground(player,lifecycle)
            // A new player is not seekable against the previous player's duration.
            var clipDuration by remember(player){mutableLongStateOf(0L)}
            var sourceDuration by remember(uri){mutableLongStateOf(0L)}
            val synchronization=remember(player){PreviewVideoSynchronization()}
            var drawn by remember(player){mutableStateOf(false)}
            var tries by remember(player){mutableIntStateOf(0)}
            /** The strength that the graphics of this device could not draw: the film is shown as it is until another one is chosen. */
            var refused by remember(player){mutableStateOf<Float?>(null)}
            val plain=refused==b.soft
            val shown by rememberUpdatedState(project)
            val scope=rememberCoroutineScope()
            DisposableEffect(player){
                val listener=object:Player.Listener{
                    override fun onRenderedFirstFrame(){drawn=true;error=if(refused==shown.backgroundSettings.soft)say(R.string.background_not_softened_here) else null}
                    override fun onPlayerError(e:androidx.media3.common.PlaybackException){
                        // The softening is the first thing to go without: the film itself must stay on the screen.
                        val drawing=e.errorCode==androidx.media3.common.PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED||e.errorCode==androidx.media3.common.PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED
                        when {
                            drawing&&shown.backgroundSettings.soft>0f&&refused!=shown.backgroundSettings.soft -> { refused=shown.backgroundSettings.soft;drawn=false }
                            tries<2 -> { tries++;drawn=false;scope.launch{delay(400);runCatching{player.prepare()}} }
                            else -> error=say(R.string.background_video_could_not_played_check)
                        }
                    }
                }
                player.addListener(listener)
                onDispose{player.removeListener(listener);player.release()}
            }
            LaunchedEffect(player,geometry,project.shape,project.previewResolution,plain) {
                // A slider that is being moved asks for many of them: the last one is enough.
                if(drawn)delay(60)
                val wanted=if(plain)project.copy(backgroundSettings=b.copy(soft=0f)) else project
                // Media3 supports changing this pipeline after prepare; it must be initialized first.
                runCatching { player.setVideoEffects(BackgroundGeometry.videoEffects(wanted.copy(exportResolution=project.previewResolution))) }
                    .onFailure { error=say(R.string.background_video_could_not_played_check) }
                // After a failure the player waits to be prepared again, and keeps its place.
                if(player.playerError!=null) { tries=0;error=null;player.prepare() }
                // A film at rest draws its picture again only when it is asked for another one.
                else if(!player.isPlaying&&clipDuration>0)player.askAgain()
            }
            // A device that is busy while the project opens may let the first picture of a film at rest pass: it is asked for again.
            LaunchedEffect(player,clipDuration,drawn,playing,foreground) {
                if(clipDuration<=0||playing||!foreground)return@LaunchedEffect
                repeat(if(drawn)1 else 4) { delay(900); player.askAgain() }
            }
            LaunchedEffect(player,b.videoStartMs,b.videoEndMs) {
                clipDuration=0;drawn=false;tries=0;player.pause()
                try {
                    val duration=sourceDuration.takeIf { it>0 } ?: withContext(Dispatchers.IO){val r=MediaMetadataRetriever();try{r.setDataSource(context,uri.toUri());r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?:0L}finally{r.release()}}.also { sourceDuration=it }
                    val end=b.videoEndMs?:duration
                    requireTold(b.videoStartMs in 0 until end && end<=duration){say(R.string.chosen_part_goes_past_end_background)}
                    player.setMediaItem(MediaItem.Builder().setUri(uri).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(b.videoStartMs).setEndPositionMs(end).build()).build())
                    player.prepare()
                    // Publish readiness after setMediaItem, which resets the old position.
                    synchronization.lastTimelineMs=null
                    clipDuration=end-b.videoStartMs
                    error=null
                }catch(cancel:kotlinx.coroutines.CancellationException){throw cancel}
                catch(e:Exception){player.stop();error=e.told() ?: say(R.string.background_video_unreadable)}
            }
            LaunchedEffect(player,time,playing,clipDuration,b.videoLoop,b.videoMuted,b.videoVolume,foreground,muteForPausedRecitation) {
                // Consult the native state too: a previously queued effect cannot restart a stopped view.
                if(!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) { player.pause(); return@LaunchedEffect }
                if(clipDuration>0) {
                    val hold=!b.videoLoop&&time>=clipDuration
                    val target=if(b.videoLoop)time%clipDuration else time.coerceAtMost(clipDuration-1)
                    val changedTime=synchronization.lastTimelineMs!=time
                    val changedTransport=synchronization.lastPlaying!=playing
                    val needsSeek=if(!playing) (changedTime || changedTransport) && player.currentPosition!=target
                        else player.playbackState==Player.STATE_READY && kotlin.math.abs(player.currentPosition-target)>250
                    if(needsSeek)player.seekTo(target)
                    val repeating=if(b.videoLoop)Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                    if(player.repeatMode!=repeating)player.repeatMode=repeating
                    val shouldPlay=playing&&!hold
                    if(player.playWhenReady!=shouldPlay)player.playWhenReady=shouldPlay
                    val volume=if(b.videoMuted||hold||muteForPausedRecitation)0f else b.videoVolume
                    if(player.volume!=volume)player.volume=volume
                    synchronization.lastTimelineMs=time;synchronization.lastPlaying=playing
                }
            }
            AndroidView(factory={PlayerView(it).apply{useController=false;resizeMode=AspectRatioFrameLayout.RESIZE_MODE_FIT;this.player=player}},update={it.player=player},modifier=Modifier.fillMaxSize())
        } else {
            var bitmap by remember(project.backgroundImageUri){mutableStateOf<Bitmap?>(null)}
            LaunchedEffect(project.backgroundImageUri) {
                val decoded=withContext(Dispatchers.IO){runCatching{SceneRenderer.loadBackground(context,project)}}
                decoded.onSuccess { bitmap=it }.onFailure{error=it.message}
            }
            DisposableEffect(bitmap){val owned=bitmap;onDispose{owned?.recycle()}}
            AndroidView(factory={BackgroundImageView(it)},update={it.bitmap=bitmap;it.settings=project.backgroundSettings;it.invalidate()},modifier=Modifier.fillMaxSize())
        }
        error?.let { Text(it,Modifier.align(Alignment.BottomCenter).background(Color(0xE64A2626)).padding(8.dp),color=Color.White,style=MaterialTheme.typography.labelSmall) }
    }
}

private fun Player.askAgain() {
    val here=currentPosition
    seekTo(if(here>0)here-1 else 1)
    seekTo(here)
}

/** UI decoders stop immediately, independently of the optional foreground narration service. */
@Composable
internal fun previewVideoInForeground(player:Player,lifecycle:Lifecycle):Boolean {
    val state by lifecycle.currentStateAsState()
    DisposableEffect(player,lifecycle) {
        val observer=LifecycleEventObserver { _, _ ->
            if(!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))player.pause()
        }
        lifecycle.addObserver(observer)
        if(!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))player.pause()
        onDispose { lifecycle.removeObserver(observer) }
    }
    return state.isAtLeast(Lifecycle.State.STARTED)
}

private class PreviewVideoSynchronization {
    var lastTimelineMs:Long?=null
    var lastPlaying=false
}

private class BackgroundImageView(context:android.content.Context):View(context) {
    var bitmap:Bitmap?=null
    var settings=com.ruttilat.studio.data.BackgroundSettings()
    override fun onDraw(canvas:Canvas){bitmap?.takeUnless{it.isRecycled}?.let{BackgroundGeometry.drawImage(canvas,it,settings,width,height)}}
}
