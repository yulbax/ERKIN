package io.github.yulbax.erkin.data

import com.github.androidpasswordstore.sublimefuzzy.Fuzzy

fun fuzzyScore(query: String, text: String): Int? {
    val (matched, score) = Fuzzy.fuzzyMatch(query, text)
    return score.takeIf { matched }
}
