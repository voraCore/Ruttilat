package com.ruttilat.studio.studio.editors

import com.ruttilat.studio.R
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TextEffects
import com.ruttilat.studio.data.TimedLook
import java.util.UUID
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/**
 * A project of CapCut for a computer: a folder that is put among the others and opened from the list. There is no published library for
 * this, so it is written by the description that open tools keep of these files, which name every version they were tried with.
 */
internal object CapCutExport : PackageExport {
    override val id = "capcut"
    override val label = R.string.capcut
    override val about = R.string.capcut_about
    override val guide = R.raw.guide_capcut
    override val writtenFor = "CapCut 8.2 - 9.5 for Windows and macOS, project schema 360000"
    override val place = EditorPlace.COMPUTER
    override val lays = LaidText.entries
    override val takesScene = true

    override fun leftBehind(project: StudioProject, carried: Carried): List<Int> =
        (if (carried == Carried.TEXT) emptyList() else lookLeftBehind(project)) + if (carried == Carried.FULL) motionLeftBehind(project) else emptyList()

    override fun pathOf(m: ExportMaterial, file: String) = "${m.name}/Resources/$file"
    override fun files(m: ExportMaterial): List<Pair<String, ByteArray>> =
        project(m).map { (file, text) -> "${m.name}/$file" to text.toByteArray() } + listOfNotNull("${m.name}/Resources/${m.fontFile}" to m.font, m.plain?.let { "${m.name}/Resources/${it.file}" to it.bytes })

    /** What stands for the folder of the project itself, wherever it is put. */
    private const val HERE = "##_draftpath_placeholder_0E685133-18CE-45ED-8CB8-2904A212EC80_##"
    /** The program writes a size as so many parts of a letter that is as high as the shorter side: more in the font of the Mushaf, whose letters are smaller. */
    private const val VERSE_SIZE = 176.0
    private const val PLAIN_SIZE = 200.0

    /** The files that make the project, by their names. The sound and the font go beside them in Resources. */
    fun project(m: ExportMaterial): List<Pair<String, String>> {
        val text = LaidRecitation(m.r, m.laid, m.width, styled = m.carried != Carried.TEXT)
        val content = content(text, m).toString()
        // The same project, under the name each system looks for.
        return listOf("draft_content.json" to content, "draft_info.json" to content, "draft_meta_info.json" to about(text, m).toString())
    }

    private fun id() = UUID.randomUUID().toString().uppercase()
    /** One name for a file in the project and in the list of its files. */
    private fun mediaId(media: LaidMedia) = UUID.nameUUIDFromBytes(media.name.toByteArray()).toString()
    /** The end of a frame in millionths of a second, cut as the program cuts it. */
    private fun time(frames: Long, rate: Int) = frames * 1_000_000 / rate
    private fun range(from: Long, until: Long, rate: Int) = JSONObject().put("start", time(from, rate)).put("duration", time(until, rate) - time(from, rate))
    private fun rgb(color: Long) = JSONArray(listOf(16, 8, 0).map { ((color shr it and 0xFF) / 255.0 * 10_000).roundToInt() / 10_000.0 })
    private fun hex(color: Long) = "#%06X".format(color and 0xFFFFFF)
    private fun list(vararg names: String) = JSONObject().apply { names.forEach { put(it, JSONArray()) } }

