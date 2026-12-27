package io.github.nikhil914.pdfapp.speech

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LanguagesTest {
    @Test
    fun tellsLatinLanguagesByTheirWords() {
        val samples = mapOf(
            "en" to "The keeper of the lighthouse climbed the stairs every evening and never once counted them.",
            "de" to "Der Wärter ging jeden Abend die Treppe hinauf und hat sie nicht ein einziges Mal gezählt.",
            "fr" to "Le gardien du phare montait les marches tous les soirs et ne les comptait pas dans sa tête.",
            "es" to "El guarda del faro subía la escalera todas las noches y no contaba los peldaños en voz alta.",
            "it" to "Il guardiano del faro saliva le scale ogni sera e non contava mai i gradini che erano più di cento.",
            "pt" to "O guarda do farol subia a escada à noite e não contava os degraus em voz alta, mas sabia que são muitos.",
            "nl" to "De wachter van de vuurtoren liep elke avond de trap op en heeft de treden niet een keer geteld.",
            "pl" to "Latarnik co wieczór wchodził po schodach na górę i nigdy ich nie liczył, bo to było dla niego za dużo.",
            "tr" to "Fener bekçisi her akşam merdivenleri çıkardı ve bir kez olsun saymadı, çünkü bu onun için çok önemli değildi.",
            "sv" to "Vaktmästaren gick upp för trappan varje kväll och räknade inte stegen, men han visste att det var många av dem.",
            "da" to "Fyrpasseren gik op ad trappen hver aften og talte ikke trinnene, men han vidste at der var mange af dem.",
            "no" to "Fyrvokteren gikk opp trappen hver kveld og telte ikke trinnene, men han visste at det var mange av dem etter så lang tid.",
            "id" to "Penjaga mercusuar itu naik tangga setiap malam dan tidak pernah menghitung anak tangga yang ada di sana.",
            "vi" to "Người gác hải đăng leo cầu thang mỗi tối và không bao giờ đếm các bậc thang trong đó.",
        )
        for ((language, text) in samples) assertEquals(language, languageOf(text), text)
    }

    @Test
    fun tellsOtherScripts() {
        val samples = mapOf(
            "ar" to "صعد الحارس الدرج كل مساء ولم يعد الدرجات",
            "fa" to "نگهبان هر شب از پله‌ها بالا می‌رفت",
            "ur" to "وہ ہر شام سیڑھیاں چڑھتا تھا اور انہیں نہیں گنتا تھا",
            "he" to "השומר עלה במדרגות כל ערב",
            "hi" to "पहरेदार हर शाम सीढ़ियाँ चढ़ता था",
            "bn" to "প্রহরী প্রতি সন্ধ্যায় সিঁড়ি বেয়ে উঠত",
            "ta" to "காவலர் ஒவ்வொரு மாலையும் படிகளில் ஏறினார்",
            "te" to "కాపలాదారు ప్రతి సాయంత్రం మెట్లు ఎక్కేవాడు",
            "ml" to "കാവൽക്കാരൻ എല്ലാ വൈകുന്നേരവും പടികൾ കയറി",
            "gu" to "ચોકીદાર દરરોજ સાંજે સીડી ચડતો",
            "kn" to "ಕಾವಲುಗಾರ ಪ್ರತಿ ಸಂಜೆ ಮೆಟ್ಟಿಲು ಹತ್ತುತ್ತಿದ್ದ",
            "pa" to "ਪਹਿਰੇਦਾਰ ਹਰ ਸ਼ਾਮ ਪੌੜੀਆਂ ਚੜ੍ਹਦਾ ਸੀ",
            "th" to "ผู้ดูแลประภาคารขึ้นบันไดทุกเย็น",
            "el" to "Ο φύλακας ανέβαινε τις σκάλες κάθε βράδυ",
            "ru" to "Смотритель каждый вечер поднимался по лестнице, и это был долгий путь",
            "uk" to "Доглядач щовечора піднімався сходами",
            "zh" to "守塔人每天晚上都爬上楼梯",
            "ja" to "灯台守は毎晩階段を上った",
            "ko" to "등대지기는 매일 저녁 계단을 올랐다",
        )
        for ((language, text) in samples) assertEquals(language, languageOf(text), text)
    }

    @Test
    fun doesNotGuess() {
        for (text in listOf("", "12 345", "Name", "Ada Lovelace London", "Kurt Gödel Brno", "OK 100%")) assertNull(languageOf(text), text)
    }

    @Test
    fun foreignNamesDoNotMislead() {
        assertEquals("en", languageOf("The town of Göttingen was the home of Gauß and of Emmy Noether, and it is still proud of them."))
        assertEquals("en", languageOf("The word for lighthouse in this language is маяк, and it was painted on the door of the tower."))
    }
}
