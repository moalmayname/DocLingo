package com.doclingo.translator.document

/**
 * Natural alphanumeric comparator for CBZ archive entries so that
 * "page2.jpg" sorts before "page10.jpg" and "ch1/p2.png" sorts before "ch1/p11.png".
 */
object NaturalOrderComparator : Comparator<String> {

    private val SUPPORTED_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif")

    fun isSupportedImageEntry(entryName: String): Boolean {
        if (entryName.endsWith("/")) return false
        val normalized = entryName.replace('\\', '/')
        val segments = normalized.split('/')
        if (segments.any { it.startsWith(".") || it.equals("__MACOSX", ignoreCase = true) }) {
            return false
        }
        val fileName = segments.lastOrNull().orEmpty()
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in SUPPORTED_IMAGE_EXTENSIONS
    }

    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        val lenA = a.length
        val lenB = b.length

        while (i < lenA && j < lenB) {
            val chA = a[i]
            val chB = b[j]

            if (chA.isDigit() && chB.isDigit()) {
                val startA = i
                while (i < lenA && a[i].isDigit()) i++
                val startB = j
                while (j < lenB && b[j].isDigit()) j++

                val numA = a.substring(startA, i).trimStart('0')
                val numB = b.substring(startB, j).trimStart('0')

                if (numA.length != numB.length) {
                    return numA.length.compareTo(numB.length)
                }
                val cmp = numA.compareTo(numB)
                if (cmp != 0) return cmp
                // Tie-break by raw digit count (e.g., "01" vs "1")
                val rawLenCmp = (i - startA).compareTo(j - startB)
                if (rawLenCmp != 0) return rawLenCmp
            } else {
                val lowerA = chA.lowercaseChar()
                val lowerB = chB.lowercaseChar()
                if (lowerA != lowerB) {
                    return lowerA.compareTo(lowerB)
                }
                i++
                j++
            }
        }
        return (lenA - i).compareTo(lenB - j)
    }
}
