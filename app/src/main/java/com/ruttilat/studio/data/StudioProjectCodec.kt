package com.ruttilat.studio.data

import com.ruttilat.studio.data.mushaf.Riwayah
import org.json.JSONArray
import org.json.JSONObject

/** Version 4 adds appearance/background/translation settings; source content stays in memory. */
object StudioProjectCodec {
    private const val FORMAT = "ruttilat-project"
    const val VERSION = 5
    const val MAX_PROJECT_BYTES = 4 * 1024 * 1024
    /** How the lines were divided: since the first of these, what a reciter says again begins a new line. */
    private const val LINES = 1
    /** Since the first of these the sign that closes a verse and the number among the details are two things. */
    private const val SIGNS = 1
    private const val MAX_LIBRARY_BYTES = 64 * 1024 * 1024

    fun encode(project: StudioProject): String {
        require(QuranStructure.isValid(project)) { "Invalid studio project" }
        // A shared file carries the edition reference. QUA timing is fetched again from its publisher.
        val portable = if (project.usesQuaTiming) project.copy(
            frames = emptyList(),
            sourceLayoutFrames = emptyList(),
            sourceAudioPages = emptyList(),
            sourceAudioManifestKey = null,
            sourceAudioComplete = false,
            timingAudioUri = null,
            timingOffsetMs = 0,
            timingSource = "manual",
            usesQuaTiming = false,
        ) else project
        val encoded = JSONObject().put("format", FORMAT).put("version", VERSION)
            .put("project", toJson(portable)).toString(2)
        require(encoded.toByteArray(Charsets.UTF_8).size <= MAX_PROJECT_BYTES) { "Project exceeds 4 MB" }
        return encoded
    }

    fun decode(json: String): StudioProject? = runCatching {
        requireWithinLimit(json, MAX_PROJECT_BYTES)
        val envelope = JSONObject(json)
        require(envelope.getString("format") in setOf(FORMAT, EarlierName.PROJECT))
        require(envelope.requiredInt("version") in 1..VERSION)
        fromJson(envelope.getJSONObject("project"))
    }.getOrNull()

    private fun mixJson(mix: SoundMix) = JSONObject().put("voice", mix.voice.let { v -> JSONObject().put("level", v.level.toDouble()).put("lowCut", v.lowCut).put("bands", JSONArray(v.bands.map { it.toDouble() })).put("even", v.even.toDouble())
        .put("hall", v.hall.toDouble()).put("hallSize", v.hallSize.toDouble()).put("fadeInMs", v.fadeInMs).put("fadeOutMs", v.fadeOutMs).put("verses", JSONObject().apply { v.verses.forEach { (ayah, change) -> put(ayah.toString(), change.toDouble()) } }) })
        .put("tracks", JSONArray().apply { mix.tracks.forEach { t -> put(JSONObject().put("id", t.id).put("uri", t.uri).put("name", t.name).put("lengthMs", t.lengthMs).put("startMs", t.startMs).put("fromMs", t.fromMs).put("untilMs", t.untilMs)
            .put("loops", t.loops).put("endMs", t.endMs ?: JSONObject.NULL).put("volume", t.volume.toDouble()).put("yields", t.yields.toDouble()).put("fadeInMs", t.fadeInMs).put("fadeOutMs", t.fadeOutMs).put("muted", t.muted).put("needsRelink", t.needsRelink)) } })
    private fun mixOf(json: JSONObject): SoundMix {
        val voice = json.optJSONObject("voice") ?: JSONObject()
        val bands = voice.arrayOrEmpty("bands").let { all -> (0 until all.length()).map { all.getDouble(it).toFloat() } }
        val verses = voice.optJSONObject("verses") ?: JSONObject()
        val tracks = json.arrayOrEmpty("tracks")
        return SoundMix(VoiceTone(voice.floatOr("level", 0f), voice.intOr("lowCut", 0), bands.takeIf { it.size == VoiceTone.BANDS.size } ?: VoiceTone.FLAT, voice.floatOr("even", 0f), voice.floatOr("hall", 0f), voice.floatOr("hallSize", .5f),
            voice.intOr("fadeInMs", 0), voice.intOr("fadeOutMs", 0), verses.keys().asSequence().associate { it.toInt() to verses.getDouble(it).toFloat() }),
            (0 until tracks.length()).map { tracks.getJSONObject(it) }.map { t -> SoundTrack(t.requiredString("id"), t.requiredString("uri"), t.requiredString("name"), t.requiredLong("lengthMs"), t.longOr("startMs", 0), t.longOr("fromMs", 0), t.longOr("untilMs", t.requiredLong("lengthMs")),
                t.booleanOr("loops", false), if (t.isNull("endMs")) null else t.requiredLong("endMs"), t.floatOr("volume", .35f), t.floatOr("yields", .6f), t.intOr("fadeInMs", 1_000), t.intOr("fadeOutMs", 1_500), t.booleanOr("muted", false), t.booleanOr("needsRelink", false)) })
    }

