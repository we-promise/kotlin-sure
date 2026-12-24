package am.sure.core.domain

import java.math.BigDecimal
import java.time.LocalDate

data class Security(
    val id: String, val ticker: String, val name: String?, val kind: String? = null, val exchange: String? = null,
    val country: String? = null, val offline: Boolean = false, val website: String? = null, val firstPrice: LocalDate? = null,
)

data class Holding(
    val id: String, val account: Label, val security: Security, val date: LocalDate, val quantity: BigDecimal,
    val price: String, val amount: String, val currency: String, val averageCost: String?,
)

data class Trade(
    val id: String, val account: Label, val security: Security?, val date: LocalDate, val name: String,
    val quantity: BigDecimal, val price: String, val amount: String, val currency: String, val category: String?,
    val activity: String?, val notes: String?,
) {
    val side get() = when (activity?.lowercase()) {
        "buy" -> Side.Buy
        "sell" -> Side.Sell
        else -> if (quantity.signum() < 0) Side.Sell else Side.Buy
    }
}

enum class Side { Buy, Sell }
data class Terms(val side: Side, val quantity: BigDecimal, val price: BigDecimal)
data class Price(val date: LocalDate, val value: Money, val provisional: Boolean)
