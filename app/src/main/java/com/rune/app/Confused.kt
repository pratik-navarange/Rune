package com.rune.app

/** Commonly confused pairs (affect / effect ...). Used for the "confused" chip and the Compare line. */
object Confused {
    private class P(val a: String, val ap: String, val ad: String, val b: String, val bp: String, val bd: String)

    private val list = listOf(
        P("affect", "verb", "to influence", "effect", "noun", "the result"),
        P("principal", "noun", "the head of a school, or main", "principle", "noun", "a basic rule or belief"),
        P("accept", "verb", "to receive or agree", "except", "prep", "other than"),
        P("advice", "noun", "a suggestion", "advise", "verb", "to give a suggestion"),
        P("complement", "noun", "something that completes", "compliment", "noun", "a kind remark"),
        P("council", "noun", "a group that decides", "counsel", "noun", "advice"),
        P("desert", "noun", "dry land", "dessert", "noun", "a sweet dish"),
        P("lose", "verb", "to fail to win or keep", "loose", "adj", "not tight"),
        P("personal", "adj", "private, of one person", "personnel", "noun", "the staff of a company"),
        P("stationary", "adj", "not moving", "stationery", "noun", "paper and pens"),
        P("than", "conj", "used to compare", "then", "adv", "at that time, next"),
        P("weather", "noun", "rain, sun, wind", "whether", "conj", "if"),
        P("farther", "adv", "more distant", "further", "adv", "more, additional"),
        P("imply", "verb", "to suggest without saying", "infer", "verb", "to work out from clues"),
        P("ensure", "verb", "to make sure", "insure", "verb", "to cover with insurance"),
        P("sensible", "adj", "practical", "sensitive", "adj", "easily hurt or affected"),
        P("emigrate", "verb", "to leave a country", "immigrate", "verb", "to enter a country to live"),
        P("elicit", "verb", "to draw out", "illicit", "adj", "illegal"),
        P("breath", "noun", "air taken in", "breathe", "verb", "to take in air"),
        P("device", "noun", "a tool or gadget", "devise", "verb", "to plan or invent"),
        P("lay", "verb", "to put down", "lie", "verb", "to rest flat"),
        P("economic", "adj", "about the economy", "economical", "adj", "saving money"),
        P("historic", "adj", "important in history", "historical", "adj", "about the past"),
        P("discreet", "adj", "careful, private", "discrete", "adj", "separate")
    )

    private val map = HashMap<String, Pair<String, String>>().also { m ->
        list.forEach { p ->
            val text = "${p.a} (${p.ap}) = ${p.ad} \u00B7 ${p.b} (${p.bp}) = ${p.bd}"
            m[p.a] = p.b to text
            m[p.b] = p.a to text
        }
    }

    fun partner(w: String): String? = map[w.lowercase()]?.first

    /** The comparison line, only when [prev] is this word's partner (you came here from it). */
    fun compare(w: String, prev: String): String? = map[w.lowercase()]?.takeIf { it.first == prev.lowercase() }?.second
}
