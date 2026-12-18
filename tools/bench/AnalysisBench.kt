import com.khaas.player.lyrics.EnvelopeBuilder
import com.khaas.player.nativecore.KhaasCore
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
fun best(reps: Int, f: () -> Unit): Double { var b = 1e18; repeat(reps) { val t = System.nanoTime(); f(); b = minOf(b, (System.nanoTime() - t) / 1e6) }; return b }
fun main() {
    val ch = 2; val frames = 8192; val rate = 44100; val buffers = (rate * 240) / frames
    val buf = ByteBuffer.allocateDirect(frames * ch * 2).order(ByteOrder.nativeOrder()); val r = Random(1)
    repeat(frames * ch) { buf.putShort((Math.sin(it * 0.01) * 9000 + r.nextInt(400)).toInt().toShort()) }
    val peaks = FloatArray(frames / 8 + 1)
    fun kotlinRun() { val b = EnvelopeBuilder(rate); var sink = 0f
        repeat(buffers) { for (frame in 0 until frames) { val o = frame * ch * 2; var peak = 0f; var mono = 0f
            for (c in 0 until ch) { val s = buf.getShort(o + c * 2) / 32768f; val a = Math.abs(s); if (a > peak) peak = a; mono += s }
            b.add(mono / ch); if (frame % 8 == 0) sink += peak } }
        b.finish() }
    fun rustRun() { val b = EnvelopeBuilder(rate); repeat(buffers) { check(b.addBlock(buf, 0, frames, ch, false, peaks)) }; b.finish() }
    kotlinRun(); rustRun()
    val k = best(5) { kotlinRun() }; val n = best(5) { rustRun() }
    println("analysis of 4 min stereo 44.1 kHz (10.6 M frames): Kotlin %.0f ms, Rust %.0f ms, %.2fx".format(k, n, k / n))
}
