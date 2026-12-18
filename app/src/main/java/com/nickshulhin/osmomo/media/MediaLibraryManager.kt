package com.nickshulhin.osmomo.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import com.nickshulhin.osmomo.osmosis.camera.CameraSession
import com.nickshulhin.osmomo.osmosis.camera.PathAddressing
import com.nickshulhin.osmomo.osmosis.core.CameraFile
import com.nickshulhin.osmomo.osmosis.core.EmbeddedJpeg
import com.nickshulhin.osmomo.osmosis.core.StorageRules
import com.nickshulhin.osmomo.osmosis.core.thumbUrlPath
import com.nickshulhin.osmomo.osmosis.core.urlPath
import com.nickshulhin.osmomo.osmosis.net.HttpClient
import com.nickshulhin.osmomo.osmosis.net.MediaDownloader
import java.util.concurrent.Executors

/**
 * Owns the camera media session used by the Media Library screen.
 *
 * The live-preview/control session and the media/offload session both use the camera's UDP datalink
 * and the camera's playback mode, so the caller stops the gimbal session before opening this manager
 * and reconnects it after [close].
 */
class MediaLibraryManager(
    context: Context,
    private val log: (String) -> Unit,
    private val listener: Listener,
) {
    interface Listener {
        fun onMediaLoading()
        fun onMediaFiles(files: List<CameraFile>, append: Boolean, moreAvailable: Boolean)
        fun onMediaStatus(message: String)
        fun onMediaError(message: String)
        fun onMediaDeleted(paths: Set<String>, status: Int)
        fun onMediaDownloadState(active: Boolean, message: String, progress: Float?)
        fun onMediaDownloadComplete(saved: Int, skipped: Int, failed: Int)
    }

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val http = HttpClient(CAMERA_IP) { message -> log(message) }
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "Osmomo-Media").apply { isDaemon = true }
    }
    private val downloadWorker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "Osmomo-Media-Download").apply { isDaemon = true }
    }
    private val thumbnailPool = Executors.newFixedThreadPool(4) { r ->
        Thread(r, "Osmomo-Media-Thumb").apply { isDaemon = true }
    }
    private val bitmapCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val storageForBit = HashMap<Int, Int>()

    @Volatile private var session: CameraSession? = null
    @Volatile private var loadingMore = false
    @Volatile private var downloading = false
    @Volatile private var closed = false

    fun open() {
        closed = false
        worker.execute {
            if (closed) return@execute
            post { listener.onMediaLoading() }
            try {
                openInternal()
            } catch (t: Throwable) {
                log("MEDIA: open failed: ${t.stackTraceToString()}")
                post { listener.onMediaError(t.message ?: "Could not open camera library") }
            }
        }
    }

    private fun openInternal() {
        closeSessionOnly()
        storageForBit.clear()
        val s = CameraSession({ message -> log(message) }, port = 9004, tcpPoke = true)
        session = s
        s.onFetchProgress = { pct ->
            post { listener.onMediaStatus("Loading camera media list… $pct%") }
        }
        s.onStatus = { st ->
            val battery = st.batteryPercent.takeIf { it in 0..100 }?.let { "$it%" }
            if (battery != null) log("MEDIA: camera status battery=$battery")
        }
        val raw = s.fetchFileList(CAMERA_IP)
        if (closed) {
            runCatching { s.close() }
            return
        }
        if (!s.handshakeOk) {
            runCatching { s.close() }
            session = null
            post { listener.onMediaError("Camera did not answer the media datalink on UDP/9004") }
            return
        }
        val files = resolveAndSort(raw)
        if (files.isNotEmpty()) {
            s.startKeepAlive()
        }
        post {
            listener.onMediaFiles(files, append = false, moreAvailable = s.moreAvailable)
            if (files.isEmpty()) listener.onMediaStatus("No media found on the camera")
            else listener.onMediaStatus("${files.size} files on camera")
        }
    }

    fun refresh() {
        if (closed) return
        worker.execute {
            if (closed) return@execute
            post { listener.onMediaLoading() }
            try {
                openInternal()
            } catch (t: Throwable) {
                log("MEDIA: refresh failed: ${t.message}")
                post { listener.onMediaError(t.message ?: "Refresh failed") }
            }
        }
    }

    fun loadMore() {
        if (closed || loadingMore) return
        val s = session ?: return
        loadingMore = true
        post { listener.onMediaStatus("Loading older files…") }
        worker.execute {
            try {
                if (closed) return@execute
                val more = s.fetchNextPage()
                if (closed) return@execute
                val fixed = resolveAndSort(more)
                post {
                    listener.onMediaFiles(fixed, append = true, moreAvailable = s.moreAvailable)
                    listener.onMediaStatus(if (fixed.isEmpty()) "No older files" else "Loaded ${fixed.size} older files")
                }
            } catch (t: Throwable) {
                log("MEDIA: load more failed: ${t.stackTraceToString()}")
                post {
                    listener.onMediaFiles(emptyList(), append = true, moreAvailable = s.moreAvailable)
                    listener.onMediaStatus("Could not load older files: ${t.message}")
                }
            } finally {
                loadingMore = false
            }
        }
    }

    fun deleteFiles(files: List<CameraFile>) {
        if (closed) return
        if (downloading) {
            post { listener.onMediaStatus("Wait for the download to finish before deleting") }
            return
        }
        val deletable = files.filter { it.deletable }
        if (deletable.isEmpty()) {
            post { listener.onMediaStatus("None of the selected files has a delete handle") }
            return
        }
        val handles = deletable.map { it.opHandle }
        val paths = deletable.map { it.path }.toSet()
        val s = session ?: return
        post { listener.onMediaStatus("Deleting ${deletable.size} file(s)…") }
        worker.execute {
            if (closed) return@execute
            val status = runCatching { s.deleteFiles(handles) }.getOrNull()
            post {
                listener.onMediaDeleted(if (status == 0) paths else emptySet(), status ?: -1)
                listener.onMediaStatus(
                    when (status) {
                        0 -> "Deleted ${deletable.size} file(s)"
                        null -> "Delete sent, but camera did not confirm"
                        else -> "Delete failed (status 0x%04x)".format(status)
                    },
                )
            }
        }
    }

    fun downloadFiles(files: List<CameraFile>) {
        if (closed || downloading || files.isEmpty()) return
        downloading = true
        post { listener.onMediaDownloadState(true, "Preparing ${files.size} download(s)…", 0f) }
        downloadWorker.execute {
            val jobs = files.map { MediaDownloader.Job(it) }
            val progress = object : MediaDownloader.Progress {
                override fun onStart(totalFiles: Int, totalBytes: Long) {
                    post {
                        listener.onMediaDownloadState(true, "Downloading $totalFiles file(s)…", 0f)
                    }
                }

                override fun onFileStart(index: Int, name: String, fileBytes: Long) {
                    post {
                        listener.onMediaDownloadState(
                            true,
                            "Downloading ${index + 1}/${files.size}: $name",
                            0f,
                        )
                    }
                }

                override fun onTick(fileDone: Long, overallDone: Long) {
                    val total = files.sumOf { it.sizeBytes.coerceAtLeast(0L) }
                    val fraction = if (total > 0) (overallDone.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
                    val mb = overallDone / 1_000_000.0
                    post {
                        listener.onMediaDownloadState(
                            true,
                            "Downloading… %.1f MB".format(mb),
                            fraction,
                        )
                    }
                }

                override fun onFileDone(index: Int, done: Boolean) = Unit

                override fun onComplete(saved: Int, skipped: Int, failed: Int) {
                    downloading = false
                    post {
                        listener.onMediaDownloadState(false, "", null)
                        listener.onMediaDownloadComplete(saved, skipped, failed)
                    }
                }
            }
            try {
                MediaDownloader(appContext, http) { message -> log(message) }.run(jobs, progress)
            } catch (t: Throwable) {
                downloading = false
                log("MEDIA: download failed: ${t.message}")
                post {
                    listener.onMediaDownloadState(false, "Download failed: ${t.message}", null)
                    listener.onMediaDownloadComplete(0, 0, files.size)
                }
            }
        }
    }

    fun loadThumbnail(file: CameraFile, onResult: (Bitmap?) -> Unit) {
        val key = file.path
        bitmapCache.get(key)?.let { onResult(it); return }
        val path = file.thumbUrlPath()
        thumbnailPool.submit {
            var bytes = if (path.startsWith(CameraFile.EXIF_THUMB)) {
                http.getRange(
                    path.removePrefix(CameraFile.EXIF_THUMB),
                    0,
                    (EmbeddedJpeg.HEAD_BYTES - 1).toLong(),
                )?.let { EmbeddedJpeg.fromHeader(it) }
            } else {
                http.getBytes(path)
            }
            if (bytes == null && path.endsWith(".scr")) {
                bytes = http.getBytes(path.removeSuffix(".scr") + ".thm")
            }
            val bmp = bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
            if (bytes == null) log("MEDIA: thumbnail request failed for ${file.name} path=$path storage=${file.storage}")
            else if (bmp == null) log("MEDIA: thumbnail decode failed for ${file.name} bytes=${bytes.size} path=$path")
            if (bmp != null) bitmapCache.put(key, bmp)
            main.post { onResult(bmp) }
        }
    }

    fun loadFullImage(file: CameraFile, onResult: (Bitmap?) -> Unit) {
        val key = "full:${file.path}"
        bitmapCache.get(key)?.let { onResult(it); return }
        thumbnailPool.submit {
            val bytes = http.getBytes(file.urlPath())
            val bmp = bytes?.let { decodeBounded(it, maxDimension = 2048) }
            if (bmp != null) bitmapCache.put(key, bmp)
            main.post { onResult(bmp) }
        }
    }

    private fun decodeBounded(bytes: ByteArray, maxDimension: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()

    fun fullImageUrl(file: CameraFile): String = http.url(file.urlPath())

    fun close(onClosed: () -> Unit) {
        closed = true
        worker.execute {
            closeSessionOnly()
            post {
                listener.onMediaStatus("Media library closed")
                onClosed()
            }
        }
    }

    private fun closeSessionOnly() {
        val s = session
        session = null
        s?.onStatus = null
        s?.onFetchProgress = null
        runCatching { s?.close() }
    }

    private fun resolveAndSort(files: List<CameraFile>): List<CameraFile> {
        if (files.any { it.isIndexed }) {
            return files.sortedWith(
                compareByDescending<CameraFile> { it.mtimeEpoch }.thenByDescending { it.fileIndex },
            )
        }
        val resolved = files.map { f -> f.copy(storage = resolveStorage(f)) }
        return resolved.sortedWith(
            compareByDescending<CameraFile> { it.timestamp }.thenByDescending { it.seq },
        )
    }

    private fun resolveStorage(f: CameraFile): Int {
        if (f.storageKnown) return f.storage
        val bit = StorageRules.mountGuess(false, f.handle, f.cmdHandle) ?: return probeStorage(f)
        return synchronized(storageForBit) {
            storageForBit.getOrPut(bit) {
                val other = 1 - bit
                when {
                    http.headCode(PathAddressing.byPath(bit, f.path)) == 200 -> bit
                    http.headCode(PathAddressing.byPath(other, f.path)) == 200 -> other
                    else -> bit
                }
            }
        }
    }

    private fun probeStorage(f: CameraFile): Int {
        for (s in intArrayOf(1, 0)) {
            if (http.headCode(PathAddressing.byPath(s, f.path)) == 200) return s
        }
        return 0
    }

    private fun post(block: () -> Unit) {
        main.post(block)
    }

    companion object {
        const val CAMERA_IP = "192.168.2.1"
    }
}
