package com.lexia.player.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import com.lexia.player.i18n.S
import java.net.URI
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/** Moyenne sur les dernières secondes d'un compteur qui ne fait que monter (octets reçus, images affichées). */
class RateMeter(private val windowMs: Long) {
    private val samples = ArrayDeque<Pair<Long, Long>>()

    /** Valeur par seconde, ou null tant qu'on n'a pas assez mesuré. */
    fun add(timeMs: Long, total: Long): Double? {
        if (samples.isNotEmpty() && total < samples.last().second) samples.clear() // nouveau décodeur : compteur remis à zéro
        samples.addLast(timeMs to total)
        while (samples.size > 2 && timeMs - samples[1].first >= windowMs) samples.removeFirst()
        val elapsed = timeMs - samples.first().first
        return if (elapsed < 900) null else (total - samples.first().second) * 1000.0 / elapsed
    }

    fun reset() = samples.clear()
}

/** « ⓘ Infos du flux » (1.15.0) : ce que la chaîne envoie vraiment. */
@OptIn(UnstableApi::class)
class StreamInfo : TransferListener {
    private val bytes = AtomicLong()
    private val rate = RateMeter(10_000)
    private val frames = RateMeter(5_000)

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        bytes.addAndGet(bytesTransferred.toLong())
    }

    fun reset() {
        rate.reset()
        frames.reset()
    }

    /** À appeler une fois par seconde. */
    fun text(player: ExoPlayer, name: String, url: String, nowMs: Long): String {
        val video = player.videoFormat
        val audio = player.audioFormat
        val counters = player.videoDecoderCounters?.also { it.ensureUpdated() }
        val perSecond = rate.add(nowMs, bytes.get())
        val shown = counters?.let { frames.add(nowMs, it.renderedOutputBufferCount.toLong()) }
        val lines = mutableListOf<Pair<String, String?>>()
        lines += S.infoPicture to video?.let { picture(it.width, it.height) }
        lines += S.infoFps to (video?.frameRate?.takeIf { it > 0 }?.toDouble() ?: shown?.takeIf { it >= 1 })?.let { "%.0f".format(Locale.ROOT, it) }
        lines += S.infoVideo to video?.let { listOfNotNull(codec(it.sampleMimeType, it.codecs), hdr(it)).joinToString("  ·  ") }
        lines += S.infoAudio to audio?.let {
            listOfNotNull(codec(it.sampleMimeType, it.codecs), channels(it.channelCount), it.sampleRate.takeIf { r -> r > 0 }?.let { r -> "${r / 1000.0} kHz".replace(".0 ", " ") })
                .joinToString("  ·  ")
        }
        lines += S.infoRate to perSecond?.takeIf { it > 0 }?.let { megabits(it * 8) }
        lines += S.infoBuffer to "${player.totalBufferedDuration / 1000} s"
        lines += S.infoLost to counters?.droppedBufferCount?.toString()
        lines += S.infoSource to source(url)
        return "ⓘ  ${S.streamInfo}\n$name\n\n" + lines.joinToString("\n") { (label, value) -> "$label :  ${value?.ifEmpty { null } ?: "—"}" } +
            "\n\n${S.infoClose}"
    }

    private fun hdr(format: Format): String? = when (format.colorInfo?.colorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> "HDR10"
        C.COLOR_TRANSFER_HLG -> "HDR HLG"
        else -> null
    }

    companion object {
        fun picture(width: Int, height: Int): String? {
            if (width <= 0 || height <= 0) return null
            val quality = when {
                width >= 3000 || height >= 2000 -> "4K"
                width >= 1900 || height >= 1000 -> "Full HD"
                width >= 1200 || height >= 700 -> "HD"
                else -> "SD"
            }
            return "$width × $height  ($quality)"
        }

        fun codec(mime: String?, codecs: String?): String? = when (mime) {
            null -> null
            "video/avc" -> "H.264"
            "video/hevc" -> "H.265 (HEVC)"
            "video/av01" -> "AV1"
            "video/mpeg2" -> "MPEG-2"
            "video/mp4v-es" -> "MPEG-4"
            "video/x-vnd.on2.vp9" -> "VP9"
            "video/dolby-vision" -> "Dolby Vision"
            "audio/mp4a-latm" -> if (codecs.orEmpty().startsWith("mp4a.40.5") || codecs.orEmpty().startsWith("mp4a.40.29")) "HE-AAC" else "AAC"
            "audio/mpeg" -> "MP3"
            "audio/mpeg-L2" -> "MP2"
            "audio/ac3" -> "Dolby Digital (AC-3)"
            "audio/eac3", "audio/eac3-joc" -> "Dolby Digital+ (E-AC-3)"
            "audio/opus" -> "Opus"
            else -> mime.substringAfter('/').uppercase(Locale.ROOT)
        }

        fun channels(count: Int): String? = when {
            count <= 0 -> null
            count == 1 -> "mono"
            count == 2 -> S.infoStereo
            count == 6 -> "5.1"
            count == 8 -> "7.1"
            else -> "$count ch"
        }

        fun megabits(bitsPerSecond: Double): String =
            if (bitsPerSecond >= 1_000_000) "%.1f Mb/s".format(Locale.ROOT, bitsPerSecond / 1_000_000)
            else "%.0f kb/s".format(Locale.ROOT, bitsPerSecond / 1000)

        /** Type de flux et nom du serveur seulement : l'adresse complète contient l'identifiant et le mot de passe de l'abonnement. */
        fun source(url: String): String {
            val uri = runCatching { URI(url) }.getOrNull()
            val path = (uri?.path ?: url.substringBefore('?')).lowercase(Locale.ROOT)
            val kind = when {
                path.endsWith(".m3u8") -> "HLS"
                path.endsWith(".mpd") -> "DASH"
                path.endsWith(".ts") -> "MPEG-TS"
                path.substringAfterLast('/').contains('.') -> path.substringAfterLast('.').uppercase(Locale.ROOT).take(5)
                else -> null
            }
            return listOfNotNull(kind, uri?.host).joinToString("  ·  ")
        }
    }
}