    internal fun encodeList(projects: List<StudioProject>): String {
        require(projects.all(QuranStructure::isValid)) { "Invalid studio project" }
        val records = projects.map { toJson(it).also { record -> requireWithinLimit(record.toString(), MAX_PROJECT_BYTES) } }
        return JSONArray().apply { records.forEach { put(it) } }.toString().also {
            requireWithinLimit(it, MAX_LIBRARY_BYTES)
        }
    }

    internal fun decodeList(json: String): List<StudioProject> = sort(json).first

    /** The projects of a list, and the records in it that this version cannot read, as they are written. A list that is no list is one of those. */
    internal fun sort(json: String): Pair<List<StudioProject>, List<String>> = runCatching {
        requireWithinLimit(json, MAX_LIBRARY_BYTES)
        val array = JSONArray(json)
        val records = (0 until array.length()).mapNotNull { array.optJSONObject(it)?.toString() }.map { it to record(it) }
        records.mapNotNull { it.second }.distinctBy { it.id }.sortedByDescending { it.updatedAt } to records.filter { it.second == null }.map { it.first }
    }.getOrElse { emptyList<StudioProject>() to listOf(json) }

    internal fun record(json: String): StudioProject? = runCatching { requireWithinLimit(json, MAX_PROJECT_BYTES); fromJson(JSONObject(json)) }.getOrNull()

