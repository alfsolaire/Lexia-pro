package com.lexia.player.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import kotlin.concurrent.thread

/**
 * Horloge d'un flux MPEG-TS : lit les repères de temps (PCR) au passage pour savoir à quel octet correspond quelle seconde.
 * Commence à [startMs] au premier repère. Testé sur la JVM (src/test).
 */
class TsClock(startMs: Long = 0) {
    var timeMs = startMs
        private set

    /** Vrai dès qu'un repère a été lu : c'est bien du MPEG-TS, on peut y revenir en arrière. */
    var started = false
        private set
    private var pid = -1
    private var last = 0L
    private var lastWall = 0L
    private var synced = false
    private val head = ByteArray(HEAD)
    private var inPacket = 0

    /** [position] : place dans le flux du premier des [length] octets. [onTime] reçoit chaque repère : temps, début du paquet. */
    fun feed(data: ByteArray, length: Int, position: Long, wallMs: Long, onTime: (Long, Long) -> Unit) {
        var i = 0
        while (i < length) {
            if (!synced) {
                i = findPacket(data, i, length)
                if (i < 0) return
                synced = true
                inPacket = 0
            }
            if (inPacket == 0 && data[i] != SYNC) {
                synced = false
                continue
            }
            val start = position + i - inPacket
            val n = minOf(PACKET - inPacket, length - i)
            for (k in 0 until n) {
                if (inPacket + k >= HEAD) break
                head[inPacket + k] = data[i + k]
            }
            val before = inPacket
            inPacket += n
            i += n
            if (before < HEAD && inPacket >= HEAD) read(start, wallMs, onTime)
            if (inPacket == PACKET) inPacket = 0
        }
    }

    private fun findPacket(data: ByteArray, from: Int, length: Int): Int {
        var i = from
        while (i + 2 * PACKET < length) {
            if (data[i] == SYNC && data[i + PACKET] == SYNC && data[i + 2 * PACKET] == SYNC) return i
            i++
        }
        return -1
    }

    private fun b(i: Int) = head[i].toLong() and 0xFF

    private fun read(start: Long, wallMs: Long, onTime: (Long, Long) -> Unit) {
        if (b(3) and 0x20 == 0L || b(4) < 7 || b(5) and 0x10 == 0L) return
        val from = (((b(1) and 0x1F) shl 8) or b(2)).toInt()
        val base = (b(6) shl 25) or (b(7) shl 17) or (b(8) shl 9) or (b(9) shl 1) or (b(10) shr 7)
        if (started) {
            // Une seule horloge suivie ; une autre ne prend le relais que si la première s'est tue.
            if (from != pid && wallMs - lastWall < 3_000) return
            val step = (base - last) and 0x1FFFFFFFFL
            // Saut du compteur (publicité, nouveau programme) : on se fie au temps réellement passé.
            timeMs += if (from == pid && step < MAX_STEP) step / 90 else (wallMs - lastWall).coerceIn(0, 5_000)
        }
        // Le reste de la division est gardé : sans lui, l'horloge retarderait peu à peu.
        last = if (started && from == pid && ((base - last) and 0x1FFFFFFFFL) < MAX_STEP) base - ((base - last) and 0x1FFFFFFFFL) % 90 else base
        started = true
        pid = from
        lastWall = wallMs
        onTime(timeMs, start)
    }

    private companion object {
        const val PACKET = 188
        const val HEAD = 11
        const val SYNC: Byte = 0x47
        const val MAX_STEP = 5L * 90_000
    }
}

/**
 * Les dernières minutes de la chaîne regardée, dans un fichier qui tourne en rond : le plus ancien est effacé par le plus récent.
 * Une seule connexion : ce qui arrive du serveur est écrit ici, et le lecteur lit ici, au direct ou plus en arrière.
 */
@OptIn(UnstableApi::class)
class LiveBuffer(private val file: File, private val capacity: Long, private val margin: Long = MARGIN) {
    private val lock = Object()
    private val out = RandomAccessFile(file, "rw")
    private var written = 0L

    /** Reprises de la connexion : place dans le fichier et moment. Le lecteur ne peut pas enjamber une coupure d'une traite. */
    private val cuts = ArrayDeque<LongArray>()
    private var readerAt = 0L

    /** Place demandée par [locate], gardée jusqu'à l'ouverture de la relecture ; -1 : aucune. */
    private var reserved = -1L
    private var reader = 0
    private var feed = 0
    private var finished = false
    private var failure: IOException? = null
    private var released = false
    private var clock = TsClock()
    private val times = ArrayDeque<LongArray>()

