package am.sure.core.domain

/** UTF-16 ranges preserve inline styling on the phone and allow the watch to receive masked text only. */
fun String.numericWords(): Sequence<IntRange> = sequence {
    var start = 0
    var index = 0
    var containsDigit = false
    while (index < length) {
        val point = codePointAt(index)
        val next = index + Character.charCount(point)
        if (Character.isWhitespace(point) || Character.isSpaceChar(point)) {
            if (containsDigit) yield(start until index)
            start = next
            containsDigit = false
        } else if (Character.isDigit(point)) containsDigit = true
        index = next
    }
    if (containsDigit) yield(start until length)
}

internal fun String.maskAmounts(): String = buildString {
    var start = 0
    for (word in this@maskAmounts.numericWords()) {
        append(this@maskAmounts, start, word.first)
        append("••••")
        start = word.last + 1
    }
    append(this@maskAmounts, start, this@maskAmounts.length)
}