    private fun toJson(project: StudioProject): JSONObject = JSONObject().apply {
        put("id", project.id)
        put("title", project.title)
        put("surahId", project.surahId)
        put("startAyah", project.startAyah)
        put("endAyah", project.endAyah)
        put("secondsPerVerse", project.secondsPerVerse)
        put("portrait", project.portrait)
        if (project.shape != FrameShape.of(project.portrait)) put("shape", project.shape.stored)
        put("background", project.background)
        put("textColor", project.textColor)
        put("fontSize", project.fontSize.toDouble())
        put("reciterId", project.reciterId)
        project.studioReciter?.let { put("studioReciter", it.toJson()) }
        put("audioUri", project.audioUri ?: JSONObject.NULL)
        put("includeRecitation", project.includeRecitation)
        put("backgroundImageUri", project.backgroundImageUri ?: JSONObject.NULL)
        put("updatedAt", project.updatedAt)
        put("fontId", project.fontId)
        put("backgroundVideoUri", project.backgroundVideoUri ?: JSONObject.NULL)
        put("mergeVerses", project.mergeVerses)
        put("maxWordsPerFrame", project.maxWordsPerFrame)
        put("timingOffsetMs", project.timingOffsetMs)
        put("timingSource", project.timingSource)
        if (project.usesQuaTiming) put("usesQuaTiming", true)
        if (project.requireWordTiming) put("requireWordTiming", true)
        put("textX", project.textX.toDouble())
        put("textY", project.textY.toDouble())
        put("textScale", project.textScale.toDouble())
        put("includeBasmalah", project.includeBasmalah)
        put("wordLimitEnabled", project.wordLimitEnabled)
        put("textEffects", AppearanceCodec.effects(project.textEffects))
        put("verseEffects", JSONObject().apply { project.verseEffects.forEach { (ayah, effect) -> put(ayah.toString(), AppearanceCodec.effects(effect)) } })
        put("backgroundSettings", AppearanceCodec.background(project.backgroundSettings))
        put("translationEnabled", project.translationEnabled)
        put("translationResourceId", project.translationResourceId ?: JSONObject.NULL)
        put("translationFontSize", project.translationFontSize.toDouble())
        put("translationColor", project.translationColor)
        put("metadataDisplay", AppearanceCodec.metadata(project.metadataDisplay))
        put("riwayah", project.riwayah.storageValue)
        if (project.handTiming.isNotEmpty()) put("handTiming", encodeHandTiming(project.handTiming))
        if (project.meaningTiming.isNotEmpty()) put("meaningTiming", encodeMeaningTiming(project.meaningTiming))
        put("maxLines",project.maxLines);put("verseNumberStyle",project.verseNumberStyle)
        put("translationMode",project.translationMode)
        put("previewResolution",project.previewResolution);put("exportResolution",project.exportResolution);put("exportFrameRate",project.exportFrameRate)
        put("sourceMode",project.sourceMode.key);put("sourceAudioManifestKey",project.sourceAudioManifestKey ?: JSONObject.NULL);put("sourceAudioComplete",project.sourceAudioComplete)
        put("sourceAudioPages",JSONArray().apply { project.sourceAudioPages.forEach { put(JSONObject().put("key",it.key)
            .put("startMs",it.startMs).put("durationMs",it.durationMs).put("preludeEnd",it.preludeEndMs)
            .put("istiadhaStart",it.istiadhaStartMs).put("istiadhaEnd",it.istiadhaEndMs)) } })
        put("heldAudio",JSONArray(project.heldAudio.toList()));put("reciterDisplayName",project.reciterDisplayName)
        put("layerOrder",JSONArray(project.layerOrder));put("textLayerVisible",project.textLayerVisible);put("textLayerLocked",project.textLayerLocked);put("backgroundNeedsRelink",project.backgroundNeedsRelink)
        put("leadInMs",project.leadInMs);put("tailOutMs",project.tailOutMs)
        put("verseStyles",JSONObject().apply { project.verseStyles.forEach { (ayah,style) -> put(ayah.toString(),AppearanceCodec.style(style)) } })
        put("mediaLayers", JSONArray().apply { project.mediaLayers.forEach { media ->
            put(JSONObject().put("id", media.id).put("uri", media.uri).put("kind", media.kind)
                .put("name", media.name).put("startMs", media.startMs).put("endMs", media.endMs)
                .put("x", media.x.toDouble()).put("y", media.y.toDouble())
                .put("scale", media.scale.toDouble()).put("opacity", media.opacity.toDouble()).put("visible",media.visible).put("locked",media.locked).put("needsRelink",media.needsRelink).put("endAtProjectEnd",media.endAtProjectEnd)
                .put("turn", media.turn.toDouble()).put("corners", media.corners.toDouble()).put("enters", media.enters).put("leaves", media.leaves).put("moveMs", media.moveMs)
                .apply { if (media.keys.isNotEmpty()) put("keys", JSONArray().apply { media.keys.forEach { key -> put(JSONObject().put("atMs", key.atMs).put("x", key.x.toDouble()).put("y", key.y.toDouble()).put("scale", key.scale.toDouble()).put("turn", key.turn.toDouble()).put("opacity", key.opacity.toDouble()).put("pace", key.pace)) } }) }
                .apply { media.words?.let { put("words", JSONObject().put("text", it.text).put("color", it.color).put("backed", it.backed).put("shape", AppearanceCodec.shape(it.shape)).put("edges", AppearanceCodec.edges(it.edges))) } })
        } })
        put("lines", LINES)
        put("signs", SIGNS)
        if (project.mix != SoundMix()) put("mix", mixJson(project.mix))
        put("repeats", project.repeats); put("repeatLook", project.repeatLook)
        project.sound?.let { put("sound", JSONObject().put("id", it.id).put("title", it.title).put("lengthMs", it.lengthMs).put("fromMs", it.fromMs).put("untilMs", it.untilMs)) }
        put("frames", JSONArray().apply { project.frames.forEach { frame ->
            put(JSONObject().put("id", frame.id).put("startMs", frame.startMs).put("endMs", frame.endMs)
                .apply { frame.span?.let { put("writes", JSONArray(listOf(it.fromAyah, it.fromWord, it.toAyah, it.toWord))) } }
                .put("words", JSONArray().apply { frame.words.forEach { word ->
                    put(JSONObject().put("surahId", word.surahId).put("ayahNumber", word.ayahNumber)
                        .put("wordIndex", word.wordIndex).put("startMs", word.startMs)
                        .put("endMs", word.endMs).put("isVerseEnd", word.isVerseEnd))
                } }))
        } })
        put("sourceLayoutFrames", JSONArray().apply { project.sourceLayoutFrames.forEach { frame ->
            put(JSONObject().put("id", frame.id).put("startMs", frame.startMs).put("endMs", frame.endMs)
                .apply { frame.span?.let { put("writes", JSONArray(listOf(it.fromAyah, it.fromWord, it.toAyah, it.toWord))) } }
                .put("words", JSONArray().apply { frame.words.forEach { word ->
                    put(JSONObject().put("surahId", word.surahId).put("ayahNumber", word.ayahNumber)
                        .put("wordIndex", word.wordIndex).put("startMs", word.startMs)
                        .put("endMs", word.endMs).put("isVerseEnd", word.isVerseEnd))
                } }))
        } })
    }

