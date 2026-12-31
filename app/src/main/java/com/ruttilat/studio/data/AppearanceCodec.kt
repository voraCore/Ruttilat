package com.ruttilat.studio.data

import org.json.JSONArray
import org.json.JSONObject

/** Settings only: never serializes Quran text, translations, or API annotations. */
internal object AppearanceCodec {
    fun style(s:VerseStyle):JSONObject = JSONObject().put("fontId",s.fontId).put("fontSize",s.fontSize.toDouble()).put("textColor",s.textColor)
        .put("textX",s.textX.toDouble()).put("textY",s.textY.toDouble()).put("textScale",s.textScale.toDouble()).put("maxLines",s.maxLines)
        .put("verseNumberStyle",s.verseNumberStyle).put("translationEnabled",s.translationEnabled)
        .put("translationResourceId",s.translationResourceId ?: JSONObject.NULL).put("translationFontSize",s.translationFontSize.toDouble())
        .put("translationColor",s.translationColor).put("translationMode",s.translationMode).put("wordLimitEnabled",s.wordLimitEnabled)
        .put("maxWordsPerFrame",s.maxWordsPerFrame).put("mergeVerses",s.mergeVerses).put("repeats",s.repeats).put("repeatLook",s.repeatLook)
    fun style(j:JSONObject):VerseStyle=VerseStyle(j.string("fontId",QuranFonts.EARLIER_ID),j.number("fontSize",30).toFloat(),j.number("textColor",0xFFF8F3E8).toLong(),
        j.number("textX",0).toFloat(),j.number("textY",0).toFloat(),j.number("textScale",1).toFloat(),frameLines(j.number("maxLines",0).toInt()),
        j.string("verseNumberStyle","auto"),j.bool("translationEnabled",false),
        if(j.isNull("translationResourceId"))null else j.number("translationResourceId",0).toInt(),j.number("translationFontSize",18).toFloat(),
        j.number("translationColor",0xFFE6E9E3).toLong(),j.string("translationMode","ayah"),j.bool("wordLimitEnabled",true),j.number("maxWordsPerFrame",6).toInt(),j.bool("mergeVerses",false),
        j.string("repeats",Repeats.LINE).takeIf { it in Repeats.ways } ?: Repeats.LINE,j.string("repeatLook",Repeats.NONE).takeIf { it in Repeats.looks } ?: Repeats.NONE)
    fun effects(e: TextEffects) = JSONObject().put("fadeInMs", e.fadeInMs).put("fadeOutMs",e.fadeOutMs)
        .put("strokeWidth",e.strokeWidth.toDouble()).put("strokeColor",e.strokeColor)
        .put("shadowRadius",e.shadowRadius.toDouble()).put("shadowDx",e.shadowDx.toDouble()).put("shadowDy",e.shadowDy.toDouble()).put("shadowColor",e.shadowColor)
        .put("entrance",e.entrance).put("entranceDurationMs",e.entranceDurationMs).put("wordStyle",e.wordStyle).put("wordColor",e.wordColor).around(e.edges)
    fun effects(j:JSONObject) = TextEffects(
        fadeInMs=j.number("fadeInMs",0).toLong(), fadeOutMs=j.number("fadeOutMs",0).toLong(),
        strokeWidth=j.number("strokeWidth",0).toFloat(),strokeColor=j.number("strokeColor",0xFF000000).toLong(),
        shadowRadius=j.number("shadowRadius",0).toFloat(),shadowDx=j.number("shadowDx",2).toFloat(),shadowDy=j.number("shadowDy",2).toFloat(),shadowColor=j.number("shadowColor",0xCC000000).toLong(),
        
        // An effect of a later version is left out, and the rest of the project stays as it is.
        entrance=j.string("entrance","none").takeIf { it in TextEffects.entrances } ?: "none",entranceDurationMs=j.number("entranceDurationMs",350).toLong(),
        wordStyle=j.string("wordStyle","none").takeIf { it in TextEffects.wordStyles } ?: "none",wordColor=j.number("wordColor",0xFFE6C27DL).toLong(),
        strokeSoftness=j.number("strokeSoftness",0).toFloat(),shadowStrength=j.number("shadowStrength",1).toFloat(),shadowSpread=j.number("shadowSpread",0).toFloat(),
        ground=j.optJSONObject("ground")?.let { Ground(it.string("kind",Ground.NONE).takeIf { kind -> kind in Ground.kinds } ?: Ground.NONE,it.number("color",0xFF000000L).toLong(),it.number("strength",.5).toFloat(),it.number("round",.5).toFloat(),it.number("room",1).toFloat()) } ?: Ground())
    private fun JSONObject.around(e:LetterEdges) = put("strokeSoftness",e.strokeSoftness.toDouble()).put("shadowStrength",e.shadowStrength.toDouble()).put("shadowSpread",e.shadowSpread.toDouble())
        .put("ground",JSONObject().put("kind",e.ground.kind).put("color",e.ground.color).put("strength",e.ground.strength.toDouble()).put("round",e.ground.round.toDouble()).put("room",e.ground.room.toDouble()))
    fun background(b:BackgroundSettings) = JSONObject().put("cropLeft",b.cropLeft.toDouble()).put("cropTop",b.cropTop.toDouble()).put("cropRight",b.cropRight.toDouble()).put("cropBottom",b.cropBottom.toDouble())
        .put("scale",b.scale.toDouble()).put("offsetX",b.offsetX.toDouble()).put("offsetY",b.offsetY.toDouble()).put("rotationDegrees",b.rotationDegrees).put("mirrorX",b.mirrorX).put("fit",b.fit)
        .put("videoStartMs",b.videoStartMs).put("videoEndMs",b.videoEndMs ?: JSONObject.NULL).put("videoMuted",b.videoMuted).put("videoVolume",b.videoVolume.toDouble()).put("videoLoop",b.videoLoop).put("scene",b.scene).put("air",b.air).put("moving",b.moving).put("dim",b.dim.toDouble()).put("soft",b.soft.toDouble())
        .put("light",b.light.toDouble()).put("contrast",b.contrast.toDouble()).put("colour",b.colour.toDouble()).put("warmth",b.warmth.toDouble()).put("edges",b.edges.toDouble()).put("grain",b.grain.toDouble()).put("camera",b.camera).put("reach",b.reach.toDouble())
    fun background(j:JSONObject) = BackgroundSettings(
        cropLeft=j.number("cropLeft",0).toFloat(),cropTop=j.number("cropTop",0).toFloat(),cropRight=j.number("cropRight",1).toFloat(),cropBottom=j.number("cropBottom",1).toFloat(),
        scale=j.number("scale",1).toFloat(),offsetX=j.number("offsetX",0).toFloat(),offsetY=j.number("offsetY",0).toFloat(),rotationDegrees=j.number("rotationDegrees",0).toInt(),mirrorX=j.bool("mirrorX",false),fit=j.string("fit","cover"),
        videoStartMs=j.number("videoStartMs",0).toLong(),videoEndMs=if(j.isNull("videoEndMs"))null else j.number("videoEndMs",0).toLong(),videoMuted=j.bool("videoMuted",true),videoVolume=j.number("videoVolume",1).toFloat(),videoLoop=j.bool("videoLoop",true),
        scene=j.string("scene","none"),moving=j.bool("moving",false),dim=j.number("dim",0).toFloat(),soft=j.number("soft",0).toFloat(),air=j.string("air","none"),
        light=j.number("light",0).toFloat(),contrast=j.number("contrast",0).toFloat(),colour=j.number("colour",0).toFloat(),warmth=j.number("warmth",0).toFloat(),edges=j.number("edges",0).toFloat(),grain=j.number("grain",0).toFloat(),
        camera=j.string("camera",CameraWay.IN).takeIf { it in CameraWay.all } ?: CameraWay.IN,reach=j.number("reach",.5).toFloat())
    fun metadata(m:MetadataDisplay) = JSONObject().put("showSurah",m.showSurah).put("showAyah",m.showAyah).put("showPage",m.showPage).put("showJuz",m.showJuz).put("showHizb",m.showHizb).put("showRub",m.showRub).put("showRuku",m.showRuku).put("showManzil",m.showManzil).put("showTranslationReference",m.showTranslationReference)
        .put("showReciter",m.showReciter).put("reciterTitled",m.reciterTitled).put("reciterPosition",m.reciterPosition).put("reciterX",m.reciterX.toDouble()).put("reciterY",m.reciterY.toDouble()).put("reciterFontSize",m.reciterFontSize.toDouble())
        .put("pinned",JSONArray(m.pinned.sorted())).put("edges",JSONObject().apply { m.edges.forEach { (part,edge) -> put(part,edges(edge)) } }).put("colors",JSONObject().apply { m.colors.forEach { (part,color) -> put(part,color) } }).put("shapes",JSONObject().apply { m.shapes.forEach { (part,s) -> put(part,shape(s)) } })
        .put("places",JSONObject().apply { m.places.forEach { (part,p) -> put(part,JSONObject().put("position",p.position).put("x",p.x.toDouble()).put("y",p.y.toDouble()).put("size",p.size.toDouble())) } }).put("detailsPosition",m.detailsPosition).put("detailsFrom",m.detailsFrom ?: JSONObject.NULL).put("reciterFrom",m.reciterFrom ?: JSONObject.NULL).put("dividerFrom",m.dividerFrom ?: JSONObject.NULL).put("showDivider",m.showDivider)
        .put("periods",JSONObject().apply { m.periods.forEach { (part,p) -> put(part,JSONObject().put("kind",p.kind).put("startMs",p.startMs).put("endMs",p.endMs)) } }).put("metadataX",m.metadataX.toDouble()).put("metadataY",m.metadataY.toDouble()).put("metadataFontSize",m.metadataFontSize.toDouble()).put("metadataColor",m.metadataColor)
        .put("showLatin",m.showLatin).put("kept",JSONArray(m.kept.sorted())).put("arrangement",m.arrangement).put("formats",JSONObject().apply { m.formats.forEach { (part,format) -> put(part,format) } })
    fun edges(e:LetterEdges) = JSONObject().put("strokeWidth",e.strokeWidth.toDouble()).put("strokeColor",e.strokeColor)
        .put("shadowRadius",e.shadowRadius.toDouble()).put("shadowDx",e.shadowDx.toDouble()).put("shadowDy",e.shadowDy.toDouble()).put("shadowColor",e.shadowColor).around(e)
    fun edges(j:JSONObject):LetterEdges = effects(j).edges
    fun shape(s:LetterShape) = JSONObject().put("font",s.font).put("weight",s.weight.toDouble()).put("width",s.width.toDouble()).put("slant",s.slant.toDouble()).put("turn",s.turn.toDouble())
        .put("strength",s.strength.toDouble()).put("words",s.words.toDouble()).put("lines",s.lines.toDouble()).put("brackets",s.brackets)
    /** A font or a bracket of a later version is left out, and the rest stays. */
    fun shape(j:JSONObject) = LetterShape(j.string("font","").takeIf(LabelFonts::known) ?: "",j.number("weight",0).toFloat(),j.number("width",1).toFloat(),j.number("slant",0).toFloat(),j.number("turn",0).toFloat(),
        j.number("strength",1).toFloat(),j.number("words",0).toFloat(),j.number("lines",1).toFloat(),j.string("brackets",LetterShape.NONE).takeIf { it in LetterShape.ALL } ?: LetterShape.NONE)
    fun metadata(j:JSONObject) = MetadataDisplay(j.bool("showSurah",true),j.bool("showAyah",true),j.bool("showPage",false),j.bool("showJuz",false),j.bool("showHizb",false),j.bool("showRub",false),j.bool("showRuku",false),j.bool("showManzil",false),j.bool("showTranslationReference",true),
        showReciter=j.bool("showReciter",false),reciterTitled=j.bool("reciterTitled",true),reciterPosition=j.string("reciterPosition","with-metadata"),reciterX=j.number("reciterX",.5).toFloat(),reciterY=j.number("reciterY",.1).toFloat(),reciterFontSize=j.number("reciterFontSize",14).toFloat(),
        edges=(j.optJSONObject("edges") ?: JSONObject()).let { all -> all.keys().asSequence().filter { it in SceneParts.edged }.associateWith { edges(all.getJSONObject(it)) } },
        colors=(j.optJSONObject("colors") ?: JSONObject()).let { all -> all.keys().asSequence().filter { it in SceneParts.coloured }.associateWith { all.number(it,0xFFF8F3E8L).toLong() } },
        shapes=(j.optJSONObject("shapes") ?: JSONObject()).let { all -> all.keys().asSequence().filter { it in SceneParts.lettered }.associateWith { shape(all.getJSONObject(it)) } },
        places=(j.optJSONObject("places") ?: JSONObject()).let { all -> all.keys().asSequence().filter { it in SceneParts.placed }.associateWith { part -> all.getJSONObject(part).let { PartPlace(it.string("position",PartPlace.CUSTOM),it.number("x",.5).toFloat(),it.number("y",.12).toFloat(),it.number("size",14).toFloat()) } } },
        pinned=pinned(j),detailsPosition=j.string("detailsPosition",if(!j.has("pinned") && j.bool("keepVisible",false))"custom" else "with-verse"),
        detailsFrom=j.optString("detailsFrom").takeIf { !j.isNull("detailsFrom") && it.isNotEmpty() },reciterFrom=j.optString("reciterFrom").takeIf { !j.isNull("reciterFrom") && it.isNotEmpty() },
        dividerFrom=j.optString("dividerFrom").takeIf { !j.isNull("dividerFrom") && it.isNotEmpty() },showDivider=j.bool("showDivider",true),periods=periods(j),metadataX=j.number("metadataX",.5).toFloat(),metadataY=j.number("metadataY",.86).toFloat(),metadataFontSize=j.number("metadataFontSize",14).toFloat(),metadataColor=j.number("metadataColor",0xFFF8F3E8L).toLong(),
        showLatin=j.bool("showLatin",false),kept=j.optJSONArray("kept")?.let { list -> (0 until list.length()).map { list.getString(it) }.filterTo(sortedSetOf()) { it in SceneParts.all } }.orEmpty(),arrangement=j.string("arrangement",""),formats=(j.optJSONObject("formats") ?: JSONObject()).let { all -> all.keys().asSequence().associateWith { all.optString(it) }.filter { (part,format) -> format.isNotEmpty() && format in PartFormat.of(part) } })
    /** Before each thing was pinned by itself, one switch kept the details and the name at their own place, and a name in a corner always stood still. */
    /** Before a pinned thing had a time of its own, it was there from the beginning of the film to its end. */
    private fun periods(j:JSONObject):Map<String,PinPeriod> = j.optJSONObject("periods")?.let { all -> all.keys().asSequence().filter { it in SceneParts.all }.associateWith { part ->
        all.getJSONObject(part).let { PinPeriod(it.string("kind",PinPeriod.RECITATION),it.number("startMs",0).toLong(),it.number("endMs",0).toLong()) } }.filterValues { it.kind in PinPeriod.kinds } }
        ?: pinned(j).associateWith { PinPeriod(PinPeriod.FILM) }
    private fun pinned(j:JSONObject):Set<String> = j.optJSONArray("pinned")?.let { list -> (0 until list.length()).map { list.getString(it) }.filterTo(mutableSetOf()) { it in SceneParts.all } }
        ?: buildSet { if(j.bool("keepVisible",false))addAll(SceneParts.details + SceneParts.RECITER); if(j.string("reciterPosition","with-metadata")!="with-metadata")add(SceneParts.RECITER) }
    private fun JSONObject.number(k:String,d:Number):Number {
        if(!has(k))return d
        val v=get(k); require(v is Number && v.toDouble().isFinite()) { "Invalid number: $k" }; return v
    }
    private fun JSONObject.bool(k:String,d:Boolean):Boolean { if(!has(k))return d;return (get(k) as? Boolean) ?: error("Invalid boolean: $k") }
    private fun JSONObject.string(k:String,d:String):String { if(!has(k))return d; return (get(k) as? String) ?: error("Invalid string: $k") }
}
