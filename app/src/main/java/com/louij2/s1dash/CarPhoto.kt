package com.louij2.s1dash

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * A photo of your own car for the start-up and the Car menu, kept in the app's private storage.
 * A cut-out PNG (transparent background) looks best; any photo works. Scaled to at most
 * [MAX_W] wide on the way in so the WebView gets a small data URL. The start-up logo ([LOGO])
 * is kept the same way: it's whatever picture you choose, and it never leaves this device.
 */
object CarPhoto {
    private const val MAX_W = 1600
    const val CAR = "carphoto"
    const val LOGO = "intrologo"
    private fun file(ctx: Context, what: String) = File(ctx.filesDir, "$what.bin")
    private fun typeFile(ctx: Context, what: String) = File(ctx.filesDir, "$what.type")

    /** Read, scale and store the picked image. Returns an error message, or null when stored. */
    fun store(ctx: Context, uri: Uri, what: String = CAR): String? {
        try {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return "Couldn't open that file"
            val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return "That isn't a picture S1 Dash can read"
            val bmp = if (src.width > MAX_W) Bitmap.createScaledBitmap(src, MAX_W, src.height * MAX_W / src.width, true) else src
            val out = ByteArrayOutputStream()
            val png = bmp.hasAlpha()
            bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, out)
            file(ctx, what).writeBytes(out.toByteArray())
            typeFile(ctx, what).writeText(if (png) "image/png" else "image/jpeg")
            return null
        } catch (e: Exception) {
            return "Couldn't read that picture: ${e.message}"
        }
    }

    /** The stored photo as a data URL, or "" when there is none. */
    fun dataUrl(ctx: Context, what: String = CAR): String {
        val f = file(ctx, what)
        if (!f.exists()) return ""
        val type = typeFile(ctx, what).takeIf { it.exists() }?.readText() ?: "image/png"
        return "data:$type;base64," + Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
    }

    fun clear(ctx: Context, what: String = CAR) {
        file(ctx, what).delete()
        typeFile(ctx, what).delete()
    }
}