    private fun fromJson(json: JSONObject): StudioProject {
        val mediaJson = json.arrayOrEmpty("mediaLayers")
        val framesJson = json.arrayOrEmpty("frames")
        val sourcePagesJson=json.arrayOrEmpty("sourceAudioPages")
        require(sourcePagesJson.length()<=1000)
        require(mediaJson.length() <= QuranStructure.MAX_MEDIA && framesJson.length() <= QuranStructure.MAX_FRAMES)
        var totalWords = 0
        val frames = (0 until framesJson.length()).map { index ->
            val frame = framesJson.getJSONObject(index)
            val words = frame.getJSONArray("words")
            require(words.length() in 1..1000)
            totalWords += words.length()
            require(totalWords <= QuranStructure.MAX_WORDS)
            StudioFrame(
                id = frame.requiredString("id"),
                startMs = frame.requiredLong("startMs"), endMs = frame.requiredLong("endMs"),
                span = frame.optJSONArray("writes")?.let { at -> require(at.length() == 4); WrittenSpan(at.getInt(0), at.getInt(1), at.getInt(2), at.getInt(3)).also { require(it.valid) } },
                words = (0 until words.length()).map { wordIndex ->
                    val word = words.getJSONObject(wordIndex)
                    TimedWord(
                        surahId = word.requiredInt("surahId"), ayahNumber = word.requiredInt("ayahNumber"),
                        wordIndex = word.requiredInt("wordIndex"), text = "",
                        startMs = word.requiredLong("startMs"), endMs = word.requiredLong("endMs"),
                        isVerseEnd = word.booleanOr("isVerseEnd", false),
                    )
                },
            )
        }
        val project = StudioProject(
            id = json.requiredString("id"), title = json.requiredString("title"),
            surahId = json.requiredInt("surahId"), startAyah = json.requiredInt("startAyah"),
            endAyah = json.requiredInt("endAyah"),
            secondsPerVerse = json.intOr("secondsPerVerse", 5), shape = FrameShape.from(json.nullableString("shape")) ?: FrameShape.of(json.booleanOr("portrait", true)),
            background = json.longOr("background", 0xFF000000), textColor = json.longOr("textColor", 0xFFF8F3E8),
            fontSize = json.floatOr("fontSize", 30f), reciterId = json.intOr("reciterId", 7),
            studioReciter = json.optJSONObject("studioReciter")?.let { StudioReciter.fromJson(it) },
            audioUri = json.nullableString("audioUri"), includeRecitation = json.booleanOr("includeRecitation", true),
            backgroundImageUri = json.nullableString("backgroundImageUri"), updatedAt = json.longOr("updatedAt", 0),
            fontId = json.stringOr("fontId", QuranFonts.EARLIER_ID), backgroundVideoUri = json.nullableString("backgroundVideoUri"),
            mediaLayers = (0 until mediaJson.length()).map { index ->
                val media = mediaJson.getJSONObject(index)
                StudioMedia(
                    id = media.requiredString("id"), uri = media.requiredString("uri"),
                    kind = media.requiredString("kind"), name = media.requiredString("name"),
                    startMs = media.requiredLong("startMs"), endMs = media.requiredLong("endMs"),
                    x = media.floatOr("x", 0f), y = media.floatOr("y", 0f),
                    scale = media.floatOr("scale", 1f), opacity = media.floatOr("opacity", 1f),
                    visible=media.booleanOr("visible",true),locked=media.booleanOr("locked",false),needsRelink=media.booleanOr("needsRelink",false),endAtProjectEnd=media.booleanOr("endAtProjectEnd",false),
                    words = media.optJSONObject("words")?.let { LayerWords(it.requiredString("text"), it.longOr("color", 0xFFF8F3E8), it.booleanOr("backed", false), it.optJSONObject("shape")?.let(AppearanceCodec::shape) ?: LetterShape(), it.optJSONObject("edges")?.let(AppearanceCodec::edges) ?: LetterEdges()) },
                ).let { made -> made.copy(turn = media.floatOr("turn", 0f), corners = media.floatOr("corners", 0f), moveMs = media.intOr("moveMs", 400),
                    enters = media.stringOr("enters", made.enters).takeIf { it in LayerMoves.all } ?: made.enters, leaves = media.stringOr("leaves", made.leaves).takeIf { it in LayerMoves.all } ?: made.leaves,
                    keys = media.arrayOrEmpty("keys").let { all -> (0 until all.length()).map { all.getJSONObject(it) }.map { key -> LayerKey(key.requiredLong("atMs"), key.floatOr("x", 0f), key.floatOr("y", 0f), key.floatOr("scale", 1f), key.floatOr("turn", 0f), key.floatOr("opacity", 1f), key.stringOr("pace", LayerKey.SMOOTH).takeIf { it in LayerKey.paces } ?: LayerKey.SMOOTH) } }) }
            },
            frames = frames, mergeVerses = json.booleanOr("mergeVerses", false),
            maxWordsPerFrame = json.intOr("maxWordsPerFrame", 6), timingAudioUri = null,
            timingOffsetMs = json.longOr("timingOffsetMs", 0), timingSource = json.stringOr("timingSource", "manual"),
            usesQuaTiming = json.booleanOr("usesQuaTiming", false),
            requireWordTiming = json.booleanOr("requireWordTiming", false),
            riwayah = requireNotNull(Riwayah.from(json.stringOr("riwayah", Riwayah.HAFS.storageValue))) { "Unknown narration" },
            handTiming = json.optJSONObject("handTiming")?.let(::decodeHandTiming).orEmpty(),
            meaningTiming = json.optJSONObject("meaningTiming")?.let(::decodeMeaningTiming).orEmpty(),
            textX = json.floatOr("textX", 0f), textY = json.floatOr("textY", 0f), textScale = json.floatOr("textScale", 1f),
            includeBasmalah = json.booleanOr("includeBasmalah", true),
            wordLimitEnabled = json.booleanOr("wordLimitEnabled", true),
            textEffects = AppearanceCodec.effects(json.optJSONObject("textEffects") ?: JSONObject()),
            verseEffects = (json.optJSONObject("verseEffects") ?: JSONObject()).let { values -> values.keys().asSequence().associate { key -> key.toInt() to AppearanceCodec.effects(values.getJSONObject(key)) } },
            backgroundSettings = AppearanceCodec.background(json.optJSONObject("backgroundSettings") ?: JSONObject()),
            translationEnabled = json.booleanOr("translationEnabled", false),
            translationResourceId = if (json.isNull("translationResourceId")) null else json.requiredInt("translationResourceId"),
            translationFontSize = json.floatOr("translationFontSize", 18f),
            translationColor = json.longOr("translationColor", 0xFFE6E9E3),
            metadataDisplay = AppearanceCodec.metadata(json.optJSONObject("metadataDisplay") ?: JSONObject()),
            maxLines=frameLines(json.intOr("maxLines",0)),verseNumberStyle=json.stringOr("verseNumberStyle","auto"),
            translationMode=json.stringOr("translationMode","ayah"),
            previewResolution=json.intOr("previewResolution",720),exportResolution=json.intOr("exportResolution",720),leadInMs=json.longOr("leadInMs",0),tailOutMs=json.longOr("tailOutMs",0),
            verseStyles=(json.optJSONObject("verseStyles") ?: JSONObject()).let { styles -> styles.keys().asSequence().associate { it.toInt() to AppearanceCodec.style(styles.getJSONObject(it)) } },
            exportFrameRate=json.intOr("exportFrameRate",30),
            sourceMode=ProjectSourceMode.fromKey(json.stringOr("sourceMode","quran-com")),
            sourceAudioManifestKey=json.nullableString("sourceAudioManifestKey"),sourceAudioComplete=json.booleanOr("sourceAudioComplete",true),
            sourceAudioPages=(0 until sourcePagesJson.length()).map { sourcePagesJson.getJSONObject(it).let { page ->
                SourceAudioPage(page.requiredString("key"),"",page.requiredLong("startMs"),page.requiredLong("durationMs"),
                    page.longOr("preludeEnd",0),page.longOr("istiadhaStart",0),page.longOr("istiadhaEnd",0)) } },
            heldAudio=json.arrayOrEmpty("heldAudio").let { held -> (0 until held.length()).mapTo(linkedSetOf()) { held.getString(it) } },
            reciterDisplayName=json.stringOr("reciterDisplayName",""),
            layerOrder=json.arrayOrEmpty("layerOrder").let { order -> (0 until order.length()).map { order.getString(it) } },
            textLayerVisible=json.booleanOr("textLayerVisible",true),backgroundNeedsRelink=json.booleanOr("backgroundNeedsRelink",false),
            textLayerLocked=json.booleanOr("textLayerLocked",false),
            repeats=json.stringOr("repeats",Repeats.LINE).takeIf { it in Repeats.ways } ?: Repeats.LINE,repeatLook=json.stringOr("repeatLook",Repeats.NONE).takeIf { it in Repeats.looks } ?: Repeats.NONE,
            mix=json.optJSONObject("mix")?.let(::mixOf) ?: SoundMix(),
            sound=json.optJSONObject("sound")?.let { ProjectSound(it.requiredString("id"),it.requiredString("title"),it.requiredLong("lengthMs"),it.requiredLong("fromMs"),it.requiredLong("untilMs")) },
        ).let { read -> if(json.intOr("signs",0)>=SIGNS || read.metadataDisplay.showAyah)read
            // One switch hid the number and the sign together before.
            else read.copy(verseNumberStyle="none",verseStyles=read.verseStyles.mapValues { it.value.copy(verseNumberStyle="none") }) }
        require(QuranStructure.isValid(project)) { "Invalid studio project" }
        val lined=if(json.intOr("lines",0)>=LINES)project else project.copy(frames=project.frames.withRepetitionsOnNewLines { (project.verseStyles[it.words.first().ayahNumber] ?: project.defaultVerseStyle()).wordLimitEnabled })
        require(lined.frames.size<=QuranStructure.MAX_FRAMES)
        val layout=json.arrayOrEmpty("sourceLayoutFrames")
        if(layout.length()==0)return lined
        require(layout.length()<=QuranStructure.MAX_FRAMES)
        val seed=json.cloneWithoutLayout(layout)
        val seeded=lined.copy(sourceLayoutFrames=fromJson(seed).frames)
        require(QuranStructure.isValid(seeded))
        return seeded
    }
    private fun JSONObject.cloneWithoutLayout(frames:JSONArray):JSONObject=JSONObject(toString()).apply { remove("sourceLayoutFrames");put("frames",frames);remove("sourceAudioPages") }