    private fun content(text: LaidRecitation, m: ExportMaterial): JSONObject {
        val r = m.r
        val styled = m.carried != Carried.TEXT
        // Without its look the text is white, in the middle, and as large as the program writes it.
        val look = if (styled) r.look else TimedLook(color = 0xFFFFFFFF, translationColor = 0xFFFFFFFF, detailColor = 0xFFFFFFFF, heard = r.look.heard)
        val motion = if (m.carried == Carried.FULL) r.look.motion else null
        val sound = m.sound
        val materials = list("ai_translates", "audio_balances", "audio_effects", "audio_fades", "audio_track_indexes", "audios", "beats", "canvases", "chromas", "color_curves", "common_mask",
            "digital_human_model_dressing", "digital_humans", "drafts", "effects", "flowers", "green_screens", "handwrites", "hsl", "images", "log_color_wheels", "loudnesses", "manual_beautys", "manual_deformations",
            "material_animations", "material_colors", "multi_language_refs", "placeholder_infos", "placeholders", "plugin_effects", "primary_color_wheels", "realtime_denoises", "shapes", "smart_crops", "smart_relights",
            "sound_channel_mappings", "speeds", "stickers", "tail_leaders", "text_templates", "texts", "time_marks", "transitions", "video_effects", "video_trackings", "videos", "vocal_beautifys", "vocal_separations")
        fun add(kind: String, value: JSONObject): String = id().also { materials.getJSONArray(kind).put(value.put("id", it)) }
        fun speed() = add("speeds", JSONObject().put("type", "speed").put("mode", 0).put("speed", 1.0).put("curve_speed", JSONObject.NULL))
        fun track(type: String, name: String, segments: List<JSONObject>) = JSONObject().put("id", id()).put("type", type).put("flag", 0).put("attribute", 0).put("name", name).put("is_default_name", name.isEmpty()).put("segments", JSONArray(segments))
        val here = "$HERE/Resources/"
        fun layers(rows: List<TextLayer>, color: Long, verse: Boolean, depth: Int) = rows.map { row ->
            val face = if (verse) here + m.fontFile else m.plainFor(row.text)?.let { here + it.file }.orEmpty()
            val size = (row.px / minOf(r.width, r.height) * (if (verse) VERSE_SIZE else PLAIN_SIZE) * 10).roundToInt() / 10.0
            val material = add("texts", words(row, size, color, look.heard, face, if (styled && verse) r.look.motion else null))
            val still = add("material_animations", JSONObject().put("type", "sticker_animation").put("animations", fades(row, motion, text.rate)).put("multi_language_current", "none"))
            segment(material, listOf(still), range(row.from, row.until, text.rate), 14_000 + depth, depth)
                .put("clip", JSONObject().put("alpha", 1.0).put("rotation", 0.0).put("scale", JSONObject().put("x", 1.0).put("y", 1.0))
                    // Counted in halves of the picture, and upwards.
                    .put("transform", JSONObject().put("x", place(row.x)).put("y", -place(row.y))).put("flip", JSONObject().put("horizontal", false).put("vertical", false)))
                .put("uniform_scale", JSONObject().put("on", true).put("value", 1.0)).put("common_keyframes", entrance(row, motion, -place(row.y), text.rate))
        }
        val voice = add("audios", JSONObject().put("type", "extract_music").put("name", sound).put("path", here + sound).put("duration", time(text.length, text.rate)).put("category_name", "local").put("category_id", "")
            .put("local_material_id", SOUND_ID).put("music_id", SOUND_ID).put("check_flag", 1).put("source_platform", 0).put("app_id", 0).put("effect_id", "").put("formula_id", "").put("copyright_limit_type", "none").put("wave_points", JSONArray()))
        val whole = range(0, text.length, text.rate)
        val heard = segment(voice, listOf(speed(), add("sound_channel_mappings", JSONObject().put("type", "none").put("audio_channel_mapping", 0).put("is_config_open", false))), whole, 0, 0)
            .put("source_timerange", range(0, text.length, text.rate)).put("clip", JSONObject.NULL)
        fun micros(ms: Long) = time(ms * text.rate / 1000, text.rate)
        val films = m.mediaFiles.associate { it.name to add("videos", JSONObject().put("type", if (it.video) "video" else "photo").put("path", here + it.name).put("material_name", it.name).put("duration", if (it.video) it.facts.lengthMs * 1000 else 10_800_000_000)
            .put("width", it.facts.wide).put("height", it.facts.tall).put("has_audio", it.facts.sounds).put("category_name", "local").put("category_id", "").put("local_material_id", mediaId(it)).put("check_flag", 63487).put("source", 0).put("source_platform", 0)
            .put("crop_ratio", "free").put("crop_scale", 1.0).put("picture_from", "none").put("is_copyright", false)
            .put("crop", JSONObject().put("upper_left_x", 0.0).put("upper_left_y", 0.0).put("upper_right_x", 1.0).put("upper_right_y", 0.0).put("lower_left_x", 0.0).put("lower_left_y", 1.0).put("lower_right_x", 1.0).put("lower_right_y", 1.0))) }
        fun picture(it: LaidMedia, depth: Int): JSONObject {
            val canvas = add("canvases", JSONObject().put("type", "canvas_color").put("color", "").put("blur", 0.0).put("image", "").put("album_image", "").put("image_id", "").put("image_name", "").put("source_platform", 0).put("team_id", ""))
            val length = micros(it.untilMs) - micros(it.fromMs)
            val size = (it.enlarged(r.width, r.height) * 10_000).roundToInt() / 10_000.0
            return segment(films.getValue(it.name), listOf(speed(), canvas, add("sound_channel_mappings", JSONObject().put("type", "none").put("audio_channel_mapping", 0).put("is_config_open", false))), JSONObject().put("start", micros(it.fromMs)).put("duration", length), depth, depth)
                .put("source_timerange", JSONObject().put("start", it.sourceMs * 1000).put("duration", length)).put("volume", it.volume.toDouble()).put("last_nonzero_volume", if (it.volume > 0) it.volume.toDouble() else 1.0)
                .put("clip", JSONObject().put("alpha", it.opacity.toDouble()).put("rotation", 0.0).put("scale", JSONObject().put("x", size).put("y", size)).put("transform", JSONObject().put("x", place(it.x)).put("y", -place(it.y))).put("flip", JSONObject().put("horizontal", false).put("vertical", false)))
                .put("uniform_scale", JSONObject().put("on", true).put("value", 1.0))
        }
        val under = m.media.filter { !it.over }.onTracks()
        val over = m.media.filter { it.over }.onTracks()
        // The main track closes its gaps by itself, so it is only for what is there all the time.
        val main = under.firstOrNull()?.takeIf { it.first().fromMs == 0L && it.last().untilMs >= r.durationMs }
        val tracks = buildList {
            // Without a picture of its own the main track stays free for one.
            add(track("video", "", main.orEmpty().map { picture(it, 0) }))
            under.drop(if (main == null) 0 else 1).forEachIndexed { index, rows -> add(track("video", "", rows.map { picture(it, 1 + index) }).put("flag", 2)) }
            if (text.meaning.isNotEmpty()) add(track("text", m.translationLabel, layers(text.meaning, look.translationColor, false, 1)))
            add(track("text", m.versesLabel, layers(text.verses, look.color, true, 2)))
            text.details.forEachIndexed { index, rows -> add(track("text", if (index == 0) m.detailsLabel else "", layers(rows, rows.first().color ?: look.detailColor, false, 3 + index))) }
            // What lies over the text is drawn after it.
            over.forEachIndexed { index, rows -> add(track("video", "", rows.map { picture(it, 15_000 + index) }).put("flag", 2)) }
            add(track("audio", "", listOf(heard)))
        }
        val platform = { JSONObject().put("app_id", 359289).put("app_source", "cc").put("app_version", "6.7.0").put("os", "windows") }
        return JSONObject().put("id", id()).put("version", 360000).put("new_version", "140.0.0").put("name", "").put("duration", time(text.length, text.rate)).put("create_time", 0).put("update_time", 0)
            .put("fps", text.rate.toDouble()).put("is_drop_frame_timecode", false).put("color_space", 0)
            .put("config", JSONObject().put("adjust_max_index", 1).put("attachment_info", JSONArray()).put("combination_max_index", 1).put("export_range", JSONObject.NULL).put("extract_audio_last_index", 1)
                .put("lyrics_recognition_id", "").put("lyrics_sync", true).put("lyrics_taskinfo", JSONArray()).put("maintrack_adsorb", true).put("material_save_mode", 0).put("multi_language_current", "none")
                .put("multi_language_list", JSONArray()).put("multi_language_main", "none").put("multi_language_mode", "none").put("original_sound_last_index", 1).put("record_audio_last_index", 1).put("sticker_max_index", 1)
                .put("subtitle_keywords_config", JSONObject.NULL).put("subtitle_recognition_id", "").put("subtitle_sync", true).put("subtitle_taskinfo", JSONArray()).put("system_font_list", JSONArray())
                .put("use_float_render", false).put("video_mute", false).put("zoom_info_params", JSONObject.NULL))
            .put("canvas_config", JSONObject().put("width", r.width).put("height", r.height).put("ratio", if (r.height > r.width) "9:16" else "16:9").put("background", JSONObject.NULL))
            .put("tracks", JSONArray(tracks)).put("group_container", JSONObject.NULL).put("materials", materials)
            .put("keyframes", list("adjusts", "audios", "effects", "filters", "handwrites", "stickers", "texts", "videos")).put("keyframe_graph_list", JSONArray())
            .put("platform", platform()).put("last_modified_platform", platform()).put("mutable_config", JSONObject.NULL).put("cover", JSONObject.NULL).put("retouch_cover", JSONObject.NULL).put("extra_info", JSONObject.NULL)
            .put("relationships", JSONArray()).put("render_index_track_mode_on", true).put("free_render_index_mode_on", false).put("static_cover_image_path", "").put("source", "default").put("time_marks", JSONObject.NULL)
            .put("path", "").put("lyrics_effects", JSONArray())
    }

