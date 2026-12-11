package fr.benplex.flexin.data

import java.util.Locale

// Mise en forme des pistes Jellyfin : pastilles de qualité, libellés lisibles et tri (VF en premier).

private val frCodes = setOf("fre", "fra", "fr")

/** Nom de langue en français à partir du code Jellyfin (« fre », « eng »…). */
fun languageName(code: String?): String {
    val c = code?.lowercase()?.takeIf { it.isNotBlank() && it != "und" } ?: return "Langue inconnue"
    val known = mapOf(
        "fre" to "Français", "fra" to "Français", "fr" to "Français",
        "eng" to "Anglais", "en" to "Anglais",
        "spa" to "Espagnol", "ger" to "Allemand", "deu" to "Allemand",
        "ita" to "Italien", "jpn" to "Japonais", "kor" to "Coréen",
        "chi" to "Chinois", "zho" to "Chinois", "por" to "Portugais",
        "dut" to "Néerlandais", "nld" to "Néerlandais", "rus" to "Russe", "ara" to "Arabe",
    )
    known[c]?.let { return it }
    val name = Locale(c).getDisplayLanguage(Locale.FRENCH)
    return if (name.isBlank() || name.equals(c, true)) c.uppercase() else name.replaceFirstChar { it.uppercase() }
}

fun isFrench(code: String?) = code?.lowercase() in frCodes

/** Codec audio lisible, avec Atmos et DTS:X repérés dans le profil ou le titre. */
fun audioCodecLabel(s: MediaStream): String {
    val hint = "${s.profile.orEmpty()} ${s.displayTitle.orEmpty()} ${s.title.orEmpty()}"
    val atmos = hint.contains("atmos", true)
    val base = when (s.codec?.lowercase()) {
        "truehd" -> "TrueHD"
        "eac3" -> "Dolby Digital+"
        "ac3" -> "Dolby Digital"
        "dts" -> when {
            hint.contains("DTS:X", true) || hint.contains("DTS-X", true) -> "DTS:X"
            hint.contains("MA", false) || hint.contains("HD", false) -> "DTS-HD MA"
            else -> "DTS"
        }
        "aac" -> "AAC"
        "flac" -> "FLAC"
        "opus" -> "Opus"
        "mp3" -> "MP3"
        null -> "Audio"
        else -> s.codec.uppercase()
    }
    return if (atmos && !base.contains("Atmos")) "$base Atmos" else base
}

fun channelsLabel(ch: Int?): String? = when (ch) {
    null, 0 -> null
    1 -> "Mono"
    2 -> "Stéréo"
    6 -> "5.1"
    7 -> "6.1"
    8 -> "7.1"
    else -> "$ch canaux"
}

fun resolutionLabel(w: Int?, h: Int?): String? {
    val width = w ?: 0
    val height = h ?: 0
    return when {
        width >= 3200 || height >= 2000 -> "4K"
        width >= 1800 || height >= 1000 -> "1080p"
        width >= 1200 || height >= 700 -> "720p"
        width > 0 -> "SD"
        else -> null
    }
}

/** HDR lisible : Dolby Vision, HDR10, HDR10+, HLG (rien pour le SDR). */
fun rangeLabels(s: MediaStream): List<String> {
    val r = s.videoRangeType.orEmpty()
    return buildList {
        if (r.startsWith("DOVI")) add("Dolby Vision")
        when {
            r.contains("HDR10Plus", true) -> add("HDR10+")
            r.contains("HDR10", true) -> add("HDR10")
            r.contains("HLG", true) -> add("HLG")
        }
    }
}

fun videoCodecLabel(codec: String?) = when (codec?.lowercase()) {
    "hevc", "h265" -> "HEVC"
    "h264", "avc" -> "H.264"
    "av1" -> "AV1"
    "vp9" -> "VP9"
    "mpeg2video" -> "MPEG-2"
    null -> null
    else -> codec.uppercase()
}

/** Tri des pistes : français d'abord, puis celle par défaut, puis les autres par langue. */
fun List<MediaStream>.sortedForDisplay(): List<MediaStream> =
    sortedWith(compareBy<MediaStream>({ !isFrench(it.language) }, { !it.isDefault }, { languageName(it.language) }, { it.index }))

/** « Français (VFF) · TrueHD Atmos 7.1 » */
fun audioLabel(s: MediaStream): String {
    val tag = s.title?.takeIf { it.isNotBlank() && it.length <= 24 && !it.contains(" - ") }
    val lang = languageName(s.language) + (tag?.let { " ($it)" } ?: "")
    return listOfNotNull(lang, listOfNotNull(audioCodecLabel(s), channelsLabel(s.channels)).joinToString(" ")).joinToString(" · ")
}

/** « Français · forcés · PGS » */
fun subtitleLabel(s: MediaStream): String {
    val format = when (s.codec?.lowercase()) {
        "subrip", "srt" -> "SRT"
        "ass", "ssa" -> "ASS"
        "pgssub", "pgs" -> "PGS (image)"
        "dvdsub", "dvd_subtitle" -> "VobSub (image)"
        "mov_text" -> "Texte"
        else -> s.codec?.uppercase()
    }
    return listOfNotNull(
        languageName(s.language),
        "forcés".takeIf { s.isForced || s.title?.contains("forc", true) == true },
        "sourds et malentendants".takeIf { s.title?.contains("sdh", true) == true || s.title?.contains("malentendant", true) == true },
        format,
    ).joinToString(" · ")
}

