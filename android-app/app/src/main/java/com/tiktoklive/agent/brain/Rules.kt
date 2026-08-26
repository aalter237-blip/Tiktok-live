package com.tiktoklive.agent.brain

import com.tiktoklive.agent.core.AppSettings
import com.tiktoklive.agent.core.Filters
import com.tiktoklive.agent.core.QueueItem
import kotlin.random.Random

/**
 * عقل القواعد العربي — مطابق لقواعد نسخة الويب (src/brain/rules.js).
 * يعمل فوراً بدون أي مفتاح أو إنترنت: سعر، رابط، ترحيب، توصيل، بوت، شكر، مديح.
 */
object Rules {

    private fun pick(arr: List<String>): String = arr[Random.nextInt(arr.size)]

    private val INTENT_PRICE = listOf(
        "كم السعر", "كم سعر", "بكم", "بكام", "وش السعر", "وش سعر", "السعر", "السعر كم",
        "سعره", "سعرها", "بقد ايه", "قد ايه", "جم", "كام", "تكلف", "price", "how much", "howmuch"
    )
    private val INTENT_LINK = listOf(
        "الرابط", "رابط", "لينك", "اللينك", "لينكك", "كيف اطلب", "كيف اشتري", "وين اطلب",
        "وين القاه", "وين الاقيه", "وين نلقاه", "حسابكم", "حسابك", "موقعكم", "موقعك",
        "بايو", "البايو", "link", "bio", "اطلب", "أطلب", "order", "كيف نطلب"
    )
    private val INTENT_GREETING = listOf(
        "هلا", "هلو", "هاي", "مرحبا", "مرحبتين", "السلام عليكم", "سلام عليكم", "صباح الخير",
        "مساء الخير", "مسا الخير", "اهلا", "أهلا", "حيالله", "ياهلا", "نورتو", "نورتوا",
        "hello", "hi ", "hi", "هايي"
    )
    private val INTENT_SHIPPING = listOf(
        "توصيل", "شحن", "دليفري", "توصلون", "توصلكم", "التوصيل", "deliver", "shipping",
        "وين توصلون", "دفع عند الاستلام", "كاش"
    )
    private val INTENT_BOT = listOf(
        "بوت", "روبوت", "روبت", "ذكاء اصطناعي", "ذكاء", "انسان", "إنسان", "حقيقي",
        "انت واحد", "انتي", "مين يرد", "مين يكلمي", "ردك الياي", "robot", "bot ", "ai ", "ذكيا"
    )
    private val INTENT_THANKS = listOf(
        "يعطيك العافية", "الله يعطيك", "شكرا", "مشكور", "تسلم", "يسلمو", "ثانكس",
        "thanks", "thank you", "جزاك الله"
    )
    private val INTENT_PRAISE = listOf(
        "حلو", "جميل", "ممتاز", "رهيب", "ما شاء الله", "ماشاء الله", "قمر", "فنان",
        "كفو", "ودي", "ابداع", "إبداع", "تحفه", "تحفة", "روعه", "روعة", "أحلى", "احلى"
    )
    private val QUESTION_MARKS = listOf("؟", "?")
    private val QUESTION_WORDS = listOf("وش ", "ليش ", "متى ", "وين ", "كيف ", "هل ", "ايش ", "إيش ", "امتى ", "ليش", "شنو ")

    private fun matches(text: String, words: List<String>): Boolean {
        val tokens = text.replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
        for (w in words) {
            if (w.length <= 3) {
                if (tokens.contains(w)) return true
            } else if (text.contains(w)) {
                return true
            }
        }
        return false
    }

    private fun detectIntent(text: String, norm: String): String {
        if (matches(norm, INTENT_BOT)) return "bot"
        if (matches(norm, INTENT_PRICE)) return "price"
        if (matches(norm, INTENT_LINK)) return "link"
        if (matches(norm, INTENT_SHIPPING)) return "shipping"
        if (matches(norm, INTENT_THANKS)) return "thanks"
        if (matches(norm, INTENT_PRAISE)) return "praise"
        if (matches(norm, INTENT_GREETING)) return "greeting"
        if (QUESTION_MARKS.any { text.contains(it) } || matches(norm, QUESTION_WORDS)) return "question"
        return "general"
    }