    /** Faux : pas de repères de temps (radio, autre format), on ne peut pas revenir en arrière. */
    val canRewind: Boolean get() = synchronized(lock) { times.isNotEmpty() }

    /** Moment où commence la connexion en cours. */
    var liveStartMs = 0L
        private set
        get() = synchronized(lock) { field }

    /** La chaîne arrive toujours. */
    val receiving: Boolean get() = synchronized(lock) { feed > 0 && !finished && !released }

    /** Moment le plus récent reçu, en millisecondes depuis l'ouverture. */
    val latestMs: Long get() = synchronized(lock) { clock.timeMs }

    /** Moment le plus ancien encore relisible. */
    val oldestMs: Long get() = synchronized(lock) { prune(); times.firstOrNull()?.get(0) ?: clock.timeMs }

    private fun oldest() = maxOf(0, written - capacity + margin)

    private fun prune() {
        val limit = oldest()
        while (times.size > 1 && times.first()[1] < limit) times.removeFirst()
        while (cuts.isNotEmpty() && cuts.first()[0] < limit) cuts.removeFirst()
    }

    /** Où reprendre pour revoir [timeMs] : temps exact et place dans le flux. */
    fun locate(timeMs: Long): Pair<Long, Long>? = synchronized(lock) {
        prune()
        val found = times.lastOrNull { it[0] <= timeMs } ?: times.firstOrNull() ?: return null
        // Réservé tout de suite : l'arrivée du direct ne doit pas effacer ce qu'on va relire.
        reserved = found[1]
        found[0] to found[1]
    }

    /** Ce qui suit la première coupure après [position], ou null : la relecture est arrivée au bout. */
    fun afterCut(position: Long): Pair<Long, Long>? = synchronized(lock) {
        val cut = cuts.firstOrNull { it[0] > position } ?: return null
        reserved = cut[0]
        cut[1] to cut[0]
    }

    /** Raccroche sans rien effacer : à faire avant de rappeler la chaîne (souvent une seule connexion permise). */
    fun hangUp() = synchronized(lock) {
        feed++
        finished = true
        lock.notifyAll()
    }

    /** Direct : ouvre la connexion comme d'habitude (mêmes erreurs), puis continue de la lire en arrière-plan. */
    fun live(network: DataSource.Factory): DataSource = Source(network, 0)

    /** Relecture à partir de [position] (voir [locate]) ; la connexion du direct continue de remplir le fichier. */
    fun replay(position: Long): DataSource = Source(null, position)

    fun release() = synchronized(lock) {
        if (released) return
        released = true
        feed++
        runCatching { out.close() }
        file.delete()
        lock.notifyAll()
    }

    private fun startFeed(upstream: DataSource): Long {
        val mine: Int
        val from: Long
        synchronized(lock) {
            if (released) {
                runCatching { upstream.close() }
                throw InterruptedIOException()
            }
            mine = ++feed
            // Reconnexion : ce qui précède reste relisible, mais n'est plus dans la continuité.
            liveStartMs = clock.timeMs
            clock = TsClock(liveStartMs)
            if (written > 0) cuts.addLast(longArrayOf(written, liveStartMs))
            finished = false
            failure = null
            from = written
            readerAt = written
            lock.notifyAll()
        }
        thread(name = "direct", isDaemon = true) {
            val chunk = ByteArray(32 * 1024)
            var problem: IOException? = null
            try {
                while (true) {
                    val n = upstream.read(chunk, 0, chunk.size)
                    if (n == C.RESULT_END_OF_INPUT) break
                    if (n > 0 && !store(chunk, n, mine)) break
                }
            } catch (e: IOException) {
                problem = e
            } catch (e: RuntimeException) {
                problem = IOException(e)
            } finally {
                runCatching { upstream.close() }
                synchronized(lock) {
                    if (feed == mine) {
                        failure = problem
                        finished = true
                        lock.notifyAll()
                    }
                }
            }
        }
        return from
    }

