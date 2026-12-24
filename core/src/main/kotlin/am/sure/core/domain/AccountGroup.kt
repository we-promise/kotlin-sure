package am.sure.core.domain

/** Cross-currency net worth always comes from the server. A group total only describes comparable balances. */
enum class AccountGroup {
    Cash, Investments, Property, Credit;

    companion object {
        fun of(account: Account): AccountGroup {
            val kind = account.kind.orEmpty().lowercase()
            return when {
                "invest" in kind -> Investments
                account.liability || "credit" in kind -> Credit
                "property" in kind || "real_estate" in kind -> Property
                else -> Cash
            }
        }
        fun subtotal(accounts: List<Account>): Money? {
            if (accounts.size < 2 || accounts.any { it.liability != accounts.first().liability }) return null
            val currency = accounts.first().balance.currency
            if (accounts.any { it.balance.currency != currency }) return null
            return Money(accounts.sumOf { it.shownBalance.amount }, currency)
        }
    }
}
