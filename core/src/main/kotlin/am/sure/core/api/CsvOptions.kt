package am.sure.core.api

data class CsvOptions(
    val account: String? = null, val columns: Columns = Columns(),
    val date: String? = null, val number: String? = null, val sign: String? = null, val separator: String? = null,
) {
    fun file(text: String) = Csv(text, account, columns, date, number, sign, separator)

    fun guess(headers: List<String>): CsvOptions {
        if (columns != Columns()) return this
        fun find(vararg names: String): String? = names.firstNotNullOfOrNull { name ->
            headers.firstOrNull { it.trim().equals(name, ignoreCase = true) }
        }
        return copy(columns = Columns(
            date = find("date", "transaction date", "posted date", "booking date"),
            amount = find("amount", "value"),
            name = find("name", "description", "payee", "merchant", "memo"),
            category = find("category"), tags = find("tags"), notes = find("notes", "note"),
            account = find("account"), currency = find("currency"),
        ))
    }
}
