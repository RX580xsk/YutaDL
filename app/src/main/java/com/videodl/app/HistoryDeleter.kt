package com.videodl.app

import android.content.Context
import android.net.Uri

/**
 * Apaga do celular os arquivos baixados que estão no histórico (inclusive da galeria,
 * porque eles são entradas do MediaStore).
 */
object HistoryDeleter {
    class Result(val removed: Set<String>, val failed: List<String>)

    fun delete(context: Context, uris: List<String>): Result {
        val removed = HashSet<String>()
        val failed = ArrayList<String>()
        for (u in uris) {
            try {
                // 0 linhas = o arquivo já não existe (apagado por fora): também sai do histórico
                context.contentResolver.delete(Uri.parse(u), null, null)
                removed += u
            } catch (e: SecurityException) {
                failed += u          // o app não é o dono do arquivo
            } catch (e: Exception) {
                failed += u
            }
        }
        return Result(removed, failed)
    }
}
