package com.rahulgorai.navbike.maps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import com.rahulgorai.navbike.protocol.TbtFrame.Turn

/**
 * Feature 3: read the turn from the arrow picture Google Maps puts in its notification.
 *
 * The text is ambiguous surprisingly often ("Continue onto NH 48" can be a slight right),
 * but the arrow never is. There is no public mapping from Maps' icons to manoeuvres, so this
 * learns one: whenever the text is unambiguous ("Turn left"), the icon's 64-bit difference
 * hash is remembered against that turn. Later, when the text is vague, a near match
 * (Hamming distance <= 6) decides the arrow instead.
 */
object IconClassifier {
    private const val PREFS = "icon_hashes"
    private const val MAX_DISTANCE = 6
    private val table = HashMap<Long, Turn>()
    private var loaded = false
    private lateinit var appContext: Context

    fun init(context: Context) {
        appContext = context.applicationContext
        if (loaded) return
        val p = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.all.forEach { (k, v) ->
            val t = runCatching { Turn.valueOf(v as String) }.getOrNull()
            val h = k.toULongOrNull(16)?.toLong()
            if (t != null && h != null) table[h] = t
        }
        loaded = true
    }

    val learnedCount: Int get() = table.size

    fun forget() {
        table.clear()
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun hash(icon: Icon?): Long? {
        if (icon == null) return null
        return try {
            val d = icon.loadDrawable(appContext) ?: return null
            val bmp = Bitmap.createBitmap(9, 8, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            d.setBounds(0, 0, 9, 8)
            d.draw(c)
            dHash(IntArray(72) { i -> bmp.getPixel(i % 9, i / 9) })
        } catch (_: Exception) { null }
    }

    /** dHash over 9x8 pixels using alpha (Maps tints its arrows, so alpha carries the shape). */
    internal fun dHash(px: IntArray): Long {
        var h = 0L
        var bit = 0
        for (y in 0 until 8) for (x in 0 until 8) {
            val a = (px[y * 9 + x] ushr 24) and 0xFF
            val b = (px[y * 9 + x + 1] ushr 24) and 0xFF
            if (a > b) h = h or (1L shl bit)
            bit++
        }
        return h
    }

    fun learn(hash: Long, turn: Turn) {
        if (table[hash] == turn) return
        table[hash] = turn
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(hash.toULong().toString(16), turn.name).apply()
    }

    fun classify(hash: Long): Turn? {
        var best: Turn? = null
        var bestD = Int.MAX_VALUE
        for ((h, t) in table) {
            val d = java.lang.Long.bitCount(h xor hash)
            if (d < bestD) { bestD = d; best = t }
        }
        return if (bestD <= MAX_DISTANCE) best else null
    }
}
