package dev.rustmusic.android.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import dev.rustmusic.android.app
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

/**
 * Pochettes pour Android Auto : le serveur exige la session de l'app, que la voiture n'a pas.
 * La voiture lit donc `content://dev.rustmusic.tv.artwork/cover?path=…`, et ce relais
 * télécharge la pochette avec la session (une fois, puis depuis son cache).
 *
 * Seules Android Auto, Android Automotive et l'app elle-même peuvent le lire.
 */
class ArtworkProvider : ContentProvider() {

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val caller = callingPackage
        if (caller != null && caller !in Readers) throw SecurityException("Pochettes réservées à Android Auto")
        val path = uri.getQueryParameter("path") ?: throw FileNotFoundException("Pochette absente")
        val app = context?.app ?: throw FileNotFoundException("Application indisponible")
        val dir = File(context!!.cacheDir, "auto-artwork").apply { mkdirs() }
        val file = File(dir, sha1(path) + ".img")
        if (!file.exists() || file.length() == 0L) {
            val url = app.client.coverUrl(path, full = true) ?: throw FileNotFoundException("Aucun serveur")
            // Un nom à soi : deux lectures simultanées de la même pochette n'écrivent pas le même
            // fichier ; le renommage (atomique) pose une pochette complète
            val tmp = File.createTempFile(file.name, ".part", dir)
            try {
                app.client.http.newCall(Request.Builder().url(url).build()).execute().use { res ->
                    if (!res.isSuccessful) throw FileNotFoundException("Pochette introuvable (${res.code})")
                    tmp.outputStream().use { out -> res.body.byteStream().copyTo(out) }
                }
                if (!tmp.renameTo(file) && !file.exists()) throw FileNotFoundException("Pochette non enregistrée")
            } finally {
                tmp.delete()
            }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = "image/*"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        const val AUTHORITY = "dev.rustmusic.tv.artwork"

        private val Readers = setOf(
            "dev.rustmusic.android",
            "com.google.android.projection.gearhead", // Android Auto
            "com.google.android.apps.automotive.templates.host",
            "com.android.car.media", // Android Automotive
            "com.google.android.carassistant",
            "com.android.systemui",
        )

        fun uriFor(path: String?): Uri? = path?.takeIf { it.isNotBlank() }?.let {
            Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("cover").appendQueryParameter("path", it).build()
        }

        private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
