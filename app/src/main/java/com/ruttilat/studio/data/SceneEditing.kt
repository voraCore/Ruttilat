package com.ruttilat.studio.data

/** Complete local recordings can include real quiet after the final published word. */
fun StudioProject.sourceEndMs(): Long = maxOf(frames.maxOfOrNull { it.endMs } ?: leadInMs,
    (sourceAudioPages.maxOfOrNull { it.startMs + it.durationMs } ?: sound?.let { it.untilMs - it.fromMs } ?: 0L) + leadInMs)
/** The one frame of a video without verses: it holds no word, and what stands in the scene by itself stands in it from the beginning to the end. */
fun StudioProject.soundFrame(): StudioFrame? = if (sound == null) null else StudioFrame(sound.id, emptyList(), 0, durationMs())
/** The project as it is drawn: a video of the sound alone has its one frame then. It is never kept so. */
fun StudioProject.drawn(): StudioProject = if (frames.isNotEmpty()) this else soundFrame()?.let { copy(frames = listOf(it)) } ?: this
/** Whether there is something to see and to hear: verses in their time, or a recording that needs none. */
val StudioProject.ready: Boolean get() = sourceAudioComplete && if (sound != null) sourceAudioPages.isNotEmpty() else frames.isNotEmpty()
fun StudioProject.durationMs(): Long = (sourceEndMs() + tailOutMs).coerceAtLeast(1L)
fun StudioMedia.effectiveEnd(project:StudioProject):Long = if(endAtProjectEnd)project.durationMs() else endMs
fun StudioProject.resolvedLayerOrder(): List<String> {
    val known = mediaLayers.map { it.id }.toSet() + "verse"
    return (layerOrder + mediaLayers.map { it.id } + "verse").filter { it in known }.distinct()
}
