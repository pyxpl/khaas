package com.khaas.player.ui

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.pm.PackageInfoCompat

/** Identifies one install of the app (version + install / update time) so baked data can be replaced on every install. */
internal object InstallStamp {
    @Volatile private var memo: String? = null

    fun get(ctx: Context): String {
        memo?.let { return it }
        val s = runCatching {
            val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            "${PackageInfoCompat.getLongVersionCode(pi)}:${pi.firstInstallTime}:${pi.lastUpdateTime}"
        }.getOrDefault("unknown")
        memo = s
        return s
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("khaas-install-stamp", Context.MODE_PRIVATE)

    /** True when [who] last ran for a different install than this one. */
    fun changed(ctx: Context, who: String): Boolean = prefs(ctx).getString(who, null) != get(ctx)

    fun accept(ctx: Context, who: String) { prefs(ctx).edit().putString(who, get(ctx)).apply() }
}
