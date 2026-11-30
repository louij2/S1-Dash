package com.louij2.s1dash

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * The dial pictures on the Android Auto tiles. Each picture's address holds what it shows
 * (arc, colour, text), so a reading that changes gets a new address and Android Auto
 * fetches it; one that doesn't is served from cache. Nothing private goes through here.
 */
class CarTileProvider : ContentProvider() {
    override fun onCreate() = true

    override fun getType(uri: Uri) = "image/png"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val tile = parse(uri) ?: throw java.io.FileNotFoundException(uri.toString())
        val dir = File(context!!.cacheDir, "tiles").also { it.mkdirs() }
        val f = File(dir, Integer.toHexString(uri.toString().hashCode()) + ".png")
        if (!f.exists()) {
            prune(dir)
            val tmp = File(f.path + ".tmp")
            tmp.outputStream().use { draw(tile).compress(Bitmap.CompressFormat.PNG, 100, it) }
            tmp.renameTo(f)
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun prune(dir: File) {
        val files = dir.listFiles() ?: return
        if (files.size > 300) files.sortedBy { it.lastModified() }.take(files.size - 200).forEach { it.delete() }
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        const val AUTHORITY = "com.louij2.s1dash.tiles"
        private const val SIZE = 256

        fun uri(t: CarRows.Tile): Uri = Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("v1")
            .appendPath(t.frac?.toString() ?: "n").appendPath(t.level.toString())
            .appendPath(t.big.ifEmpty { "_" }).appendPath(t.small.ifEmpty { "_" } + ".png").build()

        private fun parse(u: Uri): CarRows.Tile? {
            val p = u.pathSegments
            if (p.size != 5 || p[0] != "v1") return null
            val frac = if (p[1] == "n") null else p[1].toDoubleOrNull()?.coerceIn(0.0, 1.0) ?: return null
            val small = p[4].removeSuffix(".png")
            return CarRows.Tile(frac, p[2].toIntOrNull() ?: 0, p[3].take(8).let { if (it == "_") "" else it }, small.take(12).let { if (it == "_") "" else it })
        }

        private val SILVER = Color.rgb(0xd8, 0xdb, 0xde)
        private val TRACK = Color.rgb(0x3a, 0x3d, 0x42)
        private val RED = Color.rgb(0xd0, 0x10, 0x2a)
        private val AMBER = Color.rgb(0xf0, 0xa8, 0x1c)
        private val DIM = Color.rgb(0x8a, 0x8e, 0x93)

        /** S1 cluster style: dark face, 270° arc, silver when fine, amber or red when not; the value in the middle. */
        fun draw(t: CarRows.Tile): Bitmap {
            val b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = Color.rgb(0x12, 0x13, 0x15)
            c.drawRoundRect(RectF(0f, 0f, SIZE.toFloat(), SIZE.toFloat()), 28f, 28f, p)
            val selected = t.level == CarRows.Tile.SELECTED
            if (selected) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 10f; p.color = RED
                c.drawRoundRect(RectF(5f, 5f, SIZE - 5f, SIZE - 5f), 24f, 24f, p)
            }
            val arc = RectF(34f, 34f, SIZE - 34f, SIZE - 34f)
            p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = 18f
            p.color = TRACK
            c.drawArc(arc, 135f, 270f, false, p)
            val colour = when (t.level) { CarRows.Tile.ALARM -> RED; CarRows.Tile.WARN -> AMBER; CarRows.Tile.SELECTED -> RED; else -> SILVER }
            if (t.frac != null && t.frac > 0.0) {
                p.color = colour
                c.drawArc(arc, 135f, (270 * t.frac).toFloat().coerceAtLeast(2f), false, p)
            }
            p.style = Paint.Style.FILL
            p.textAlign = Paint.Align.CENTER
            p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            p.color = if (t.frac == null && !selected && t.small.isEmpty()) DIM else if (t.level == CarRows.Tile.ALARM) RED else Color.WHITE
            p.textSize = when { t.big.length <= 3 && t.big.all { it.isDigit() || it == '-' } -> 84f; t.big.length <= 3 -> 70f; t.big.length == 4 -> 64f; t.big.length == 5 -> 54f; else -> 44f }
            c.drawText(t.big, SIZE / 2f, SIZE / 2f + p.textSize * 0.36f, p)
            if (t.small.isNotEmpty()) {
                p.typeface = Typeface.DEFAULT
                p.color = DIM
                p.textSize = 30f
                c.drawText(t.small, SIZE / 2f, SIZE - 40f, p)
            }
            return b
        }
    }
}
