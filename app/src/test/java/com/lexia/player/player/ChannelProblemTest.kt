package com.lexia.player.player

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelProblemTest {
    @Test fun reponse_du_serveur() {
        val bad = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        for ((http, problem) in listOf(
            403 to ChannelProblem.BLOCKED, 451 to ChannelProblem.BLOCKED, 404 to ChannelProblem.GONE,
            458 to ChannelProblem.TOO_MANY, 502 to ChannelProblem.SERVER_ERROR,
        )) assertEquals("HTTP $http", problem, ChannelProblem.of(bad, http))
    }

    @Test fun reseau() {
        val failed = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
        assertEquals(ChannelProblem.UNREACHABLE, ChannelProblem.of(failed))
        assertEquals(ChannelProblem.UNREACHABLE, ChannelProblem.of(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
        assertEquals(ChannelProblem.HOST_NOT_FOUND, ChannelProblem.of(failed, unknownHost = true))
        assertEquals(ChannelProblem.CERTIFICATE, ChannelProblem.of(failed, ssl = true))
    }

    @Test fun contenu() {
        for ((code, problem) in listOf(
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE to ChannelProblem.NOT_VIDEO,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED to ChannelProblem.NOT_VIDEO,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED to ChannelProblem.NOT_VIDEO,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED to ChannelProblem.FORMAT,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED to ChannelProblem.FORMAT,
            PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED to ChannelProblem.PROTECTED,
            PlaybackException.ERROR_CODE_UNSPECIFIED to ChannelProblem.UNKNOWN,
        )) assertEquals("$code", problem, ChannelProblem.of(code))
    }
}
