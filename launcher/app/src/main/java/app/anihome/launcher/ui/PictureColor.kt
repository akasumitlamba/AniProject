package app.anihome.launcher.ui

/** Picks the colour a picture is known by, from a small sample of its ARGB pixels. */
internal object PictureColor {
    /**
     * The most common colour, with vivid ones counting far more than white, black and grey, which
     * only win when there is nothing else. A picture that is only near-white has no colour of its own: null.
     */
    fun dominant(pixels: IntArray): Int? {
        val weight = HashMap<Int, Float>(); val sum = HashMap<Int, IntArray>()
        for (p in pixels) {
            if (p ushr 24 < 128) continue
            val r = p shr 16 and 255; val g = p shr 8 and 255; val b = p and 255
            val chroma = (maxOf(r, g, b) - minOf(r, g, b)) / 255f
            val key = (r shr 5 shl 6) or (g shr 5 shl 3) or (b shr 5)
            weight[key] = (weight[key] ?: 0f) + .03f + chroma
            sum.getOrPut(key) { IntArray(4) }.let { it[0] += r; it[1] += g; it[2] += b; it[3]++ }
        }
        val best = weight.maxByOrNull { it.value }?.key ?: return null
        val (r, g, b) = sum.getValue(best).let { Triple(it[0] / it[3], it[1] / it[3], it[2] / it[3]) }
        if (minOf(r, g, b) > 215) return null
        return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
    }
}
