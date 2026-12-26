package com.youmotion.dev

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * ExportEngine — MP4 H.264 + AAC lokal via MediaCodec + MediaMuxer.
 *
 * Aturan jujur:
 *  - Setting persis seperti diminta. Resolusi/fps/bitrate yang tidak
 *    didukung encoder = error tertulis, TIDAK diturunkan diam-diam.
 *  - Estimasi melewati batas ukuran (default 50 MB) = NeedsConfirmation;
 *    UI wajib tanya user. File yang membengkak melewati batas di tengah
 *    jalan dibatalkan dan dihapus, bukan dipotong senyap.
 *  - Cancel/error menghapus file parsial. Sukses hanya setelah muxer stop
 *    dan file .part dipindah ke tujuan.
 *  - Audio track yang gagal didecode = error, bukan video bisu diam-diam.
 * Panggil export() dari thread latar; exportAsync() menyediakan handle cancel.
 */

// ---------------------------------------------------------------------------
// Logika murni — bisa di-unit-test di JVM biasa.
// ---------------------------------------------------------------------------

object ExportMath {
    const val DEFAULT_MAX_BYTES: Long = 50L * 1024 * 1024

    fun frameCount(durationMs: Long, fps: Int): Long {
        if (durationMs <= 0 || fps <= 0) return 0
        return max(1L, (durationMs * fps + 999) / 1000)
    }

    fun frameTimeMs(frameIndex: Long, fps: Int): Long =
        if (fps <= 0) 0 else frameIndex * 1000 / fps

    fun framePtsUs(frameIndex: Long, fps: Int): Long =
        if (fps <= 0) 0 else frameIndex * 1_000_000L / fps

    /** Estimasi ukuran file dari bitrate total (video+audio) + overhead muxer 2%. */
    fun estimateBytes(durationMs: Long, videoBitrate: Int, audioBitrate: Int): Long {
        if (durationMs <= 0) return 0
        val bits = (videoBitrate.toLong() + audioBitrate.toLong()) * durationMs / 1000
        return bits / 8 * 102 / 100
    }

    /** Daftar masalah setting; kosong berarti layak jalan apa adanya. */
    fun validate(width: Int, height: Int, fps: Int, videoBitrate: Int,
                 audioBitrate: Int, sampleRate: Int, channels: Int,
                 durationMs: Long, hasAudio: Boolean): List<String> {
        val problems = mutableListOf<String>()
        if (width < 16 || height < 16) problems += "Resolusi terlalu kecil: ${width}x$height"
        if (width % 2 != 0 || height % 2 != 0)
            problems += "Resolusi H.264 harus genap: ${width}x$height (coba ${width + width % 2}x${height + height % 2})"
        if (width > 3840 || height > 3840) problems += "Resolusi di atas 3840 tidak didukung export ini: ${width}x$height"
        if (fps !in 1..120) problems += "FPS di luar 1..120: $fps"
        if (videoBitrate !in 100_000..100_000_000) problems += "Bitrate video tidak wajar: $videoBitrate bps"
        if (durationMs <= 0) problems += "Durasi harus lebih dari 0"
        if (durationMs > 30 * 60 * 1000L) problems += "Durasi di atas 30 menit tidak didukung export ini"
        if (hasAudio) {
            if (audioBitrate !in 16_000..512_000) problems += "Bitrate audio tidak wajar: $audioBitrate bps"
            if (sampleRate !in listOf(22050, 32000, 44100, 48000)) problems += "Sample rate tidak didukung: $sampleRate"
            if (channels !in 1..2) problems += "Channel audio harus 1 atau 2: $channels"
        }
        return problems
    }

    /** RGB -> YUV BT.601 limited range (standar MP4). Hasil [Y,U,V] 0..255. */
    fun rgbToYuv(r: Int, g: Int, b: Int): IntArray {
        val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
        val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
        val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
        return intArrayOf(y.coerceIn(0, 255), u.coerceIn(0, 255), v.coerceIn(0, 255))
    }

