package com.keyboard.app

/**
 * Multi-language keyboard layout definitions and offline Romaji -> Hiragana engine.
 * Supports common Latin layouts, Japanese (Romaji), Arabic, and Russian.
 */
object LanguageLayouts {

    enum class KeyboardOrder(val code: String, val title: String) {
        LANGUAGE("language", "Language default"),
        QWERTY("qwerty", "QWERTY"),
        ABC("abc", "ABC"),
        ZYX("zyx", "ZYX")
    }

    enum class KeyboardLang(val code: String, val displayName: String, val spaceLabel: String) {
        EN("en", "English", "English"),
        ID("id", "Indonesia", "Indonesia"),
        ES("es", "Español", "Español"),
        FR("fr", "Français (AZERTY)", "Français"),
        DE("de", "Deutsch (QWERTZ)", "Deutsch"),
        PT("pt", "Português", "Português"),
        IT("it", "Italiano", "Italiano"),
        TR("tr", "Türkçe", "Türkçe"),
        NL("nl", "Nederlands", "Nederlands"),
        PL("pl", "Polski", "Polski"),
        JA("ja", "日本語 (Romaji)", "日本語"),
        AR("ar", "العربية", "العربية"),
        RU("ru", "Русский", "Русский")
    }

    val arabicRows: List<List<String>> = listOf(
        listOf("ض", "ص", "ث", "ق", "ف", "غ", "ع", "ه", "خ", "ح", "ج"),
        listOf("ش", "س", "ي", "ب", "ل", "ا", "ت", "ن", "م", "ك", "ط"),
        listOf("ئ", "ء", "ؤ", "ر", "لا", "ى", "ة", "و", "ز", "ظ")
    )

    val russianRows: List<List<String>> = listOf(
        listOf("й", "ц", "у", "к", "е", "н", "г", "ш", "щ", "з", "х"),
        listOf("ф", "ы", "в", "а", "п", "р", "о", "л", "д", "ж", "э"),
        listOf("я", "ч", "с", "м", "и", "т", "ь", "б", "ю")
    )

    val latinRows: Map<KeyboardLang, List<String>> = mapOf(
        KeyboardLang.ES to listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"),
        KeyboardLang.FR to listOf("azertyuiop", "qsdfghjklm", "wxcvbn"),
        KeyboardLang.DE to listOf("qwertzuiop", "asdfghjklö", "yxcvbnm"),
        KeyboardLang.PT to listOf("qwertyuiop", "asdfghjklç", "zxcvbnm"),
        KeyboardLang.IT to listOf("qwertyuiop", "asdfghjklò", "zxcvbnm"),
        KeyboardLang.TR to listOf("qwertyuıop", "asdfghjklş", "zxcvbnmöç"),
        KeyboardLang.NL to listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"),
        KeyboardLang.PL to listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    )

    private val romajiMap: Map<String, String> = mapOf(
        // Vowels
        "a" to "あ", "i" to "い", "u" to "う", "e" to "え", "o" to "お",
        // K
        "ka" to "か", "ki" to "き", "ku" to "く", "ke" to "け", "ko" to "こ",
        "kya" to "きゃ", "kyu" to "きゅ", "kyo" to "きょ",
        // S
        "sa" to "さ", "shi" to "し", "si" to "し", "su" to "す", "se" to "せ", "so" to "そ",
        "sha" to "しゃ", "shu" to "しゅ", "sho" to "しょ",
        // T
        "ta" to "た", "chi" to "ち", "ti" to "ち", "tsu" to "つ", "tu" to "つ", "te" to "て", "to" to "と",
        "cha" to "ちゃ", "chu" to "ちゅ", "cho" to "ちょ",
        // N
        "na" to "な", "ni" to "に", "nu" to "ぬ", "ne" to "ね", "no" to "の",
        "nya" to "にゃ", "nyu" to "にゅ", "nyo" to "にょ",
        // H
        "ha" to "は", "hi" to "ひ", "fu" to "ふ", "hu" to "ふ", "he" to "へ", "ho" to "ほ",
        "hya" to "ひゃ", "hyu" to "ひゅ", "hyo" to "ひょ",
        // M
        "ma" to "ま", "mi" to "み", "mu" to "む", "me" to "め", "mo" to "も",
        "mya" to "みゃ", "myu" to "みゅ", "myo" to "みょ",
        // Y
        "ya" to "や", "yu" to "ゆ", "yo" to "よ",
        // R
        "ra" to "ら", "ri" to "り", "ru" to "る", "re" to "れ", "ro" to "ろ",
        "rya" to "りゃ", "ryu" to "りゅ", "ryo" to "りょ",
        // W & N
        "wa" to "わ", "wo" to "を", "nn" to "ん",
        // G, Z, D, B, P
        "ga" to "が", "gi" to "ぎ", "gu" to "ぐ", "ge" to "げ", "go" to "ご",
        "za" to "ざ", "ji" to "じ", "zi" to "じ", "zu" to "ず", "ze" to "ぜ", "zo" to "ぞ",
        "ja" to "じゃ", "ju" to "じゅ", "jo" to "じょ",
        "da" to "だ", "di" to "ぢ", "du" to "づ", "de" to "で", "do" to "ど",
        "ba" to "ば", "bi" to "び", "bu" to "ぶ", "be" to "べ", "bo" to "ぼ",
        "pa" to "ぱ", "pi" to "ぴ", "pu" to "ぷ", "pe" to "ぺ", "po" to "ぽ"
    )

    /**
     * Attempts to convert the trailing Romaji buffer into Hiragana.
     * Returns Pair(charsToDelete, convertedKana) or null if buffer is still incomplete.
     */
    fun matchRomajiSuffix(buffer: String): Pair<Int, String>? {
        val lower = buffer.lowercase()
        // Check 3-char, then 2-char, then 1-char vowel
        for (len in listOf(3, 2, 1)) {
            if (lower.length >= len) {
                val tail = lower.takeLast(len)
                val kana = romajiMap[tail]
                if (kana != null) {
                    return len to kana
                }
            }
        }
        // Double consonant -> small tsu (っ) e.g., "kk" -> "っ" + keep second k
        if (lower.length >= 2) {
            val a = lower[lower.length - 2]
            val b = lower[lower.length - 1]
            if (a == b && a in 'a'..'z' && a !in "aiueon") {
                return 2 to "っ$b"
            }
        }
        // Standalone 'n' followed by non-vowel/non-y/non-n
        if (lower.length >= 2 && lower[lower.length - 2] == 'n') {
            val next = lower[lower.length - 1]
            if (next !in "aiueoyn") {
                return 2 to "ん$next"
            }
        }
        return null
    }
}
