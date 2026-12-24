package com.lexia.player.player

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.datasource.HttpDataSource
import com.lexia.player.i18n.S
import com.lexia.player.ui.ErrorInfo
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Raison pour laquelle une chaîne (ou un film) ne s'ouvre pas. [of] est testé sur la JVM (src/test). */
enum class ChannelProblem {
    /** 404 / 410 : plus rien à cette adresse. */
    GONE,
    /** 401 / 403 / 451 : pays non autorisé, chaîne hors abonnement, identifiants. */
    BLOCKED,
    TOO_MANY, SERVER_ERROR, HOST_NOT_FOUND, UNREACHABLE, CERTIFICATE,
    /** Page internet (YouTube, Twitch…) ou réponse qui n'est pas une vidéo. */
    NOT_VIDEO,
    /** Image dans un format que cet appareil ne sait pas décoder. */
    FORMAT,
    /** Flux crypté (DRM). */
    PROTECTED,
    /** Toujours rien après [SLOW_MS]. */
    SLOW,
    UNKNOWN;

    /** Un nouvel essai immédiat peut suffire (serveur chargé, connexion précédente pas encore libérée). */
    val mayRecover: Boolean get() = this in setOf(BLOCKED, TOO_MANY, SERVER_ERROR, UNREACHABLE, UNKNOWN)

    fun info(code: String): ErrorInfo = when (this) {
        GONE -> ErrorInfo(S.problemGone, S.actionGone, code)
        BLOCKED -> ErrorInfo(S.problemBlocked, S.actionBlocked, code)
        TOO_MANY -> ErrorInfo(S.problemTooMany, S.actionTooMany, code)
        SERVER_ERROR -> ErrorInfo(S.problemServerError, S.actionServerError, code)
        HOST_NOT_FOUND -> ErrorInfo(S.problemHostNotFound, S.actionGone, code)
        UNREACHABLE -> ErrorInfo(S.problemUnreachable, S.actionUnreachable, code)
        CERTIFICATE -> ErrorInfo(S.problemCertificate, S.actionChannel, code)
        NOT_VIDEO -> ErrorInfo(S.problemNotVideo, S.actionNotVideo, code)
        FORMAT -> ErrorInfo(S.problemFormat, S.actionFormat, code)
        PROTECTED -> ErrorInfo(S.problemProtected, S.actionProtected, code)
        SLOW -> ErrorInfo(S.problemSlow, S.actionSlow, code)
        UNKNOWN -> ErrorInfo(S.problemChannel, S.actionChannel, code)
    }

    companion object {
        /** Attente avant d'expliquer qu'une chaîne ne démarre pas. */
        const val SLOW_MS = 20_000L

        fun of(errorCode: Int, http: Int? = null, unknownHost: Boolean = false, ssl: Boolean = false): ChannelProblem = when {
            http != null -> when (http) {
                401, 403, 451 -> BLOCKED
                404, 410 -> GONE
                429, 458, 509 -> TOO_MANY
                else -> SERVER_ERROR
            }
            ssl -> CERTIFICATE
            unknownHost -> HOST_NOT_FOUND
            errorCode == PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE -> NOT_VIDEO
            errorCode in 2000..2999 -> UNREACHABLE
            errorCode in 3000..3999 -> NOT_VIDEO
            errorCode in 4000..4999 -> FORMAT
            errorCode in 6000..6999 -> PROTECTED
            else -> UNKNOWN
        }

        /** Raison et code technique d'une erreur du lecteur. */
        fun of(error: PlaybackException): Pair<ChannelProblem, String> {
            val causes = generateSequence<Throwable>(error) { it.cause }.take(10).toList()
            val http = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
            val problem = of(error.errorCode, http, causes.any { it is UnknownHostException }, causes.any { it is SSLException })
            return problem to (if (http != null) "HTTP $http" else error.errorCodeName.removePrefix("ERROR_CODE_"))
        }

        /** Le flux contient une image, mais aucune que cet appareil sache lire (écran noir, parfois avec le son). */
        fun noReadableVideo(tracks: Tracks): Boolean =
            tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO } && !tracks.isTypeSupported(C.TRACK_TYPE_VIDEO, true)
    }
}
