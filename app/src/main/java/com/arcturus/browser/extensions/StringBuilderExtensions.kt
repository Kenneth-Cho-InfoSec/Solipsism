package com.arcturus.browser.extensions

private const val SPACE = ' '
private const val EMPTY = ""

/**
 * Replace the first string found in a string builder with another string.
 *
 * @param toReplace The string to replace.
 * @param replacement The replacement string.
 */
fun StringBuilder.inlineReplace(toReplace: String, replacement: String) {
    val index = indexOf(toReplace)
    if (index >= 0) {
        replace(index, index + toReplace.length, replacement)
    }
}

/**
 * Replace the first char wound in a string builder with another char.
 *
 * @param toReplace The char to replace.
 * @param replacement The replacement char.
 */
fun StringBuilder.inlineReplaceChar(toReplace: Char, replacement: Char) {
    val index = indexOf(toReplace)
    if (index >= 0) {
        setCharAt(index, replacement)
    }
}

/**
 * Trims a string builder of any spaces at the beginning and end.
 */
fun StringBuilder.inlineTrim() {
    var replacements = 0
    for (i in length - 1 downTo 0) {
        if (this[i] == SPACE) {
            replacements++
        } else {
            break
        }
    }
    if (replacements > 0) {
        setLength(length - replacements)
    }

    var newStartIndex = 0
    for (element in this) {
        if (element == SPACE) {
            newStartIndex++
        } else {
            break
        }
    }
    if (newStartIndex > 0) {
        replace(0, newStartIndex, EMPTY)
    }
}

/**
 * Determines equality between a string builder and a string.
 *
 * @param equal the string.
 * @return true if the string represented by the string builder is equal to the string.
 */
fun StringBuilder.stringEquals(equal: String): Boolean = contentEquals(equal)

/**
 * Creates a sub-string builder from the current string builder.
 *
 * @param start the starting index.
 * @param end the ending index, must be greater than [start].
 * @return a string builder that contains the characters between the indices.
 */
fun StringBuilder.substringToBuilder(start: Int, end: Int): StringBuilder {
    require(end > start) { "End must be greater than start." }
    return StringBuilder(end - start).append(this, start, end)
}
