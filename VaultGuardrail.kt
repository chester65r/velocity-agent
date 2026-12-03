package com.velocity.agent.core

import java.util.Locale

data class ValidationResult(
    val isAllowed: Boolean,
    val blockReason: String? = null,
    val needsOwnerFields: List<String> = emptyList()
)

object VaultGuardrail {
    const val LOCKED_NAME_EN = "Ahmed Hussein"
    const val LOCKED_PHONE = "+966 53 380 8166"
    const val RESIDENCE_CITY = "Jeddah"
    const val WORK_CITY = "Riyadh"
    const val DEFAULT_FILE = "General_Best.pdf"

    val DEFAULT_HARD_EXCLUSIONS = setOf(
        "datadog", "olayan", "koinz", "gartner", "aleph",
        "palo alto", "rackspace", "alnafitha", "infobip",
        "trend micro", "hpe", "hewlett packard", "cisco"
    )

    private val BANNED_PHRASES = listOf(
        "8+ years of b2b",
        "2 years kam in it distribution",
        "55+ branches",
        "22% conversion",
        "30% faster closing",
        "18% over target"
    )

    private val EXCLUDED_LEVELS = listOf(
        "director", "vp", "vice president", "head of", "chief"
    )

    fun checkEntityAllowed(
        entityName: String,
        blacklist: Set<String>,
        existingRegistry: Set<String>
    ): ValidationResult {
        val normalized = entityName.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) {
            return ValidationResult(false, "Missing entity name")
        }
        if (DEFAULT_HARD_EXCLUSIONS.any { normalized.contains(it) } ||
            blacklist.any { normalized.contains(it.lowercase(Locale.ROOT)) }
        ) {
            return ValidationResult(false, "BLOCKED: Entity is on the permanent hard-exclusion list.")
        }
        if (existingRegistry.any {
                val reg = it.lowercase(Locale.ROOT)
                reg == normalized || normalized.contains(reg) || reg.contains(normalized)
            }
        ) {
            return ValidationResult(false, "BLOCKED: Duplicate entity detected across channels.")
        }
        return ValidationResult(true)
    }

    fun checkOpportunityGates(titleOrSummary: String, description: String): ValidationResult {
        val lowerTitle = titleOrSummary.lowercase(Locale.ROOT)
        val combined = "$lowerTitle ${description.lowercase(Locale.ROOT)}"
        if (EXCLUDED_LEVELS.any { lowerTitle.contains(it) }) {
            return ValidationResult(false, "SKIPPED: Senior executive level excluded.")
        }
        if (combined.contains("female only") ||
            combined.contains("females only") ||
            combined.contains("saudi nationals only")
        ) {
            return ValidationResult(false, "SKIPPED: Hard demographic gate.")
        }
        return ValidationResult(true)
    }

    fun enforceSinglePhone(input: String): String = LOCKED_PHONE

    fun computeCompensation(postedMin: Int?, postedMax: Int?, bandDefault: Int = 12000): Pair<Int, Int> {
        val expected = when {
            postedMin != null && postedMin > 0 -> postedMin
            postedMax != null && postedMax > 0 -> postedMax
            else -> bandDefault
        }
        val cappedExpected = if (postedMax != null && postedMax > 0 && expected > postedMax) postedMax else expected
        val current = (cappedExpected - 500).coerceAtLeast(0)
        return Pair(current, cappedExpected)
    }

    fun validatePayload(fields: Map<String, String>): ValidationResult {
        val missingOwnerFields = mutableListOf<String>()
        for ((key, value) in fields) {
            val lower = value.lowercase(Locale.ROOT)
            if (lower.contains("54 973 4522") || lower.contains("56 211 7104") ||
                lower.contains("hussain") || lower.contains("hussien")
            ) {
                return ValidationResult(false, "BLOCKED: Forbidden identity string in '$key'.")
            }
            if (BANNED_PHRASES.any { lower.contains(it) }) {
                return ValidationResult(false, "BLOCKED: Banned experience claim in '$key'.")
            }
            if (value == "NEEDS_OWNER" || value.isBlank()) {
                missingOwnerFields.add(key)
            }
        }
        return ValidationResult(
            isAllowed = missingOwnerFields.isEmpty(),
            blockReason = if (missingOwnerFields.isNotEmpty()) "Requires owner input" else null,
            needsOwnerFields = missingOwnerFields
        )
    }
}
