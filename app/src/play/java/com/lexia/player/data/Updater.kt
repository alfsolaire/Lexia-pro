package com.lexia.player.data

import android.content.Context
import java.io.File

/**
 * Version Google Play : pas de mise à jour automatique par APK (interdit par Google Play,
 * qui distribue lui-même les mises à jour). Même interface que la version « direct ».
 */
object Updater {
    data class Release(val versionCode: Int, val versionName: String)

    val enabled: Boolean get() = false

    suspend fun check(): Release? = null

    suspend fun download(context: Context, onProgress: (Int) -> Unit): File =
        throw UnsupportedOperationException()

    fun canInstall(context: Context): Boolean = false

    fun openInstallPermission(context: Context) = Unit

    fun install(context: Context, apk: File) = Unit
}