    /** Konversi jumlah channel PCM16 interleaved. */
    fun convertChannels(pcm: ShortArray, fromChannels: Int, toChannels: Int): ShortArray {
        if (fromChannels == toChannels || fromChannels <= 0 || toChannels <= 0) return pcm
        val frames = pcm.size / fromChannels
        val out = ShortArray(frames * toChannels)
        for (f in 0 until frames) {
            if (toChannels == 1) {
                var sum = 0
                for (c in 0 until fromChannels) sum += pcm[f * fromChannels + c]
                out[f] = (sum / fromChannels).toShort()
            } else {
                val v = pcm[f * fromChannels]
                out[f * 2] = v
                out[f * 2 + 1] = if (fromChannels >= 2) pcm[f * fromChannels + 1] else v
            }
        }
        return out
    }

    /** Resample linear PCM16 interleaved. */
    fun resample(pcm: ShortArray, channels: Int, fromRate: Int, toRate: Int): ShortArray {
        if (fromRate == toRate || fromRate <= 0 || toRate <= 0 || pcm.isEmpty()) return pcm
        val inFrames = pcm.size / channels
        val outFrames = max(1, (inFrames.toLong() * toRate / fromRate).toInt())
        val out = ShortArray(outFrames * channels)
        for (f in 0 until outFrames) {
            val srcPos = f.toDouble() * fromRate / toRate
            val i0 = srcPos.toInt().coerceAtMost(inFrames - 1)
            val i1 = min(i0 + 1, inFrames - 1)
            val frac = (srcPos - i0).toFloat()
            for (c in 0 until channels) {
                val a = pcm[i0 * channels + c].toFloat()
                val b = pcm[i1 * channels + c].toFloat()
                out[f * channels + c] = (a + (b - a) * frac).roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
        return out
    }

    /**
     * Campur src ke dst pada offset frame tertentu dengan gain, clamp int16.
     * Mengembalikan jumlah frame yang benar-benar tercampur.
     */
    fun mixInto(dst: ShortArray, src: ShortArray, offsetFrames: Int,
                channels: Int, gain: Float): Int {
        if (channels <= 0) return 0
        val g = if (gain.isFinite()) gain.coerceIn(0f, 2f) else 1f
        val dstFrames = dst.size / channels
        val srcFrames = src.size / channels
        var mixed = 0
        for (f in 0 until srcFrames) {
            val d = offsetFrames + f
            if (d < 0) continue
            if (d >= dstFrames) break
            for (c in 0 until channels) {
                val idx = d * channels + c
                val v = dst[idx] + (src[f * channels + c] * g).roundToInt()
                dst[idx] = v.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            mixed++
        }
        return mixed
    }
}

// ---------------------------------------------------------------------------
// API publik untuk UI / Player.
// ---------------------------------------------------------------------------

data class ExportAudioTrack(
    val file: File,
    /** Posisi mulai di timeline scene. */
    val sceneStartMs: Long = 0,
    /** Trim di file sumber; outTimeMs<=inTimeMs berarti sampai akhir kebutuhan. */
    val inTimeMs: Long = 0,
    val outTimeMs: Long = 0,
    val gain: Float = 1f,
    val label: String = file.name
)

data class ExportSettings(
    val outputFile: File,
    val width: Int,
    val height: Int,
    val fps: Int = 30,
    val durationMs: Long,
    val videoBitrate: Int = 8_000_000,
    val audioBitrate: Int = 160_000,
    val sampleRate: Int = 44100,
    val channels: Int = 2,
    val iFrameIntervalSec: Int = 2,
    val audioTracks: List<ExportAudioTrack> = emptyList(),
    /** Batas ukuran; 0 = tanpa batas (UI harus sudah konfirmasi user). */
    val maxBytes: Long = ExportMath.DEFAULT_MAX_BYTES,
    /** true hanya setelah user menyetujui melewati maxBytes. */
    val allowOverCap: Boolean = false
)

/**
 * Sumber frame: gambar scene pada timeMs ke target (ukuran persis setting,
 * ARGB_8888, dipakai ulang tiap frame — jangan simpan referensinya).
 * Kembalikan false untuk membatalkan dengan error jujur.
 */
fun interface ExportFrameSource {
    fun renderFrame(timeMs: Long, target: Bitmap): Boolean
}

enum class ExportPhase { PREPARING_AUDIO, ENCODING, FINALIZING }

interface ExportListener {
    fun onProgress(phase: ExportPhase, framesDone: Long, framesTotal: Long, percent: Int) {}
    fun onDone(result: ExportResult) {}
}

class ExportCancelToken {
    private val flag = AtomicBoolean(false)
    fun cancel() { flag.set(true) }
    val isCancelled: Boolean get() = flag.get()
}

sealed class ExportResult {
    data class Success(
        val file: File, val bytes: Long, val framesWritten: Long,
        val durationMs: Long, val elapsedMs: Long, val hasAudio: Boolean
    ) : ExportResult()

    data class Error(val message: String) : ExportResult()
    data class NeedsConfirmation(val estimatedBytes: Long, val capBytes: Long) : ExportResult()
    object Cancelled : ExportResult()
}

data class ExportSupport(val supported: Boolean, val problems: List<String>, val encoderName: String?)

class ExportHandle internal constructor(
    private val token: ExportCancelToken,
    private val future: Future<ExportResult>
) {
    fun cancel() { token.cancel() }
    val isDone: Boolean get() = future.isDone
    /** Blokir sampai selesai; jangan panggil dari thread UI. */
    fun await(): ExportResult = future.get()
}

class ExportEngine {

    /** Preflight untuk UI: apakah encoder HP sanggup setting persis ini. */
    fun checkSupport(settings: ExportSettings): ExportSupport {
        val problems = ExportMath.validate(
            settings.width, settings.height, settings.fps, settings.videoBitrate,
            settings.audioBitrate, settings.sampleRate, settings.channels,
            settings.durationMs, settings.audioTracks.isNotEmpty()
        ).toMutableList()
        var encoderName: String? = null
        runCatching {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            val videoInfo = list.codecInfos.firstOrNull { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) }
            }
            if (videoInfo == null) {
                problems += "HP ini tidak punya encoder H.264"
            } else {
                encoderName = videoInfo.name
                val caps = videoInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
                if (caps != null) {
                    if (!caps.isSizeSupported(settings.width, settings.height))
                        problems += "Encoder ${videoInfo.name} tidak mendukung ${settings.width}x${settings.height}"
                    else {
                        val rates = caps.getSupportedFrameRatesFor(settings.width, settings.height)
                        if (rates != null && !rates.contains(settings.fps.toDouble()))
                            problems += "Encoder tidak mendukung ${settings.fps} fps pada ${settings.width}x${settings.height} (rentang ${rates.lower}-${rates.upper})"
                    }
                    if (!caps.bitrateRange.contains(settings.videoBitrate))
                        problems += "Bitrate video ${settings.videoBitrate} di luar rentang encoder ${caps.bitrateRange.lower}-${caps.bitrateRange.upper}"
                }
            }
            if (settings.audioTracks.isNotEmpty()) {
                val aac = list.codecInfos.any { info ->
                    info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_AUDIO_AAC, true) }
                }
                if (!aac) problems += "HP ini tidak punya encoder AAC"
            }
        }.onFailure { problems += "Gagal memeriksa encoder: ${it.javaClass.simpleName}" }
        return ExportSupport(problems.isEmpty(), problems, encoderName)
    }

    fun exportAsync(settings: ExportSettings, frameSource: ExportFrameSource,
                    listener: ExportListener? = null): ExportHandle {
        val token = ExportCancelToken()
        val executor = Executors.newSingleThreadExecutor()
        val future = executor.submit(Callable {
            try {
                export(settings, frameSource, listener, token)
            } finally {
                executor.shutdown()
            }
        })
        return ExportHandle(token, future)
    }

    // -- Audio: decode + mix ------------------------------------------------

    private sealed class AudioMix {
        data class Ready(val pcm: ShortArray) : AudioMix()
        data class Failed(val message: String) : AudioMix()
        object None : AudioMix()
    }

    private fun buildAudioMix(settings: ExportSettings, token: ExportCancelToken): AudioMix {
        if (settings.audioTracks.isEmpty()) return AudioMix.None
        val totalFrames = (settings.durationMs * settings.sampleRate / 1000).toInt()
        // Batas memori PCM campuran: ~128 MB. Di atas itu error jujur.
        val bytes = totalFrames.toLong() * settings.channels * 2
        if (bytes > 128L * 1024 * 1024)
            return AudioMix.Failed("Audio terlalu panjang untuk dicampur di memori (${bytes / 1024 / 1024} MB)")
        val mix = ShortArray(totalFrames * settings.channels)
        for (track in settings.audioTracks) {
            if (token.isCancelled) return AudioMix.Failed("dibatalkan")
            if (!track.file.isFile)
                return AudioMix.Failed("File audio '${track.label}' tidak ditemukan — export dibatalkan, bukan dibuat bisu")
            val needMs = settings.durationMs - track.sceneStartMs
            if (needMs <= 0) continue
            val segMs = if (track.outTimeMs > track.inTimeMs)
                min(track.outTimeMs - track.inTimeMs, needMs) else needMs
            val pcm = decodeAudioSegment(track.file, track.inTimeMs, segMs,
                settings.sampleRate, settings.channels, token)
                ?: return AudioMix.Failed("Audio '${track.label}' gagal didecode — export dibatalkan, bukan dibuat bisu")
            val offsetFrames = (track.sceneStartMs * settings.sampleRate / 1000).toInt()
            ExportMath.mixInto(mix, pcm, offsetFrames, settings.channels, track.gain)
        }
        return AudioMix.Ready(mix)
    }

    /**
     * Decode segmen audio apa pun (mp3/m4a/aac/ogg/video ber-audio) jadi
     * PCM16 pada sample rate/channel target. Null bila gagal.
     */
    private fun decodeAudioSegment(file: File, inMs: Long, segmentMs: Long,
                                   targetRate: Int, targetChannels: Int,
                                   token: ExportCancelToken): ShortArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var trackIndex = -1; var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    trackIndex = i; format = f; break
                }
            }
            if (trackIndex < 0 || format == null) return null
            extractor.selectTrack(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            val startUs = max(0L, inMs) * 1000
            val endUs = startUs + max(0L, segmentMs) * 1000
            if (startUs > 0) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            var srcRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else targetRate
            var srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else targetChannels

            val chunks = mutableListOf<ShortArray>()
            var totalSamples = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false; var outputDone = false
            val deadline = SystemClock.elapsedRealtime() + 120_000
            while (!outputDone && SystemClock.elapsedRealtime() < deadline) {
                if (token.isCancelled) return null
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buf = codec.getInputBuffer(inIndex)
                        val size = if (buf != null) extractor.readSampleData(buf, 0) else -1
                        val pts = extractor.sampleTime
                        if (size < 0 || pts > endUs) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIndex, 0, size, pts, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIndex >= 0 -> {
                        val buf = codec.getOutputBuffer(outIndex)
                        if (buf != null && info.size > 0 && info.presentationTimeUs in startUs..endUs) {
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            val shorts = ShortArray(info.size / 2)
                            buf.asShortBuffer().get(shorts)
                            // Buang sampel sebelum inMs pada chunk pertama yang tumpang tindih.
                            val skipFrames = if (info.presentationTimeUs < startUs && srcRate > 0)
                                (((startUs - info.presentationTimeUs) * srcRate / 1_000_000) * srcChannels).toInt()
                            else 0
                            val kept = if (skipFrames in 1 until shorts.size)
                                shorts.copyOfRange(skipFrames, shorts.size) else shorts
                            chunks += kept; totalSamples += kept.size
                        }
                        val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outIndex, false)
                        if (eos) outputDone = true
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = codec.outputFormat
                        if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) srcRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) srcChannels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                }
            }
            if (totalSamples == 0) return null
            var pcm = ShortArray(totalSamples)
            var pos = 0
            for (chunk in chunks) { chunk.copyInto(pcm, pos); pos += chunk.size }
            pcm = ExportMath.convertChannels(pcm, srcChannels, targetChannels)
            pcm = ExportMath.resample(pcm, targetChannels, srcRate, targetRate)
            val maxSamples = (segmentMs * targetRate / 1000).toInt() * targetChannels
            if (pcm.size > maxSamples) pcm = pcm.copyOf(maxSamples)
            return pcm
        } catch (e: Exception) {
            return null
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    // -- Inti export ----------------------------------------------------------

    private class PendingSample(val isVideo: Boolean, val data: ByteArray, val info: MediaCodec.BufferInfo)

    /**
     * Export sinkron (thread latar). listener.onDone dipanggil sekali dengan
     * hasil yang sama seperti nilai kembali, di thread pemanggil.
     */
    fun export(settings: ExportSettings, frameSource: ExportFrameSource,
               listener: ExportListener? = null,
               token: ExportCancelToken = ExportCancelToken()): ExportResult {
        val result = runExport(settings, frameSource, listener, token)
        listener?.onDone(result)
        return result
    }

    private fun runExport(settings: ExportSettings, frameSource: ExportFrameSource,
                          listener: ExportListener?, token: ExportCancelToken): ExportResult {
        val startedAt = SystemClock.elapsedRealtime()
        val support = checkSupport(settings)
        if (!support.supported) return ExportResult.Error(support.problems.joinToString("\n"))
        val hasAudio = settings.audioTracks.isNotEmpty()
        val estimated = ExportMath.estimateBytes(settings.durationMs, settings.videoBitrate,
            if (hasAudio) settings.audioBitrate else 0)
        if (settings.maxBytes > 0 && !settings.allowOverCap && estimated > settings.maxBytes) {
            return ExportResult.NeedsConfirmation(estimated, settings.maxBytes)
        }
        val framesTotal = ExportMath.frameCount(settings.durationMs, settings.fps)
        listener?.onProgress(ExportPhase.PREPARING_AUDIO, 0, framesTotal, 0)

        val audioMix = when (val mix = buildAudioMix(settings, token)) {
            is AudioMix.Failed -> return if (token.isCancelled) ExportResult.Cancelled
                else ExportResult.Error(mix.message)
            is AudioMix.Ready -> mix.pcm
            AudioMix.None -> null
        }
        if (token.isCancelled) return ExportResult.Cancelled

        val outFile = settings.outputFile
        outFile.parentFile?.mkdirs()
        val partFile = File(outFile.parentFile, outFile.name + ".part.mp4")
        partFile.delete()

        var videoCodec: MediaCodec? = null
        var audioCodec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var framesWritten = 0L
        try {
            // --- Encoder video H.264, setting persis permintaan. ---
            val videoFormat = MediaFormat.createVideoFormat(
                MediaFormat.MIMETYPE_VIDEO_AVC, settings.width, settings.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, settings.videoBitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, settings.fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, settings.iFrameIntervalSec.coerceAtLeast(1))
            }
            videoCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            videoCodec.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            videoCodec.start()

            // --- Encoder audio AAC bila ada track. ---
            if (audioMix != null) {
                val audioFormat = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC, settings.sampleRate, settings.channels).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE,
                        MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, settings.audioBitrate)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
                }
                audioCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                audioCodec.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                audioCodec.start()
            }

            muxer = MediaMuxer(partFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var videoTrack = -1; var audioTrack = -1
            var videoFormatOut: MediaFormat? = null
            var audioFormatOut: MediaFormat? = null
            val pending = mutableListOf<PendingSample>()
            var pendingBytes = 0L

            fun tryStartMuxer(): Boolean {
                if (muxerStarted) return true
                val vf = videoFormatOut ?: return false
                if (audioMix != null && audioFormatOut == null) return false
                // Verifikasi encoder tidak mengubah resolusi diam-diam.
                val ow = if (vf.containsKey(MediaFormat.KEY_WIDTH)) vf.getInteger(MediaFormat.KEY_WIDTH) else settings.width
                val oh = if (vf.containsKey(MediaFormat.KEY_HEIGHT)) vf.getInteger(MediaFormat.KEY_HEIGHT) else settings.height
                if (ow != settings.width || oh != settings.height) {
                    throw IllegalStateException(
                        "Encoder mengubah resolusi jadi ${ow}x$oh dari ${settings.width}x${settings.height}; export dibatalkan")
                }
                videoTrack = muxer!!.addTrack(vf)
                if (audioMix != null) audioTrack = muxer!!.addTrack(audioFormatOut!!)
                muxer!!.start()
                muxerStarted = true
                for (sample in pending.sortedBy { it.info.presentationTimeUs }) {
                    val track = if (sample.isVideo) videoTrack else audioTrack
                    if (track >= 0) muxer!!.writeSampleData(track, ByteBuffer.wrap(sample.data), sample.info)
                }
                pending.clear(); pendingBytes = 0
                return true
            }

            // Drain satu codec; true bila output EOS sudah diterima.
            fun drain(codec: MediaCodec, isVideo: Boolean, waitUs: Long): Boolean {
                val info = MediaCodec.BufferInfo()
                var eos = false
                while (true) {
                    val index = codec.dequeueOutputBuffer(info, waitUs)
                    when {
                        index >= 0 -> {
                            val buf = codec.getOutputBuffer(index)
                            val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            if (buf != null && info.size > 0 && !isConfig) {
                                if (muxerStarted) {
                                    val track = if (isVideo) videoTrack else audioTrack
                                    buf.position(info.offset); buf.limit(info.offset + info.size)
                                    if (track >= 0) muxer!!.writeSampleData(track, buf, info)
                                } else {
                                    val copy = ByteArray(info.size)
                                    buf.position(info.offset); buf.limit(info.offset + info.size)
                                    buf.get(copy)
                                    val infoCopy = MediaCodec.BufferInfo().apply {
                                        set(0, info.size, info.presentationTimeUs, info.flags)
                                    }
                                    pending += PendingSample(isVideo, copy, infoCopy)
                                    pendingBytes += info.size
                                    if (pendingBytes > 16L * 1024 * 1024)
                                        throw IllegalStateException("Encoder tidak memberi format output; export dibatalkan")
                                }
                                if (isVideo) framesWritten++
                            }
                            eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            codec.releaseOutputBuffer(index, false)
                            if (eos) return true
                        }
                        index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (isVideo) videoFormatOut = codec.outputFormat
                            else audioFormatOut = codec.outputFormat
                            tryStartMuxer()
                        }
                        else -> return eos // TRY_AGAIN_LATER
                    }
                }
            }

            val bitmap = Bitmap.createBitmap(settings.width, settings.height, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(settings.width * settings.height)
            var audioSamplePos = 0 // dalam frame per channel
            val audioTotalFrames = if (audioMix != null) audioMix.size / settings.channels else 0
            var audioEosQueued = audioMix == null
            var lastProgressAt = 0L

            fun queueAudio(upToMs: Long) {
                val codec = audioCodec ?: return
                val pcm = audioMix ?: return
                val targetFrames = min(audioTotalFrames,
                    (upToMs * settings.sampleRate / 1000).toInt())
                while (audioSamplePos < targetFrames && !token.isCancelled) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex < 0) { drain(codec, isVideo = false, waitUs = 0); continue }
                    val buf = codec.getInputBuffer(inIndex) ?: continue
                    buf.clear()
                    val capacityFrames = buf.capacity() / (2 * settings.channels)
                    val chunkFrames = min(capacityFrames, targetFrames - audioSamplePos)
                    if (chunkFrames <= 0) break
                    val byteBuf = buf.order(java.nio.ByteOrder.nativeOrder())
                    val shortBuf = byteBuf.asShortBuffer()
                    shortBuf.put(pcm, audioSamplePos * settings.channels,
                        chunkFrames * settings.channels)
                    val ptsUs = audioSamplePos.toLong() * 1_000_000 / settings.sampleRate
                    codec.queueInputBuffer(inIndex, 0, chunkFrames * settings.channels * 2, ptsUs, 0)
                    audioSamplePos += chunkFrames
                    drain(codec, isVideo = false, waitUs = 0)
                }
            }

            // --- Loop frame. ---
            var frameIndex = 0L
            while (frameIndex < framesTotal) {
                if (token.isCancelled) return cleanupCancelled(partFile)
                val timeMs = ExportMath.frameTimeMs(frameIndex, settings.fps)
                if (!frameSource.renderFrame(timeMs, bitmap)) {
                    return cleanupError(partFile,
                        "Sumber frame gagal menggambar frame $frameIndex (${timeMs}ms); export dibatalkan")
                }
                bitmap.getPixels(pixels, 0, settings.width, 0, 0, settings.width, settings.height)

                var queued = false
                while (!queued) {
                    if (token.isCancelled) return cleanupCancelled(partFile)
                    val inIndex = videoCodec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val inputSize = fillVideoInput(videoCodec, inIndex, pixels, settings.width, settings.height)
                        videoCodec.queueInputBuffer(inIndex, 0, inputSize,
                            ExportMath.framePtsUs(frameIndex, settings.fps), 0)
                        queued = true
                    } else {
                        drain(videoCodec, isVideo = true, waitUs = 0)
                    }
                }
                // Audio diantre sedikit di depan video agar muxer seimbang.
                queueAudio(timeMs + 500)
                drain(videoCodec, isVideo = true, waitUs = 0)
                audioCodec?.let { drain(it, isVideo = false, waitUs = 0) }

                if (settings.maxBytes > 0 && !settings.allowOverCap &&
                    partFile.length() > settings.maxBytes) {
                    return cleanupError(partFile,
                        "Ukuran melewati batas ${settings.maxBytes / 1024 / 1024} MB di tengah export; " +
                            "file dihapus. Turunkan bitrate/resolusi atau setujui melewati batas.")
                }
                val now = SystemClock.elapsedRealtime()
                if (now - lastProgressAt >= 100 || frameIndex == framesTotal - 1) {
                    lastProgressAt = now
                    val percent = if (framesTotal > 0)
                        ((frameIndex + 1) * 100 / framesTotal).toInt() else 100
                    listener?.onProgress(ExportPhase.ENCODING, frameIndex + 1, framesTotal, percent)
                }
                frameIndex++
            }

            // --- EOS video + sisa audio, lalu drain sampai habis. ---
            listener?.onProgress(ExportPhase.FINALIZING, framesTotal, framesTotal, 99)
            var videoEosQueued = false
            while (!videoEosQueued) {
                if (token.isCancelled) return cleanupCancelled(partFile)
                val inIndex = videoCodec.dequeueInputBuffer(10_000)
                if (inIndex >= 0) {
                    videoCodec.queueInputBuffer(inIndex, 0, 0,
                        ExportMath.framePtsUs(framesTotal, settings.fps),
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    videoEosQueued = true
                } else drain(videoCodec, isVideo = true, waitUs = 0)
            }
            if (audioCodec != null && !audioEosQueued) {
                queueAudio(settings.durationMs + 1000)
                var queued = false
                while (!queued) {
                    if (token.isCancelled) return cleanupCancelled(partFile)
                    val inIndex = audioCodec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        audioCodec.queueInputBuffer(inIndex, 0, 0,
                            audioTotalFrames.toLong() * 1_000_000 / settings.sampleRate,
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        queued = true
                    } else drain(audioCodec, isVideo = false, waitUs = 0)
                }
                audioEosQueued = true
            }
            var videoDone = false; var audioDone = audioCodec == null
            val drainDeadline = SystemClock.elapsedRealtime() + 60_000
            while ((!videoDone || !audioDone) && SystemClock.elapsedRealtime() < drainDeadline) {
                if (token.isCancelled) return cleanupCancelled(partFile)
                if (!videoDone) videoDone = drain(videoCodec, isVideo = true, waitUs = 10_000)
                if (!audioDone && audioCodec != null) audioDone = drain(audioCodec, isVideo = false, waitUs = 10_000)
            }
            if (!videoDone || !audioDone) {
                return cleanupError(partFile, "Encoder tidak selesai dalam 60 detik; export dibatalkan")
            }
            if (!muxerStarted) {
                // Format tidak pernah datang: jangan hasilkan file kosong palsu.
                return cleanupError(partFile, "Encoder tidak menghasilkan format output; tidak ada file dibuat")
            }
            bitmap.recycle()

            muxer.stop()
            muxerStarted = false
            muxer.release(); muxer = null
            runCatching { videoCodec.stop() }; videoCodec.release(); videoCodec = null
            audioCodec?.let { runCatching { it.stop() }; it.release() }; audioCodec = null

            if (!partFile.isFile || partFile.length() == 0L) {
                partFile.delete()
                return ExportResult.Error("Hasil export kosong; tidak ada file dibuat")
            }
            if (settings.maxBytes > 0 && !settings.allowOverCap && partFile.length() > settings.maxBytes) {
                val size = partFile.length(); partFile.delete()
                return ExportResult.Error(
                    "Hasil ${size / 1024 / 1024} MB melewati batas ${settings.maxBytes / 1024 / 1024} MB; file dihapus")
            }
            if (outFile.exists()) outFile.delete()
            if (!partFile.renameTo(outFile)) {
                // Beda filesystem: salin lalu hapus part.
                partFile.inputStream().use { input -> outFile.outputStream().use { input.copyTo(it) } }
                partFile.delete()
            }
            listener?.onProgress(ExportPhase.FINALIZING, framesTotal, framesTotal, 100)
            return ExportResult.Success(
                file = outFile, bytes = outFile.length(), framesWritten = framesWritten,
                durationMs = settings.durationMs,
                elapsedMs = SystemClock.elapsedRealtime() - startedAt,
                hasAudio = audioMix != null
            )
        } catch (e: Exception) {
            partFile.delete()
            return ExportResult.Error("Export gagal: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            runCatching { videoCodec?.stop() }; runCatching { videoCodec?.release() }
            runCatching { audioCodec?.stop() }; runCatching { audioCodec?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun cleanupCancelled(partFile: File): ExportResult {
        partFile.delete()
        return ExportResult.Cancelled
    }

    private fun cleanupError(partFile: File, message: String): ExportResult {
        partFile.delete()
        return ExportResult.Error(message)
    }

    // -- Konversi ARGB -> YUV420 ke buffer/image encoder ----------------------

    /** Mengisi input encoder; mengembalikan ukuran byte valid untuk queue. */
    private fun fillVideoInput(codec: MediaCodec, index: Int, pixels: IntArray, w: Int, h: Int): Int {
        val image = runCatching { codec.getInputImage(index) }.getOrNull()
        if (image != null) {
            fillYuvImage(image, pixels, w, h)
            val planes = image.planes
            val yBytes = planes[0].rowStride * h
            val chromaBytes = planes[1].rowStride * (h / 2) *
                if (planes[1].pixelStride >= 2) 1 else 2
            return yBytes + chromaBytes
        }
        val buf = codec.getInputBuffer(index)
            ?: throw IllegalStateException("Encoder tidak memberi buffer input")
        buf.clear()
        val colorFormat = if (codec.inputFormat.containsKey(MediaFormat.KEY_COLOR_FORMAT))
            codec.inputFormat.getInteger(MediaFormat.KEY_COLOR_FORMAT)
        else MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
        when (colorFormat) {
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedSemiPlanar ->
                fillNv12(buf, pixels, w, h)
            else -> fillI420(buf, pixels, w, h)
        }
        return w * h * 3 / 2
    }

    private fun fillYuvImage(image: android.media.Image, pixels: IntArray, w: Int, h: Int) {
        val planes = image.planes
        val yPlane = planes[0]; val uPlane = planes[1]; val vPlane = planes[2]
        val yBuf = yPlane.buffer; val uBuf = uPlane.buffer; val vBuf = vPlane.buffer
        for (row in 0 until h) {
            for (col in 0 until w) {
                val px = pixels[row * w + col]
                val yuv = ExportMath.rgbToYuv((px shr 16) and 0xFF, (px shr 8) and 0xFF, px and 0xFF)
                yBuf.put(row * yPlane.rowStride + col * yPlane.pixelStride, yuv[0].toByte())
            }
        }
        // Kroma dari rata-rata blok 2x2.
        for (row in 0 until h / 2) {
            for (col in 0 until w / 2) {
                var r = 0; var g = 0; var b = 0
                for (dy in 0..1) for (dx in 0..1) {
                    val px = pixels[(row * 2 + dy) * w + (col * 2 + dx)]
                    r += (px shr 16) and 0xFF; g += (px shr 8) and 0xFF; b += px and 0xFF
                }
                val yuv = ExportMath.rgbToYuv(r / 4, g / 4, b / 4)
                uBuf.put(row * uPlane.rowStride + col * uPlane.pixelStride, yuv[1].toByte())
                vBuf.put(row * vPlane.rowStride + col * vPlane.pixelStride, yuv[2].toByte())
            }
        }
    }

    private fun fillI420(buf: ByteBuffer, pixels: IntArray, w: Int, h: Int) {
        var pos = 0
        for (i in 0 until w * h) {
            val px = pixels[i]
            buf.put(pos++, ExportMath.rgbToYuv((px shr 16) and 0xFF, (px shr 8) and 0xFF, px and 0xFF)[0].toByte())
        }
        for (plane in 1..2) {
            for (row in 0 until h / 2) for (col in 0 until w / 2) {
                val px = pixels[(row * 2) * w + col * 2]
                val yuv = ExportMath.rgbToYuv((px shr 16) and 0xFF, (px shr 8) and 0xFF, px and 0xFF)
                buf.put(pos++, yuv[plane].toByte())
            }
        }
    }

    private fun fillNv12(buf: ByteBuffer, pixels: IntArray, w: Int, h: Int) {
        var pos = 0
        for (i in 0 until w * h) {
            val px = pixels[i]
            buf.put(pos++, ExportMath.rgbToYuv((px shr 16) and 0xFF, (px shr 8) and 0xFF, px and 0xFF)[0].toByte())
        }
        for (row in 0 until h / 2) for (col in 0 until w / 2) {
            val px = pixels[(row * 2) * w + col * 2]
            val yuv = ExportMath.rgbToYuv((px shr 16) and 0xFF, (px shr 8) and 0xFF, px and 0xFF)
            buf.put(pos++, yuv[1].toByte())
            buf.put(pos++, yuv[2].toByte())
        }
    }
}
