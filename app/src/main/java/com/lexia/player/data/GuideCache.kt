package com.lexia.player.data

import android.content.Context
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Reçoit les émissions pendant la lecture du guide. */
interface GuideArchive {
    /** [keys] : même ensemble pour toutes les émissions d'une chaîne, qui se suivent. */
    fun add(keys: Set<String>, entry: EpgEntry)
}

/**
 * Dernier guide lu, gardé sur l'appareil (1.19.0) : l'appli rouverte le relit en un instant au lieu de retélécharger
 * et de réanalyser un fichier de 100 Mo. Dans le dossier que le système peut vider ; ni adresse ni identifiant dedans.
 * Testé sur la JVM (src/test) avec un dossier ordinaire.
 */
object GuideCache {
    /** Émissions gardées : assez pour ouvrir le guide le lendemain. */
    const val AHEAD_MS = 30 * 60 * 60 * 1000L

    /** Plus vieux, il lui manque trop de programmes : on attend le nouveau. */
    private const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
    private const val MAX_FILES = 6
    private const val VERSION = 1

    /** Dossier de cache de l'appli. Null : rien n'est gardé. */
    @Volatile var dir: File? = null

    fun init(context: Context) {
        if (dir == null) dir = File(context.cacheDir, "guide")
    }

    class Saved(val at: Long, val guide: Map<String, List<EpgEntry>>)

    /** Le nom du fichier ne révèle pas l'adresse du guide, qui contient souvent le mot de passe de l'abonnement. */
    private fun file(source: String): File? = dir?.let { d ->
        val hash = MessageDigest.getInstance("SHA-256").digest(source.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
        File(d, "$hash.guide")
    }

    fun has(source: String): Boolean = file(source)?.exists() == true

    /** Émissions des prochaines heures. Null : rien d'utilisable. */
    fun read(source: String, now: Long): Saved? {
        val file = file(source)?.takeIf { it.exists() } ?: return null
        return try {
            DataInputStream(BufferedInputStream(file.inputStream(), 64 * 1024)).use { read(it, now) }
        } catch (e: IOException) {
            file.delete()
            null
        }
    }

    private fun read(input: DataInputStream, now: Long): Saved? {
        if (input.readInt() != VERSION) throw IOException("version")
        val at = input.readLong()
        // Horloge reculée ou guide trop vieux : inutile.
        if (now - at !in 0..MAX_AGE_MS) return null
        val from = GuideGrid.base(now)
        val to = now + Xmltv.AHEAD_MS
        val guide = HashMap<String, MutableList<EpgEntry>>()
        var keys: List<String> = emptyList()
        while (true) {
            when (input.readUnsignedByte()) {
                END -> return if (guide.isEmpty()) null else Saved(at, Xmltv.sorted(guide))
                KEYS -> keys = List(input.readUnsignedShort()) { input.readUTF() }
                ENTRY -> {
                    val start = input.readLong()
                    val end = input.readLong()
                    if (end <= from || start >= to) {
                        repeat(2) { skip(input, input.readUnsignedShort()) }
                    } else {
                        val entry = EpgEntry(input.readUTF(), input.readUTF().ifEmpty { null }, start, end)
                        keys.forEach { guide.getOrPut(it) { ArrayList(8) }.add(entry) }
                    }
                }
                else -> throw IOException("format")
            }
        }
    }

    private fun skip(input: DataInputStream, count: Int) {
        var left = count
        while (left > 0) {
            val n = input.skipBytes(left)
            if (n <= 0) throw IOException("fin")
            left -= n
        }
    }

    /** Écrit le guide pendant qu'il est lu. À terminer par [Writer.keep] ou [Writer.drop]. Null : dossier indisponible. */
    fun writer(source: String, now: Long): Writer? {
        val file = file(source) ?: return null
        return try {
            file.parentFile?.mkdirs()
            Writer(file, now)
        } catch (e: IOException) {
            null
        }
    }

    /** Une panne d'écriture (mémoire de la télé pleine) n'empêche jamais d'afficher le guide. */
    class Writer internal constructor(private val file: File, now: Long) : GuideArchive {
        private val part = File(file.path + ".part")
        private val out = DataOutputStream(BufferedOutputStream(part.outputStream(), 64 * 1024))
        private var failed = false
        private var last: Set<String>? = null

        init {
            write { out.writeInt(VERSION); out.writeLong(now) }
        }

        private inline fun write(block: () -> Unit) {
            if (failed) return
            try { block() } catch (e: IOException) { failed = true }
        }

        override fun add(keys: Set<String>, entry: EpgEntry) = write {
            if (keys != last) {
                last = keys.toSet()
                out.writeByte(KEYS)
                out.writeShort(keys.size)
                keys.forEach { out.writeUTF(it) }
            }
            out.writeByte(ENTRY)
            out.writeLong(entry.start)
            out.writeLong(entry.end)
            out.writeUTF(entry.title)
            out.writeUTF(entry.description.orEmpty())
        }

        fun keep() {
            write { out.writeByte(END); out.flush() }
            runCatching { out.close() }.onFailure { failed = true }
            if (failed || !part.renameTo(file)) part.delete()
            // Anciennes sources : les fichiers les plus vieux s'en vont.
            file.parentFile?.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(MAX_FILES).forEach { it.delete() }
        }

        fun drop() {
            runCatching { out.close() }
            part.delete()
        }
    }

    /** « Actualiser les listes » : tout sera retéléchargé. */
    fun clear() {
        dir?.listFiles()?.forEach { it.delete() }
    }

    private const val END = 0
    private const val KEYS = 1
    private const val ENTRY = 2
}