    /**
     * The program does not draw a changing opacity on text, though it shows one while editing. So the fades are its own animations, by the
     * numbers they have in its library.
     */
    private fun fades(row: TextLayer, motion: TextEffects?, rate: Int): JSONArray {
        val length = time(row.until, rate) - time(row.from, rate)
        fun one(name: String, number: String, type: String, start: Long, duration: Long) = JSONObject().put("id", number).put("resource_id", number).put("name", name).put("type", type).put("start", start).put("duration", duration)
            .put("platform", "all").put("panel", "").put("material_type", "sticker").put("path", "").put("category_id", "").put("category_name", if (type == "in") "ruchang" else "chuchang").put("request_id", "").put("anim_adjust_params", JSONObject.NULL)
        return JSONArray().apply {
            if (motion == null) return@apply
            val both = row.arrives && row.leaves
            val most = if (both) length / 2 else length
            val coming = if (row.arrives) minOf(motion.fadeInMs * 1000, most) else 0
            val going = if (row.leaves) minOf(motion.fadeOutMs * 1000, most) else 0
            if (coming > 0) put(one("Fade In", "6724916044072227332", "in", 0, coming))
            if (going > 0) put(one("Fade Out", "6724919382104871427", "out", length - going, going))
        }
    }

    /** The rise, the fall and the change of size with which a verse arrives, as points on the curve the studio draws. */
    private fun entrance(row: TextLayer, motion: TextEffects?, y: Double, rate: Int): JSONArray {
        val length = time(row.until, rate) - time(row.from, rate)
        val lasts = minOf((motion?.entranceDurationMs ?: 0) * 1000, length)
        if (motion == null || !row.opens || lasts <= 0) return JSONArray()
        fun curve(property: String, value: (Double) -> Double) = JSONObject().put("id", id()).put("material_id", "").put("property_type", property).put("keyframe_list", JSONArray((0..STEPS).map { step ->
            val left = 1.0 - step.toDouble() / STEPS
            JSONObject().put("id", id()).put("curveType", "Line").put("graphID", "").put("time_offset", lasts * step / STEPS).put("left_control", JSONObject().put("x", 0.0).put("y", 0.0))
                .put("right_control", JSONObject().put("x", 0.0).put("y", 0.0)).put("string_value", "").put("values", JSONArray(listOf(value(left * left * left))))
        }))
        return when (motion.entrance) {
            // Upwards is more here, and the distance is a part of half the picture.
            "slideUp" -> JSONArray(listOf(curve("KFTypePositionY") { y - it * RISE })); "slideDown" -> JSONArray(listOf(curve("KFTypePositionY") { y + it * RISE }))
            "zoomIn" -> JSONArray(listOf("KFTypeScaleX", "KFTypeScaleY").map { name -> curve(name) { 1.0 - .14 * it } }); "zoomOut" -> JSONArray(listOf("KFTypeScaleX", "KFTypeScaleY").map { name -> curve(name) { 1.0 + .16 * it } })
            else -> JSONArray()
        }
    }

