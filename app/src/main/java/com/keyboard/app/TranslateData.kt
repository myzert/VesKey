package com.keyboard.app

/** Language labels used by the Google Translate toolbar. */
object TranslateData {
    enum class Lang(val code: String, val displayName: String) {
        AUTO("auto", "Auto"),
        ID("id", "Indonesian"),
        EN("en", "English"),
        JA("ja", "Japanese"),
        AR("ar", "Arabic"),
        ES("es", "Spanish"),
        FR("fr", "French"),
        DE("de", "German"),
        KO("ko", "Korean"),
        ZH("zh", "Chinese"),
        JV("jv", "Javanese"),
        SU("su", "Sundanese")
    }

    fun targetLanguages(): List<Lang> = Lang.values().filter { it != Lang.AUTO }
}
