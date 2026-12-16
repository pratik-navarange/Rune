package com.rune.app

/** The forms line under a verb: "run · ran · running", or "give up · gave up · giving up". */
object Forms {
    private fun cvc(b: String) = (b.length == 3 || (b.length == 4 && b[0] !in "aeiou")) &&
        b.last() !in "aeiouwxy" && b[b.length - 2] in "aeiou" && b[b.length - 3] !in "aeiou"

    private fun ing(b: String) = when {
        b.endsWith("ie") -> b.dropLast(2) + "ying"
        b.endsWith("e") && !b.endsWith("ee") && !b.endsWith("oe") && !b.endsWith("ye") -> b.dropLast(1) + "ing"
        cvc(b) -> b + b.last() + "ing"
        else -> b + "ing"
    }

    private fun past(b: String) = when {
        b.endsWith("e") -> b + "d"
        b.endsWith("y") && b.length > 2 && b[b.length - 2] !in "aeiou" -> b.dropLast(1) + "ied"
        cvc(b) -> b + b.last() + "ed"
        else -> b + "ed"
    }

    fun line(word: String): String? {
        val parts = word.trim().lowercase().split(' ')
        val head = Store.lemma(parts[0])
        if (head.length < 2 || !head.all { it.isLetter() }) return null
        val rest = if (parts.size > 1) " " + parts.drop(1).joinToString(" ") else ""
        val f = if (head == "be") listOf("was", "were") else Store.irregular(head).ifEmpty { listOf(past(head)) }
        return (listOf(head) + f + ing(head)).joinToString(" \u00B7 ") { it + rest }
    }
}