    /** A place counted from the middle in pictures, as this program counts it. */
    private fun place(part: Float) = (part * 2 * 10_000).roundToInt() / 10_000.0

    private fun segment(material: String, companions: List<String>, target: JSONObject, order: Int, depth: Int) = JSONObject().put("id", id()).put("material_id", material).put("target_timerange", target)
        .put("source_timerange", JSONObject().put("start", 0).put("duration", target.getLong("duration"))).put("extra_material_refs", JSONArray(companions)).put("render_index", order).put("track_render_index", depth)
        .put("speed", 1.0).put("volume", 1.0).put("last_nonzero_volume", 1.0).put("visible", true).put("reverse", false).put("track_attribute", 0).put("is_tone_modify", false).put("group_id", "").put("template_id", "")
        .put("template_scene", "default").put("source", "segmentsourcenormal").put("common_keyframes", JSONArray()).put("keyframe_refs", JSONArray()).put("enable_adjust", false).put("enable_lut", false)
        .put("enable_color_curves", true).put("enable_color_wheels", true).put("enable_color_correct_adjust", false).put("enable_color_match_adjust", false).put("enable_smart_color_adjust", false)

    /** The writing itself is a document inside the document. Its ranges are counted in the units a string is kept in. */
    private fun words(row: TextLayer, size: Double, color: Long, heard: Long, font: String, effects: TextEffects?): JSONObject {
        val outline = effects?.takeIf { it.strokeWidth > 0 }
        val shade = effects?.takeIf { it.shadowRadius > 0 }
        // The widest outline here is 20, and there it is a fifth of a letter.
        val edge = outline?.let { (it.strokeWidth / 20.0 * .2 * 10_000).roundToInt() / 10_000.0 } ?: .08
        val strokes = JSONArray().apply { if (outline != null) put(JSONObject().put("width", edge).put("content", JSONObject().put("render_type", "solid").put("solid", JSONObject().put("alpha", 1.0).put("color", rgb(outline.strokeColor))))) }
        fun run(from: Int, until: Int, tint: Long) = JSONObject().put("fill", JSONObject().put("alpha", 1.0).put("content", JSONObject().put("render_type", "solid").put("solid", JSONObject().put("alpha", 1.0).put("color", rgb(tint)))))
            .put("font", JSONObject().put("path", font).put("id", "")).put("range", JSONArray(listOf(from, until))).put("size", size).put("bold", false).put("italic", false).put("underline", false).put("strokes", strokes).put("useLetterColor", true)
        val lit = row.lit
        val runs = if (lit == null) listOf(run(0, row.text.length, color)) else listOf(Triple(0, lit.first, color), Triple(lit.first, lit.last + 1, heard), Triple(lit.last + 1, row.text.length, color)).filter { it.second > it.first }.map { (from, until, tint) -> run(from, until, tint) }
        fun none() = list("start_time", "end_time", "text")
        return JSONObject().put("type", "text").put("content", JSONObject().put("text", row.text).put("styles", JSONArray(runs)).toString()).put("base_content", "").put("name", "").put("words", none()).put("current_words", none())
            .put("alignment", 1).put("typesetting", 0).put("letter_spacing", 0.0).put("line_spacing", 0.02).put("line_feed", 1).put("line_max_width", 0.88).put("force_apply_line_max_width", true).put("fixed_width", -1.0).put("fixed_height", -1.0)
            .put("check_flag", 7 + (if (outline != null) 8 else 0) + (if (shade != null) 32 else 0)).put("global_alpha", 1.0).put("layer_weight", 1).put("font_path", font).put("font_id", "").put("font_name", "").put("font_title", "none").put("font_size", size).put("font_resource_id", "").put("fonts", JSONArray())
            .put("text_color", hex(color)).put("text_alpha", 1.0).put("text_size", 30).put("initial_scale", 1.0).put("use_effect_default_color", false).put("is_rich_text", lit != null)
            .put("border_alpha", 1.0).put("border_color", outline?.let { hex(it.strokeColor) } ?: "").put("border_width", edge)
            .put("has_shadow", shade != null).put("shadow_color", shade?.let { hex(it.shadowColor) } ?: "").put("shadow_alpha", shade?.let { ((it.shadowColor shr 24 and 0xFF) / 255.0 * 100).roundToInt() / 100.0 } ?: 0.9).put("shadow_angle", -45.0).put("shadow_distance", 5.0).put("shadow_smoothing", 0.45)
            .put("background_alpha", 1.0).put("background_color", "").put("background_style", 0).put("background_width", 0.14).put("background_height", 0.14).put("background_round_radius", 0.0).put("background_horizontal_offset", 0.0).put("background_vertical_offset", 0.0)
            .put("bold_width", 0.0).put("italic_degree", 0).put("underline", false).put("underline_width", 0.05).put("underline_offset", 0.22).put("recognize_type", 0).put("sub_type", 0).put("add_type", 0).put("operation_type", 0).put("group_id", "").put("language", "")
    }

