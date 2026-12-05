package com.retrohome.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/** Profil lokal: nama + foto yang dipilih sendiri dari galeri. */
data class UserProfile(val name: String, val photo: String?)

class ProfileStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("profile", Context.MODE_PRIVATE)

    fun load(): UserProfile = UserProfile(
        name = prefs.getString("name", null) ?: "Player 1",
        photo = prefs.getString("photo", null)?.takeIf { File(it).isFile },
    )

    fun save(p: UserProfile) {
        prefs.edit().putString("name", p.name).putString("photo", p.photo).apply()
    }

    /** Salin foto pilihan ke penyimpanan aplikasi (diperkecil ke 512px). */
    fun importPhoto(uri: Uri): String? = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 512) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        // potong jadi persegi di tengah
        val side = minOf(bmp.width, bmp.height)
        val square = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
        context.filesDir.listFiles { f -> f.name.startsWith("avatar_") }?.forEach { it.delete() }
        val out = File(context.filesDir, "avatar_${System.currentTimeMillis()}.jpg")
        FileOutputStream(out).use { square.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        out.absolutePath
    }.getOrNull()
}
