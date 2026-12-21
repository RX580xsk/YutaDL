package com.videodl.app

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * Sem janela própria de vídeo: o Histórico entrega o arquivo ao Android, que mostra o
 * seletor "Abrir com" para a pessoa escolher o reprodutor. A prévia da tela Início toca
 * no próprio cartão (ver PreviewController).
 */
class VideoPlayer(private val activity: AppCompatActivity) {

    /** Abre o vídeo baixado perguntando qual app usar. */
    fun openLocal(uri: Uri, title: String) {
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, activity.contentResolver.getType(uri) ?: "video/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(view, title).apply {
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            activity.startActivity(chooser)
        } catch (e: Exception) {
            Toast.makeText(activity, R.string.toast_cant_open_file, Toast.LENGTH_SHORT).show()
        }
    }

    /** A prévia já toca dentro do cartão; se algo ainda chamar isto, abre o link no navegador. */
    fun openPreview(url: String) {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(activity, R.string.toast_cant_open_link, Toast.LENGTH_SHORT).show()
        }
    }
}