    /** What the program lists of the project before it is opened, and the media that it counts as brought in. */
    private fun about(text: LaidRecitation, m: ExportMaterial): JSONObject {
        val name = m.name
        val nowMs = m.nowMs
        val length = time(text.length, text.rate)
        fun media(file: String, id: String, kind: String, wide: Int, tall: Int, length: Long) = JSONObject().put("ai_group_type", "").put("create_time", nowMs / 1000).put("duration", length).put("enter_from", 0).put("extra_info", file).put("file_Path", "./Resources/$file").put("height", tall).put("id", id)
            .put("import_time", nowMs / 1000).put("import_time_ms", nowMs * 1000).put("item_source", 1).put("md5", "").put("metetype", kind).put("roughcut_time_range", JSONObject().put("duration", length).put("start", 0))
            .put("sub_time_range", JSONObject().put("duration", -1).put("start", -1)).put("type", 0).put("width", wide)
        val media = m.mediaFiles.map { media(it.name, mediaId(it), if (it.video) "video" else "photo", it.facts.wide, it.facts.tall, if (it.video) it.facts.lengthMs * 1000 else 5_000_000) } + media(m.sound, SOUND_ID, "music", 0, 0, length)
        return JSONObject().put("draft_id", id()).put("draft_name", name).put("draft_fold_path", "").put("draft_root_path", "").put("draft_cover", "").put("draft_type", "").put("draft_new_version", "").put("draft_is_invisible", false)
            .put("draft_is_ae_produce", false).put("draft_is_ai_packaging_used", false).put("draft_is_ai_shorts", false).put("draft_is_ai_translate", false).put("draft_is_article_video_draft", false).put("draft_is_cloud_temp_draft", false)
            .put("draft_is_from_deeplink", "false").put("draft_deeplink_url", "").put("draft_removable_storage_device", "").put("draft_segment_extra_info", JSONArray()).put("draft_materials_copied_info", JSONArray())
            .put("draft_enterprise_info", JSONObject().put("draft_enterprise_extra", "").put("draft_enterprise_id", "").put("draft_enterprise_name", "").put("enterprise_material", JSONArray()))
            .put("draft_materials", JSONArray(listOf(0, 1, 2, 3, 6, 7, 8).map { JSONObject().put("type", it).put("value", if (it == 0) JSONArray(media) else JSONArray()) }))
            .put("cloud_draft_cover", false).put("cloud_draft_sync", false).put("cloud_package_completed_time", "").put("tm_draft_cloud_completed", "").put("tm_draft_cloud_modified", 0).put("tm_draft_removed", 0)
            .put("tm_draft_create", nowMs * 1000).put("tm_draft_modified", nowMs * 1000).put("tm_duration", length)
    }

    private const val SOUND_ID = "6f1f6a0e-7a35-4f0e-9d3b-5b0c9f4f1a11"
    private const val STEPS = 6
    private const val RISE = .07
}
