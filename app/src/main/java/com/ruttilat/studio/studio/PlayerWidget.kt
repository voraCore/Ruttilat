package com.ruttilat.studio.studio

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.core.net.toUri
import com.ruttilat.studio.MainActivity
import com.ruttilat.studio.R
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.ReciterImages
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.trackCount
import com.ruttilat.studio.ui.listening.ListeningPlaylist
import com.ruttilat.studio.ui.listening.ListeningPlaylistStore
import com.ruttilat.studio.ui.listening.ListeningResumeStore
import com.ruttilat.studio.ui.listening.ListeningTrack
import com.ruttilat.studio.ui.listening.ayahLabel
import com.ruttilat.studio.ui.listening.surahTitle
import com.ruttilat.studio.ui.listening.voice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The recitation in hand and the person's lists, on the home screen. */
class PlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = later(context) { show(context, manager, ids) }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = later(context) { show(context, manager, intArrayOf(id)) }

    private fun later(context: Context, work: suspend () -> Unit) {
        InterfaceText.open(context)
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch { try { work() } finally { pending.finish() } }
    }

    /** What is shown of the player. Between two uses of the app it is where the person stopped. */
    private class Now(val track: ListeningTrack?, val playing: Boolean, val next: Boolean, val list: String?)

    companion object {
        /** The player as it is now, told by the service that plays. Null while nothing holds a recitation. */
        @Volatile private var told: Now? = null
        private var portrait: Pair<String, Bitmap>? = null

        internal fun tell(context: Context, track: ListeningTrack?, playing: Boolean, next: Boolean, list: String?) {
            val before = told
            told = track?.let { Now(it, playing, next, list) }
            if (before == null && track == null || before != null && track != null && before.track == track && before.playing == playing && before.next == next && before.list == list) return
            refresh(context, lists = before?.list != list || before?.playing != playing)
        }
        private fun plays(list: String): Boolean = told?.let { it.playing && it.list == list } == true
        /** One picture of the player is sent at a time, so that an older one never comes after a newer. */
        private val sending = Mutex()

        fun refresh(context: Context, lists: Boolean = false) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(app, PlayerWidget::class.java))
            if (ids.isEmpty()) return
            CoroutineScope(Dispatchers.Default).launch { show(app, manager, ids); if (lists && !carriesLists) changed(manager, ids) }
        }
        /** From here on the rows travel inside the widget. Asking for them anew there writes back what the phone kept, over a state sent a moment before. */
        private val carriesLists = Build.VERSION.SDK_INT >= 31
        @Suppress("DEPRECATION") // The way to it that older phones know.
        private fun changed(manager: AppWidgetManager, ids: IntArray) = manager.notifyAppWidgetViewDataChanged(ids, R.id.player_lists)

        internal suspend fun lists(context: Context): List<ListeningPlaylist> = runCatching { ListeningPlaylistStore(context).load() }.getOrDefault(emptyList()).filter { it.tracks.isNotEmpty() }.take(60)
        internal fun row(context: Context, list: ListeningPlaylist) = RemoteViews(context.packageName, R.layout.widget_player_list).apply {
            setInt(R.id.list_row, "setLayoutDirection", if (InterfaceText.language.rightToLeft) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)
            setTextViewText(R.id.list_name, list.name)
            setTextViewText(R.id.list_count, trackCount(list.tracks.size))
            val plays = plays(list.id)
            setImageViewResource(R.id.list_mark, if (plays) R.drawable.widget_pause else R.drawable.widget_play)
            setContentDescription(R.id.list_mark, say(if (plays) R.string.pause else R.string.play))
            setOnClickFillInIntent(R.id.list_row, Intent().putExtra(ListeningPlaybackService.LIST_ID, list.id))
        }

        private suspend fun show(context: Context, manager: AppWidgetManager, ids: IntArray) = sending.withLock {
            val now = told ?: ListeningResumeStore(context).read()?.let { Now(it.queue[it.point.index], false, it.point.index < it.queue.lastIndex, it.playlistId) } ?: Now(null, false, false, null)
            val picture = now.track?.portraitUrl?.let { url ->
                portrait?.takeIf { it.first == url }?.second ?: (ReciterImages.cached(url) ?: ReciterImages.load(context, url))?.let(::round)?.also { portrait = url to it }
            }
            val lists = if (carriesLists) lists(context) else emptyList()
            ids.forEach { manager.updateAppWidget(it, views(context, manager, it, now, picture, lists)) }
        }

        private fun views(context: Context, manager: AppWidgetManager, id: Int, now: Now, picture: Bitmap?, lists: List<ListeningPlaylist>): RemoteViews {
            val options = manager.getAppWidgetOptions(id)
            val upright = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
            val width = options.getInt(if (upright) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 300)
            val height = options.getInt(if (upright) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 220)
            val track = now.track
            return RemoteViews(context.packageName, R.layout.widget_player).apply {
                setInt(R.id.player_root, "setLayoutDirection", if (InterfaceText.language.rightToLeft) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)
                setTextViewText(R.id.player_title, track?.surahTitle ?: say(R.string.player_widget_quiet))
                setTextViewText(R.id.player_reader, track?.let { listOfNotNull(it.voice, it.ayahLabel).joinToString(" · ") } ?: say(R.string.player_widget_choose))
                if (picture != null) setImageViewBitmap(R.id.player_portrait, picture) else setImageViewResource(R.id.player_portrait, R.drawable.ic_ruttilat_small)
                fun shown(view: Int, yes: Boolean) = setViewVisibility(view, if (yes) View.VISIBLE else View.GONE)
                shown(R.id.player_play, track != null); shown(R.id.player_next, track != null && now.next && width >= 230); shown(R.id.player_previous, track != null && width >= 290)
                shown(R.id.player_portrait, width >= 180)
                setImageViewResource(R.id.player_play, if (now.playing) R.drawable.widget_pause else R.drawable.widget_play)
                setContentDescription(R.id.player_play, say(if (now.playing) R.string.pause else R.string.continue_recitation_player))
                setContentDescription(R.id.player_next, say(R.string.next_recitation)); setContentDescription(R.id.player_previous, say(R.string.previous_recitation))
                setOnClickPendingIntent(R.id.player_play, ListeningPlaybackService.touched(context, if (now.playing) ListeningPlaybackService.PAUSE else ListeningPlaybackService.PLAY))
                setOnClickPendingIntent(R.id.player_next, ListeningPlaybackService.touched(context, ListeningPlaybackService.NEXT))
                setOnClickPendingIntent(R.id.player_previous, ListeningPlaybackService.touched(context, ListeningPlaybackService.PREVIOUS))
                setOnClickPendingIntent(R.id.player_now, PendingIntent.getActivity(context, 5, Intent(context, MainActivity::class.java).setAction(ListeningPlaybackService.OPEN_PLAYER)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                val room = height >= 120
                shown(R.id.player_lists_frame, room)
                if (room) {
                    if (Build.VERSION.SDK_INT >= 31) setRemoteAdapter(R.id.player_lists, RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
                        .apply { lists.forEach { addItem(it.id.hashCode().toLong(), row(context, it)) } }.build())
                    else @Suppress("DEPRECATION") setRemoteAdapter(R.id.player_lists, Intent(context, PlayerWidgetLists::class.java).setData("ruttilat://lists/$id/${InterfaceText.language.tag}".toUri()))
                    setTextViewText(R.id.player_no_lists, say(R.string.player_widget_no_lists))
                    setEmptyView(R.id.player_lists, R.id.player_no_lists)
                    setPendingIntentTemplate(R.id.player_lists, ListeningPlaybackService.touched(context, ListeningPlaybackService.LIST, filled = true))
                }
            }
        }

        private fun round(source: Bitmap): Bitmap {
            val side = 168
            return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { made ->
                val less = minOf(source.width, source.height).toFloat()
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(Matrix().apply { postTranslate((less - source.width) / 2, 0f); postScale(side / less, side / less) }) } }
                Canvas(made).drawRoundRect(0f, 0f, side.toFloat(), side.toFloat(), 40f, 40f, paint)
            }
        }
    }
}

/** The person's lists, one row each, for the phones that ask for them apart from the widget. */
class PlayerWidgetLists : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = object : RemoteViewsFactory {
        private var lists = emptyList<ListeningPlaylist>()
        override fun onCreate() = Unit
        override fun onDestroy() = Unit
        override fun onDataSetChanged() { InterfaceText.open(this@PlayerWidgetLists); lists = runBlocking { PlayerWidget.lists(this@PlayerWidgetLists) } }
        override fun getCount() = lists.size
        override fun getViewAt(position: Int): RemoteViews? = lists.getOrNull(position)?.let { PlayerWidget.row(this@PlayerWidgetLists, it) }
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = lists.getOrNull(position)?.id?.hashCode()?.toLong() ?: position.toLong()
        override fun hasStableIds() = true
    }
}
