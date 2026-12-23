package com.videodl.app

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/** Aponta o "abrir" para o player que veio de fábrica no aparelho. */
object NativePlayer {

    // em ordem de preferência: apps da marca primeiro, Google por último
    private val video = listOf(
        "com.samsung.android.video", "com.sec.android.gallery3d",
        "com.miui.videoplayer", "com.miui.gallery",
        "com.coloros.gallery3d", "com.vivo.gallery", "com.huawei.himovie",
        "com.google.android.apps.photos"
    )
    private val audio = listOf(
        "com.sec.android.app.music", "com.miui.player",
        "com.heytap.music", "com.oppo.music", "com.android.bbkmusic", "com.android.music",
        "com.google.android.apps.youtube.music"
    )

    /** Se não achar um app de fábrica, o intent segue sem destino e o Android usa o padrão. */
    fun target(context: Context, intent: Intent, mime: String): Intent {
        val preferred = when {
            mime.startsWith("video/") -> video
            mime.startsWith("audio/") -> audio
            else -> return intent
        }
        val factory = context.packageManager
            .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo }
            .filter { it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            .map { it.packageName }
        preferred.firstOrNull { it in factory }?.let { intent.setPackage(it) }
        return intent
    }
}
