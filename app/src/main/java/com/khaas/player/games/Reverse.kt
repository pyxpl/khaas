package com.khaas.player.games

import android.content.Context
import android.media.*
import android.net.Uri
import java.io.ByteArrayOutputStream

/** The same few seconds twice: [reversed] is the question, [normal] is played after the answer so the player hears the real thing. */
class ReverseClips(val reversed: AudioTrack, val normal: AudioTrack) {
    fun release() { runCatching { reversed.release() }; runCatching { normal.release() } }
}

/** Decodes [sec] seconds from [startMs] and returns it ready to play backwards (plus the normal version), or null if the file can't be decoded. */
fun reversedClip(ctx: Context, uri: String, startMs: Long, sec: Int): ReverseClips? = runCatching {
    val ex = MediaExtractor()
    ex.setDataSource(ctx, Uri.parse(uri), null)
    val i = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
    var fmt = ex.getTrackFormat(i)
    ex.selectTrack(i)
    ex.seekTo(startMs.coerceAtLeast(0L) * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
    val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
    var sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    val out = ByteArrayOutputStream((sec.coerceIn(1, 20) * sampleRate * channels * 2).coerceAtMost(4_000_000))
    try {
        codec.configure(fmt, null, null, 0); codec.start()
        val info = MediaCodec.BufferInfo()
        var guard = 0
        var eos = false
        fun want() = sec.coerceIn(1, 20) * sampleRate * channels * 2
        while (out.size() < want() && guard++ < 20000) {
            val inIx = if (eos) -1 else codec.dequeueInputBuffer(5000)
            if (inIx >= 0) {
                val n = ex.readSampleData(codec.getInputBuffer(inIx)!!, 0)
                if (n < 0) { codec.queueInputBuffer(inIx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos = true }
                else { codec.queueInputBuffer(inIx, 0, n, ex.sampleTime, 0); ex.advance() }
            }
            val o = codec.dequeueOutputBuffer(info, 5000)
            if (o >= 0) {
                val bytes = ByteArray(info.size)
                codec.getOutputBuffer(o)!!.apply { position(info.offset) }.get(bytes)
                out.write(bytes)
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                fmt = codec.outputFormat
                sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                require(channels in 1..2 && sampleRate in 8_000..192_000)
            }
        }
    } finally { codec.release(); ex.release() }
    val ch = channels
    require(ch in 1..2 && sampleRate in 8_000..192_000)
    val src = out.toByteArray()
    val frame = ch * 2
    val frames = src.size / frame
    require(frames > 4_000 && frames * frame <= 4_000_000)
    val forward = src.copyOf()      // the untouched copy, played after the answer
    // Reverse complete PCM frames in-place.
    val temp = ByteArray(frame)
    for (left in 0 until frames / 2) {
        val right = frames - 1 - left
        val lp = left * frame
        val rp = right * frame
        System.arraycopy(src, lp, temp, 0, frame)
        System.arraycopy(src, rp, src, lp, frame)
        System.arraycopy(temp, 0, src, rp, frame)
    }
    fun build(data: ByteArray): AudioTrack = AudioTrack.Builder()
        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(if (ch == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO).build())
        .setBufferSizeInBytes(data.size).setTransferMode(AudioTrack.MODE_STATIC).build()
        .also { track ->
            val written = track.write(data, 0, data.size)
            if (written != data.size) { track.release(); error("Could not buffer audio ($written/${data.size})") }
        }
    val rev = build(src)
    val nor = runCatching { build(forward) }.getOrElse { rev.release(); throw it }
    ReverseClips(rev, nor)
}.getOrNull()
