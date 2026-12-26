package io.github.madebymaybe.homestaydiary.domain

/** Rupee formatting with Indian digit grouping, e.g. Rs 1,25,000 becomes the rupee symbol + 1,25,000. */
object MoneyFormat {
    fun formatRupees(amount: Long): String {
        val negative = amount < 0
        val digits = kotlin.math.abs(amount).toString()
        val grouped = groupIndian(digits)
        return (if (negative) "-" else "") + "\u20B9" + grouped
    }

    /** For calendar descriptions, where the plain "Rs 5000" form is used. */
    fun formatRsPlain(amount: Long): String = "Rs ${amount.coerceAtLeast(0)}"

    fun groupIndian(digits: String): String {
        if (digits.length <= 3) return digits
        val lastThree = digits.takeLast(3)
        var rest = digits.dropLast(3)
        val parts = mutableListOf<String>()
        while (rest.length > 2) {
            parts.add(0, rest.takeLast(2))
            rest = rest.dropLast(2)
        }
        if (rest.isNotEmpty()) parts.add(0, rest)
        return parts.joinToString(",") + "," + lastThree
    }
}