    /**
     * رد على تعليق بالقواعد المحلية
     * @return الرد أو null إذا كان الأفضل الصمت
     */
    fun generateRulesReply(text: String, settings: AppSettings, chanceBaseline: Double = 0.35): String? {
        val norm = Filters.normalizeArabic(text)
        val intent = detectIntent(text, norm)
        val seller = settings.sellerName.ifBlank { "صاحب البث" }

        return when (intent) {
            "price" -> {
                val p = settings.productPrice
                if (p.isNotBlank()) {
                    val notes = settings.productNotes
                    pick(
                        listOf(
                            "السعر $p${if (notes.isNotBlank()) "، و$notes" else ""}",
                            "سؤال متكرر، السعر $p والتوصيل متوفر",
                            "يا هلا، السعر $p"
                        )
                    )
                } else {
                    "سؤال حلو، $seller بيفصّلك كل التفاصيل"
                }
            }

            "link" -> {
                val l = settings.productLink
                if (l.isNotBlank()) pick(listOf("تلقونه $l", "الطلب من $l"))
                else "كل التفاصيل والطلب من $seller مباشرة"
            }

            "shipping" -> {
                val n = settings.productNotes
                if (n.isNotBlank()) n else "التوصيل متوفر، واسأل $seller عن منطقتك"
            }

            "greeting" -> pick(listOf("يا هلا وغلا فيك", "حياك الله، نورت البث", "أهلا فيك، تفضل معنا"))

            "bot" -> "صراحة أنا مساعد ذكي صوتي، أساعد في الرد على استفساراتكم خلال البث"

            "thanks" -> pick(listOf("الله يعافيك", "تسلم يا غالي", "يا هلا فيك"))

            "praise" -> pick(listOf("الله يسلمك", "تسلم، ذوقك العالي", "يا بعد حيي"))

            "question" -> pick(
                listOf(
                    "سؤال واضح، $seller بيجاوبك بالتفصيل",
                    "وش رايك تخلي السؤال بصوت عالي عشان نرد عليك"
                )
            )

            else -> {
                // ما نرد على كل تعليق — نسبة قابلة للضبط حتى ما يصير إزعاج
                if (Random.nextDouble() < chanceBaseline) {
                    pick(listOf("سمعناك يا بطل", "كلامك سمعناه", "تفاعل جميل، يسعدنا", "حياك الله"))
                } else {
                    null
                }
            }
        }
    }

    /** ردود الأحداث (هدية/فولو/دخول/مشاركة/لايك) — قوالب بدون نموذج */
    fun generateEventReply(item: QueueItem): String? {
        val name = item.user
        return when (item.type) {
            QueueItem.Type.GIFT -> {
                val gift = item.giftName.ifBlank { "هدية" }
                val cnt = if (item.repeat > 1) " × ${item.repeat}" else ""
                pick(
                    listOf(
                        "الله يعطيك العافية $name على $gift$cnt، تسلم يدك",
                        "يا سلام عليك $name، $gift$cnt وصلت، ما قصرت",
                        "مشكور $name على $gift$cnt، ذوقك الرفيع"
                    )
                )
            }

            QueueItem.Type.FOLLOW -> pick(
                listOf(
                    "حياك الله $name كمتابع جديد، نورت العائلة",
                    "أهلا بك $name، فرحنا بفولوك",
                    "$name من متابعينا الجدد، يا هلا فيك"
                )
            )

            QueueItem.Type.SHARE -> pick(
                listOf(
                    "مشكور $name على المشاركة، ما قصرت",
                    "$name شارك البث، الله يجزاك خير"
                )
            )

            QueueItem.Type.JOIN -> pick(
                listOf(
                    "يا هلا بالجالسين الجدد، نورتوا البث",
                    "أهلا فيكم جميعاً، تفضلوا معنا"
                )
            )

            QueueItem.Type.LIKE -> pick(
                listOf(
                    "اللايكات واصلة، الله يجزاكم خير",
                    "قلوبكم وصلت، ما شاء الله"
                )
            )

            QueueItem.Type.CHAT -> null
        }
    }
}
