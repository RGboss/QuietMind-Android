package com.aivoice.copilot.data.local

data class LocalClassification(
    val category: String,
    val priority: String,
    val matchedKeywords: List<String>
)

object LocalClassifier {
    private val urgentKeywords = listOf(
        "urgent", "asap", "immediately", "emergency", "critical", "action required",
        "deadline today", "overdue", "final notice", "suspicious", "declined", "failed",
        "fraud", "alert"
    )
    private val financeKeywords = listOf(
        "payment", "bank", "invoice", "card", "transaction", "balance", "transfer",
        "refund", "billing", "wallet", "charge", "receipt", "salary", "deposit"
    )
    private val workKeywords = listOf(
        "meeting", "project", "deadline", "interview", "review", "calendar", "standup",
        "task", "ticket", "client", "report", "schedule", "team", "office"
    )
    private val socialKeywords = listOf(
        "message", "reply", "comment", "mention", "follow", "liked", "friend", "chat",
        "tagged", "shared", "dm"
    )
    private val promotionsKeywords = listOf(
        "sale", "discount", "coupon", "promo", "offer", "free shipping", "limited time",
        "newsletter", "deal"
    )
    private val systemKeywords = listOf(
        "update", "battery", "storage", "security", "backup", "permission", "system",
        "wifi", "network", "installed", "crash"
    )
    private val highKeywords = urgentKeywords
    private val mediumKeywords = listOf(
        "important", "today", "tomorrow", "reminder", "due", "confirm", "verify",
        "invoice", "meeting", "interview", "delivery", "deadline", "payment", "appointment"
    )
    private val lowKeywords = listOf(
        "sale", "discount", "coupon", "promo", "newsletter", "offer", "free shipping",
        "limited time", "tip", "suggested"
    )

    private val categoryRules = listOf(
        "urgent" to urgentKeywords,
        "finance" to financeKeywords,
        "work" to workKeywords,
        "social" to socialKeywords,
        "promotions" to promotionsKeywords,
        "system" to systemKeywords
    )

    fun classify(appName: String, title: String, body: String): LocalClassification {
        val titleLower = title.lowercase()
        val appLower = appName.lowercase()
        val bodyLower = body.lowercase()

        var category = "other"
        var matched = listOf<String>()
        for ((name, keywords) in categoryRules) {
            val hits = keywords.filter {
                titleLower.contains(it) || appLower.contains(it) || bodyLower.contains(it)
            }
            if (hits.isNotEmpty()) {
                category = name
                matched = hits
                break
            }
        }

        val combined = "$titleLower $appLower $bodyLower"
        val highHits = highKeywords.filter { combined.contains(it) }
        val mediumHits = mediumKeywords.filter { combined.contains(it) }
        val lowHits = lowKeywords.filter { combined.contains(it) }

        val priority = when {
            highHits.isNotEmpty() || category == "urgent" -> "high"
            mediumHits.isNotEmpty() || category in listOf("finance", "work", "social") -> "medium"
            lowHits.isNotEmpty() -> "low"
            else -> "low"
        }

        val allMatched = (matched + highHits + mediumHits).distinct()
        return LocalClassification(category, priority, allMatched)
    }
}