    internal fun encodeHandTiming(hand: Map<Int, List<WordClock>>): JSONObject = JSONObject().apply {
        hand.forEach { (ayah, clocks) -> put(ayah.toString(), JSONArray().apply { clocks.forEach { put(JSONArray(listOf(it.word, it.startMs, it.endMs))) } }) }
    }
    internal fun decodeHandTiming(json: JSONObject): Map<Int, List<WordClock>> = json.keys().asSequence().associate { key ->
        val rows = json.getJSONArray(key)
        require(rows.length() in 1..1000)
        key.toInt() to List(rows.length()) { index -> rows.getJSONArray(index).let { WordClock(it.getInt(0), it.getLong(1), it.getLong(2)) } }
    }

    private fun requireWithinLimit(text: String, maxBytes: Int) {
        require(text.length <= maxBytes && text.toByteArray(Charsets.UTF_8).size <= maxBytes) { "Project is too large" }
    }
    private fun JSONObject.requiredString(key: String): String = (get(key) as? String)
        ?: throw IllegalArgumentException("Expected text: $key")
    private fun JSONObject.stringOr(key: String, default: String): String = if (has(key)) requiredString(key) else default
    private fun JSONObject.nullableString(key: String): String? = if (isNull(key)) null else requiredString(key)
    private fun JSONObject.requiredLong(key: String): Long {
        val value = get(key)
        require(value is Number && value.toDouble().isFinite() && value.toDouble() == value.toLong().toDouble()) { "Expected integer: $key" }
        return value.toLong()
    }
    private fun JSONObject.requiredInt(key: String): Int = requiredLong(key).also {
        require(it in Int.MIN_VALUE..Int.MAX_VALUE) { "Integer out of range: $key" }
    }.toInt()
    private fun JSONObject.longOr(key: String, default: Long): Long = if (has(key)) requiredLong(key) else default
    private fun JSONObject.intOr(key: String, default: Int): Int = if (has(key)) requiredInt(key) else default
    private fun JSONObject.floatOr(key: String, default: Float): Float {
        if (!has(key)) return default
        val value = get(key)
        require(value is Number && value.toDouble().isFinite() && value.toFloat().isFinite()) { "Expected finite number: $key" }
        return value.toFloat()
    }
    private fun JSONObject.booleanOr(key: String, default: Boolean): Boolean =
        if (has(key)) (get(key) as? Boolean) ?: throw IllegalArgumentException("Expected boolean: $key") else default
    private fun JSONObject.arrayOrEmpty(key: String): JSONArray = if (has(key)) getJSONArray(key) else JSONArray()
}
