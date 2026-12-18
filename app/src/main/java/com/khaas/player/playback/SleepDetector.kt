package com.khaas.player.playback

import android.content.Context
import android.hardware.*
import android.os.SystemClock

/** Fires onSleep when the phone has been still for [minutes]. Uses monotonic time (immune to clock changes). Run it only while playing. */
class SleepDetector(ctx: Context, private val onSleep: () -> Unit) : SensorEventListener {
    private val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val t = StillnessTracker()
    var minutes: Int get() = t.minutes; set(v) { t.minutes = v }
    fun start() {
        t.reset(SystemClock.elapsedRealtime())
        sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI * 4) }
    }
    fun stop() = sm.unregisterListener(this)
    fun poke() = t.reset(SystemClock.elapsedRealtime())
    override fun onSensorChanged(e: SensorEvent) { if (t.onSample(SystemClock.elapsedRealtime(), e.values[0], e.values[1], e.values[2])) onSleep() }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}
