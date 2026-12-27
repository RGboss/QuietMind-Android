package com.aivoice.copilot.calls

data class CallScreeningOutcome(
    val screeningAction: String,
    val riskLevel: String,
    val suggestedReply: String,
    val logged: Boolean = true
)

object LocalCallScreener {
    private val highRiskTerms = listOf(
        "spam", "scam", "fraud", "phishing", "telemarketing", "telemarketer",
        "robocall", "auto warranty", "warranty", "prize", "lottery",
        "sweepstakes", "free gift", "you won", "winner", "pre-approved",
        "pre approved", "debt relief", "crypto", "bitcoin",
        "investment opportunity", "final notice", "act now",
        "limited time offer", "promotional", "promotion", "sales", "loan offer"
    )
    private val mediumRiskTerms = listOf(
        "unknown", "private", "withheld", "anonymous", "restricted",
        "unavailable", "no caller id", "blocked", "possible spam", "suspicious"
    )
    private val trustedTerms = listOf(
        "expected", "expecting", "family", "friend", "mom", "dad", "wife",
        "husband", "doctor", "hospital", "clinic", "school", "delivery",
        "courier", "appointment", "colleague", "coworker", "client", "work",
        "emergency"
    )

    fun screen(callerNumber: String, callerName: String, reason: String? = null): CallScreeningOutcome {
        val number = callerNumber.trim()
        val name = callerName.trim()
        val extra = reason.orEmpty().trim()
        val combined = "$name $extra".lowercase()
        val lowerNumber = number.lowercase()
        val looksPrivate = mediumRiskTerms.take(8).any { it in lowerNumber && it != "unknown" }
        val digits = number.filter { it.isDigit() }

        val action = when {
            highRiskTerms.any { it in combined } -> "reject"
            looksPrivate ||
                digits.isEmpty() ||
                digits.length < 7 ||
                digits.length > 15 ||
                digits.toSet().size <= 2 ||
                mediumRiskTerms.any { it in combined } -> {
                if (trustedTerms.any { it in combined }) "allow" else "silence"
            }
            else -> "allow"
        }
        val risk = when (action) {
            "reject" -> "high"
            "silence" -> "medium"
            else -> "low"
        }
        return CallScreeningOutcome(
            screeningAction = action,
            riskLevel = risk,
            suggestedReply = replyFor(action)
        )
    }

    fun replyFor(action: String): String = when (action) {
        "reject" -> "This call was blocked by QuietMind Call Screening."
        "silence" -> "I can't take your call right now. Please leave a voicemail or send a text message."
        else -> "Hello, how can I help you?"
    }
}
