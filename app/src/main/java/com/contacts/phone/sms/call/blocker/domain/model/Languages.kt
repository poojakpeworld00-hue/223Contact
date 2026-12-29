package com.contacts.phone.sms.call.blocker.domain.model

/** From the design's Language screen: code, native name, English name, flag country, then the screen's own copy in that language. */
data class Lang(
    val code: String, val native: String, val english: String, val country: String,
    val title: String, val subtitle: String, val search: String, val cta: String,
) {
    /** Regional-indicator emoji flag from the ISO country code. */
    val flag: String get() = country.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
}

// Order: the design's list first (English, then Indian languages), then the rest.
val LANGUAGES = listOf(
    Lang("en", "English", "English", "us", "Language", "32 languages · change anytime in Settings", "Search language", "Continue"),
    Lang("hi", "हिन्दी", "Hindi", "in", "भाषा", "32 भाषाएँ · सेटिंग्स में कभी भी बदलें", "भाषा खोजें", "जारी रखें"),
    Lang("gu", "ગુજરાતી", "Gujarati", "in", "ભાષા", "32 ભાષાઓ · સેટિંગ્સમાં ગમે ત્યારે બદલો", "ભાષા શોધો", "ચાલુ રાખો"),
    Lang("mr", "मराठी", "Marathi", "in", "भाषा", "32 भाषा · सेटिंग्जमध्ये कधीही बदला", "भाषा शोधा", "पुढे चला"),
    Lang("ta", "தமிழ்", "Tamil", "in", "மொழி", "32 மொழிகள் · அமைப்புகளில் எப்போது வேண்டுமானாலும் மாற்றலாம்", "மொழியைத் தேடுக", "தொடரவும்"),
    Lang("te", "తెలుగు", "Telugu", "in", "భాష", "32 భాషలు · సెట్టింగ్‌లలో ఎప్పుడైనా మార్చండి", "భాషను వెతకండి", "కొనసాగించండి"),
    Lang("bn", "বাংলা", "Bengali", "in", "ভাষা", "৩২টি ভাষা · সেটিংসে যেকোনো সময় বদলান", "ভাষা খুঁজুন", "চালিয়ে যান"),
    Lang("kn", "ಕನ್ನಡ", "Kannada", "in", "ಭಾಷೆ", "32 ಭಾಷೆಗಳು · ಸೆಟ್ಟಿಂಗ್‌ಗಳಲ್ಲಿ ಯಾವಾಗ ಬೇಕಾದರೂ ಬದಲಾಯಿಸಿ", "ಭಾಷೆಯನ್ನು ಹುಡುಕಿ", "ಮುಂದುವರಿಸಿ"),
    Lang("ml", "മലയാളം", "Malayalam", "in", "ഭാഷ", "32 ഭാഷകൾ · ക്രമീകരണങ്ങളിൽ എപ്പോൾ വേണമെങ്കിലും മാറ്റാം", "ഭാഷ തിരയുക", "തുടരുക"),
    Lang("pa", "ਪੰਜਾਬੀ", "Punjabi", "in", "ਭਾਸ਼ਾ", "32 ਭਾਸ਼ਾਵਾਂ · ਸੈਟਿੰਗਾਂ ਵਿੱਚ ਕਦੇ ਵੀ ਬਦਲੋ", "ਭਾਸ਼ਾ ਖੋਜੋ", "ਜਾਰੀ ਰੱਖੋ"),
    Lang("ur", "اردو", "Urdu", "in", "زبان", "32 زبانیں · ترتیبات میں کبھی بھی تبدیل کریں", "زبان تلاش کریں", "جاری رکھیں"),
    Lang("es", "Español", "Spanish", "es", "Idioma", "32 idiomas · cámbialo cuando quieras en Ajustes", "Buscar idioma", "Continuar"),
    Lang("pt-BR", "Português (Brasil)", "Portuguese (Brazil)", "br", "Idioma", "32 idiomas · altere quando quiser em Configurações", "Pesquisar idioma", "Continuar"),
    Lang("id", "Bahasa Indonesia", "Indonesian", "id", "Bahasa", "32 bahasa · ubah kapan saja di Pengaturan", "Cari bahasa", "Lanjutkan"),
    Lang("ar", "العربية", "Arabic", "sa", "اللغة", "32 لغة · يمكنك تغييرها في أي وقت من الإعدادات", "ابحث عن لغة", "متابعة"),
    Lang("ru", "Русский", "Russian", "ru", "Язык", "32 языка · можно изменить в Настройках", "Поиск языка", "Продолжить"),
    Lang("vi", "Tiếng Việt", "Vietnamese", "vn", "Ngôn ngữ", "32 ngôn ngữ · đổi bất cứ lúc nào trong Cài đặt", "Tìm ngôn ngữ", "Tiếp tục"),
    Lang("tr", "Türkçe", "Turkish", "tr", "Dil", "32 dil · istediğiniz zaman Ayarlar’dan değiştirin", "Dil ara", "Devam et"),
    Lang("fr", "Français", "French", "fr", "Langue", "32 langues · modifiable à tout moment dans Paramètres", "Rechercher une langue", "Continuer"),
    Lang("de", "Deutsch", "German", "de", "Sprache", "32 Sprachen · jederzeit in den Einstellungen änderbar", "Sprache suchen", "Weiter"),
    Lang("th", "ไทย", "Thai", "th", "ภาษา", "32 ภาษา · เปลี่ยนได้ทุกเมื่อในการตั้งค่า", "ค้นหาภาษา", "ดำเนินการต่อ"),
    Lang("ja", "日本語", "Japanese", "jp", "言語", "32言語 · 設定からいつでも変更できます", "言語を検索", "続行"),
    Lang("ko", "한국어", "Korean", "kr", "언어", "32개 언어 · 설정에서 언제든지 변경 가능", "언어 검색", "계속"),
    Lang("fil", "Filipino", "Filipino", "ph", "Wika", "32 wika · palitan anumang oras sa Settings", "Maghanap ng wika", "Magpatuloy"),
    Lang("fa", "فارسی", "Persian", "ir", "زبان", "۳۲ زبان · هر زمان در تنظیمات قابل تغییر است", "جستجوی زبان", "ادامه"),
    Lang("it", "Italiano", "Italian", "it", "Lingua", "32 lingue · modificabile quando vuoi in Impostazioni", "Cerca lingua", "Continua"),
    Lang("pl", "Polski", "Polish", "pl", "Język", "32 języki · zmienisz go w każdej chwili w Ustawieniach", "Szukaj języka", "Dalej"),
    Lang("uk", "Українська", "Ukrainian", "ua", "Мова", "32 мови · змінюйте будь-коли в Налаштуваннях", "Пошук мови", "Продовжити"),
    Lang("ms", "Bahasa Melayu", "Malay", "my", "Bahasa", "32 bahasa · tukar bila-bila masa dalam Tetapan", "Cari bahasa", "Teruskan"),
    Lang("zh-TW", "繁體中文", "Chinese (Traditional)", "tw", "語言", "32 種語言 · 可隨時在設定中變更", "搜尋語言", "繼續"),
    Lang("nl", "Nederlands", "Dutch", "nl", "Taal", "32 talen · altijd te wijzigen in Instellingen", "Taal zoeken", "Doorgaan"),
    Lang("zh-CN", "简体中文", "Chinese (Simplified)", "cn", "语言", "32 种语言 · 可随时在设置中更改", "搜索语言", "继续"),
)
