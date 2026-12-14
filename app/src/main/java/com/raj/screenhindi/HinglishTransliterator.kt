package com.raj.screenhindi

/**
 * Simple Devanagari -> Roman (Hinglish) transliterator.
 * Approximate on purpose: it makes Hindi readable in Roman script,
 * it does not try to be a perfect linguistic transliteration.
 */
object HinglishTransliterator {

    // Consonant stems (without the inherent "a")
    private val consonants = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "ng",
        'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "ny",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n",
        'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m",
        'य' to "y", 'र' to "r", 'ल' to "l", 'व' to "v",
        'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h"
    )

    // Consonant + nukta combinations, e.g. ड + ़ = ड़
    private val nuktaForms = mapOf(
        "ड़" to "r", "ढ़" to "rh", "क़" to "q", "ख़" to "kh",
        "ग़" to "gh", "ज़" to "z", "फ़" to "f"
    )

    // Independent vowels
    private val vowels = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee", 'उ' to "u",
        'ऊ' to "oo", 'ऋ' to "ri", 'ए' to "e", 'ऐ' to "ai",
        'ओ' to "o", 'औ' to "au", 'ऑ' to "o"
    )

    // Dependent vowel signs (matras) - replace the inherent "a"
    private val matras = mapOf(
        'ा' to "aa", 'ि' to "i", 'ी' to "ee", 'ु' to "u", 'ू' to "oo",
        'ृ' to "ri", 'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au",
        'ॉ' to "o", 'ॅ' to "e"
    )

    private const val HALANT = '्'
    private const val NUKTA = '़'

    fun convert(input: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when {
                consonants.containsKey(c) -> {
                    // Handle nukta forms like ड़, ज़
                    var stem = consonants[c]!!
                    var consumed = 1
                    if (i + 1 < input.length && input[i + 1] == NUKTA) {
                        val combined = "$c$NUKTA"
                        val nuktaStem = nuktaForms[combined]
                        if (nuktaStem != null) {
                            stem = nuktaStem
                            consumed = 2
                        }
                    }
                    val next = input.getOrNull(i + consumed)
                    when {
                        next != null && matras.containsKey(next) -> {
                            out.append(stem).append(matras[next])
                            i += consumed + 1
                        }
                        next == HALANT -> {
                            out.append(stem)
                            i += consumed + 1
                        }
                        else -> {
                            out.append(stem).append('a')
                            i += consumed
                        }
                    }
                }
                vowels.containsKey(c) -> {
                    out.append(vowels[c])
                    i++
                }
                c == 'ं' || c == 'ँ' -> { out.append('n'); i++ } // anusvara / chandrabindu
                c == 'ः' -> { out.append('h'); i++ }              // visarga
                c == HALANT || c == NUKTA -> i++                  // stray sign, skip
                c in '०'..'९' -> { out.append('0' + (c - '०')); i++ } // Devanagari digits
                else -> { out.append(c); i++ }                    // spaces, punctuation, Latin, digits
            }
        }
        return dropWordFinalA(out.toString())
    }

    /**
     * Hindi usually drops the final inherent "a" in speech:
     * dina -> din, ghara -> ghar. Keep it for short words and
     * words ending in aa/ya/wa where it is normally pronounced.
     */
    private fun dropWordFinalA(text: String): String {
        return text.split(' ').joinToString(" ") { word ->
            val clean = word.trimEnd('.', ',', '!', '?', ':', ';')
            val suffix = word.removePrefix(clean)
            if (clean.length > 3 && clean.endsWith("a") &&
                !clean.endsWith("aa") && !clean.endsWith("ya") && !clean.endsWith("wa")
            ) {
                clean.dropLast(1) + suffix
            } else word
        }
    }
}