    /** Attend si l'on effacerait ce qui n'a pas encore été regardé (très longue pause). Faux : on n'a plus besoin de cette connexion. */
    private fun store(data: ByteArray, length: Int, mine: Int): Boolean = synchronized(lock) {
        while (feed == mine && written + length - (if (reserved >= 0) minOf(reserved, readerAt) else readerAt) > capacity - margin) lock.wait(1_000)
        if (feed != mine) return false
        try {
            var done = 0
            while (done < length) {
                val at = (written + done) % capacity
                val n = minOf((length - done).toLong(), capacity - at).toInt()
                out.seek(at)
                out.write(data, done, n)
                done += n
            }
        } catch (e: IOException) {
            // Plus de place : la suite se regarde sans retour en arrière, comme avant.
            unavailable = true
            throw e
        }
        clock.feed(data, length, written, System.nanoTime() / 1_000_000) { time, position ->
            if (times.isEmpty() || time - times.last()[0] >= INDEX_MS) times.addLast(longArrayOf(time, position))
        }
        written += length
        if (times.size % 64 == 0) prune()
        lock.notifyAll()
        true
    }

    private inner class Source(private val network: DataSource.Factory?, private val from: Long) : BaseDataSource(false) {
        private var input: RandomAccessFile? = null
        private var position = 0L
        private var me = -1
        private var address: Uri? = null
        private var headers: Map<String, List<String>> = emptyMap()
        private var opened = false

        override fun open(dataSpec: DataSpec): Long {
            transferInitializing(dataSpec)
            address = dataSpec.uri
            var length = C.LENGTH_UNSET.toLong()
            if (network != null) {
                hangUp()
                val upstream = network.createDataSource()
                try {
                    length = upstream.open(dataSpec)
                } catch (e: IOException) {
                    runCatching { upstream.close() }
                    throw e
                }
                address = upstream.uri ?: dataSpec.uri
                headers = upstream.responseHeaders
                position = startFeed(upstream)
            } else {
                position = from + dataSpec.position
            }
            synchronized(lock) {
                if (released) throw InterruptedIOException()
                input = RandomAccessFile(file, "r")
                me = ++reader
                readerAt = position
                reserved = -1
            }
            opened = true
            transferStarted(dataSpec)
            return length
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            val f = input ?: return C.RESULT_END_OF_INPUT
            synchronized(lock) {
                while (true) {
                    if (released || reader != me) throw InterruptedIOException()
                    if (network == null && cuts.any { it[0] > from && it[0] <= position }) return C.RESULT_END_OF_INPUT
                    if (written > position) break
                    if (finished) {
                        val e = failure
                        if (e != null && network != null) throw e
                        return C.RESULT_END_OF_INPUT
                    }
                    try {
                        lock.wait(1_000)
                    } catch (e: InterruptedException) {
                        throw InterruptedIOException()
                    }
                }
                val at = position % capacity
                val cut = if (network == null) cuts.firstOrNull { it[0] > position }?.get(0) ?: Long.MAX_VALUE else Long.MAX_VALUE
                val n = minOf(minOf(length.toLong(), written - position, capacity - at), cut - position).toInt()
                f.seek(at)
                f.readFully(buffer, offset, n)
                position += n
                readerAt = position
                lock.notifyAll()
                bytesTransferred(n)
                return n
            }
        }

        override fun getUri(): Uri? = address
        override fun getResponseHeaders(): Map<String, List<String>> = headers

        override fun close() {
            runCatching { input?.close() }
            input = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    companion object {
        private const val MARGIN = 4L * 1024 * 1024
        private const val INDEX_MS = 250L
        private const val MAX_BYTES = 1536L * 1024 * 1024
        private const val MIN_BYTES = 100L * 1024 * 1024

        /** Place toujours laissée libre : en dessous, Android prévient que la mémoire est pleine. */
        private const val KEEP_FREE = 700L * 1024 * 1024
        private const val PREFIX = "direct-"

        /** L'écriture a échoué : on ne réessaie pas avant la prochaine ouverture de l'appli. */
        @Volatile private var unavailable = false

        /** Taille à donner au fichier, ou zéro s'il n'y a pas assez de place. */
        fun sizeFor(usable: Long): Long = minOf(MAX_BYTES, usable - KEEP_FREE).takeIf { it >= MIN_BYTES } ?: 0

        /** Efface ce qu'un arrêt brutal de l'appli aurait laissé. */
        fun clean(folder: File) {
            folder.listFiles { f -> f.name.startsWith(PREFIX) }?.forEach { it.delete() }
        }

        /** Null : pas assez de place, la chaîne se regarde sans retour en arrière. */
        fun create(folder: File): LiveBuffer? {
            if (unavailable) return null
            clean(folder)
            val size = sizeFor(folder.usableSpace)
            if (size == 0L) return null
            return runCatching { LiveBuffer(File(folder, "$PREFIX${System.nanoTime()}.ts"), size) }.getOrNull()
        }
    }
}