/** Pastilles de la fiche : « 4K », « Dolby Vision », « HDR10 », « TrueHD Atmos 7.1 », « VF + VO ». */
fun techBadges(item: Item): List<String> {
    val streams = item.mediaSources.firstOrNull()?.streams.orEmpty()
    val video = streams.firstOrNull { it.type == "Video" }
    val audios = streams.filter { it.type == "Audio" }
    val bestAudio = audios.sortedForDisplay().firstOrNull()
    return buildList {
        if (item.isImax) add("IMAX")
        video?.let { v ->
            resolutionLabel(v.width, v.height)?.let(::add)
            addAll(rangeLabels(v))
        }
        bestAudio?.let { a -> add(listOfNotNull(audioCodecLabel(a), channelsLabel(a.channels)).joinToString(" ")) }
        val hasFr = audios.any { isFrench(it.language) }
        val hasOther = audios.any { !isFrench(it.language) && it.language != null }
        when {
            hasFr && hasOther -> add("VF + VO")
            hasFr -> add("VF")
            hasOther -> add("VO")
        }
    }
}

/** Infos techniques de la fiche, version courte : une ligne par rubrique. */
data class TechInfo(val video: String?, val audio: String?, val subtitles: String?, val file: String?)

/** Abréviations pour tenir sur une ligne : « Dolby Digital+ » → « DD+ ». */
private fun shortCodec(label: String) = label
    .replace("Dolby Digital+", "DD+")
    .replace("Dolby Digital", "DD")

fun techInfo(item: Item): TechInfo? {
    val src = item.mediaSources.firstOrNull() ?: return null
    val v = src.streams.firstOrNull { it.type == "Video" }
    // « 4K · HEVC 10 bits · Dolby Vision · 6,3 Mb/s » (une seule plage : la plus parlante)
    val video = v?.let {
        listOfNotNull(
            resolutionLabel(it.width, it.height),
            listOfNotNull(videoCodecLabel(it.codec), it.bitDepth?.takeIf { d -> d > 8 }?.let { d -> "$d bits" }).joinToString(" ").ifEmpty { null },
            rangeLabels(it).firstOrNull(),
            (it.bitRate ?: src.bitrate)?.let { b -> "%.1f Mb/s".format(Locale.FRENCH, b / 1_000_000.0) },
        ).joinToString(" · ")
    }
    // « Français (VFQ) DD+ 5.1 · Anglais DD+ Atmos 5.1 » : on ne garde de l'étiquette que VFF / VFQ / VFI
    val audio = src.streams.filter { it.type == "Audio" }.sortedForDisplay().joinToString(" · ") { s ->
        val variant = Regex("\\b(VFF|VFQ|VFI|VF2)\\b", RegexOption.IGNORE_CASE).find(s.title.orEmpty())?.value?.uppercase()
        val lang = languageName(s.language) + (variant?.let { " ($it)" } ?: "")
        listOfNotNull(lang, shortCodec(audioCodecLabel(s)), channelsLabel(s.channels)).joinToString(" ")
    }.ifEmpty { null }
    // « Français, Anglais » : juste les langues disponibles, sans le détail des pistes
    val subs = src.streams.filter { it.type == "Subtitle" }.sortedForDisplay()
        .map { languageName(it.language) }.distinct().joinToString(", ").ifEmpty { null }
    val file = listOfNotNull(
        src.container?.uppercase(),
        src.size?.let { "%.1f Go".format(Locale.FRENCH, it / 1_000_000_000.0) },
    ).joinToString(" · ").ifEmpty { null }
    return TechInfo(video, audio, subs, file)
}

// --- Choix « en un clic » sur la fiche : qualité et piste audio pour la prochaine lecture ---

/** Option de qualité : [maxHeight] null = fichier d'origine. */
data class QualityOption(val maxHeight: Int?, val label: String)

/** Option audio : [index] = index Jellyfin de la piste, [ordinal] = sa position parmi les pistes audio du fichier. */
data class AudioOption(val index: Int, val ordinal: Int, val label: String)

/** Qualités possibles pour ce fichier : l'original, puis 1080p et 720p si le fichier est plus grand. */
fun qualityOptions(item: Item): List<QualityOption> {
    val v = item.mediaSources.firstOrNull()?.streams?.firstOrNull { it.type == "Video" } ?: return emptyList()
    val h = v.height ?: return emptyList()
    return buildList {
        add(QualityOption(null, resolutionLabel(v.width, v.height) ?: "Originale"))
        if (h > 1100) add(QualityOption(1080, "1080p"))
        if (h > 740) add(QualityOption(720, "720p"))
    }
}

/** Pistes audio du fichier : « Français (VFQ) », « Anglais »… avec le format si deux pistes ont la même langue. */
fun audioOptions(item: Item): List<AudioOption> {
    val audios = item.mediaSources.firstOrNull()?.streams.orEmpty().filter { it.type == "Audio" }.sortedBy { it.index }
    val base = audios.map { s ->
        val variant = Regex("\\b(VFF|VFQ|VFI|VF2)\\b", RegexOption.IGNORE_CASE).find(s.title.orEmpty())?.value?.uppercase()
        languageName(s.language) + (variant?.let { " ($it)" } ?: "")
    }
    return audios.mapIndexed { i, s ->
        val label = if (base.count { it == base[i] } > 1) "${base[i]} ${audioCodecLabel(s).replace("Dolby Digital+", "DD+").replace("Dolby Digital", "DD")}" else base[i]
        AudioOption(s.index, i, label)
    }
}

/** Choix faits sur la fiche, lus une seule fois par le lecteur au lancement de cette vidéo. */
data class PlaybackChoice(val itemId: String, val maxHeight: Int?, val audio: AudioOption?)

object PlaybackChoices {
    var pending: PlaybackChoice? = null
    fun take(itemId: String): PlaybackChoice? = pending?.takeIf { it.itemId == itemId }.also { pending = null }
}
