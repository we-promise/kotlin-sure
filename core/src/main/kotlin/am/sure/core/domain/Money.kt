package am.sure.core.domain

import am.sure.core.api.requireData
import am.sure.core.api.validInput
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

object DecimalCodec : KSerializer<BigDecimal> {
    override val descriptor = PrimitiveSerialDescriptor("Decimal", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder) = exactDecimal(decoder.decodeString())
    override fun serialize(encoder: Encoder, value: BigDecimal) = encoder.encodeString(value.toPlainString())
}

internal fun exactDecimal(raw: String): BigDecimal {
    requireData(raw.length in 1..128)
    val value = raw.toBigDecimalOrNull() ?: throw am.sure.core.api.Failure(am.sure.core.api.Problem.Malformed)
    requireData(value.scale() in -64..64 && value.precision() <= 64)
    return value
}

// The pinned registry includes non-ISO currencies and fifths. Android's ISO registry alone is insufficient.
private val supported = "AED AFN ALL AMD ANG AOA ARS AUD AWG AZN BAM BBD BDT BGN BHD BIF BMD BND BOB BRL BSD BTC BTN BWP BYN BYR BZD CAD CDF CHF CLF CLP CNH CNY COP CRC CUC CUP CVE CZK DJF DKK DOGE DOP DZD EGP ERN ETB EUR FJD FKP GBP GBX GEL GGP GHS GIP GMD GNF GTQ GYD HKD HNL HTG HUF IDR ILS IMP INR IQD IRR ISK JEP JMD JOD JPY KES KGS KHR KMF KPW KRW KWD KYD KZT LAK LBP LKR LRD LSL LYD MAD MDL MGA MKD MMK MNT MOP MRU MUR MVR MWK MXN MYR MZN NAD NGN NIO NOK NPR NZD OMR PAB PEN PGK PHP PKR PLN PYG QAR RON RSD RUB RWF SAR SBD SCR SDG SEK SGD SHP SKK SLE SLL SOS SRD SSP STD STN SVC SYP SZL THB TJS TMT TND TOP TRY TTD TWD TZS UAH UGX USD USDC UYU UZS VES VND VUV WST XAF XAG XAU XBA XBB XBC XBD XCD XDR XFU XOF XPD XPF XPT XTS YER ZAR ZMK ZMW".split(" ").toSet()
private val whole = "BIF BYR CLP DJF GBX GNF HUF ISK JPY KMF KRW PYG RWF UGX VND VUV XAF XAG XAU XBA XBB XBC XBD XDR XOF XPD XPF XPT XTS".split(" ").toSet()
private val thousandths = setOf("BHD", "IQD", "JOD", "KWD", "LYD", "OMR", "TND")

private fun denominator(code: String): Int = when (code) {
    in whole -> 1
    "MGA", "MRU" -> 5
    in thousandths -> 1_000
    "CLF" -> 10_000
    "BTC", "DOGE" -> 100_000_000
    else -> 100
}

@Serializable
data class Money(@Serializable(with = DecimalCodec::class) val amount: BigDecimal, val currency: String) {
    init { requireData(currency in supported) }

    // Decimal scale reflects the wire format, not whether two monetary amounts are equal.
    override fun equals(other: Any?) = other is Money && currency == other.currency && amount.compareTo(other.amount) == 0
    override fun hashCode(): Int = 31 * currency.hashCode() + amount.stripTrailingZeros().hashCode()

    val digits: Int get() = when (val units = denominator(currency)) {
        5 -> 1
        else -> units.toString().length - 1
    }

    fun formatted(locale: Locale, plus: Boolean = false): String {
        val unit = try { Currency.getInstance(currency) } catch (_: IllegalArgumentException) { null }
        val format = if (unit == null) NumberFormat.getNumberInstance(locale)
            else NumberFormat.getCurrencyInstance(locale).apply { currency = unit }
        format.minimumFractionDigits = digits
        format.maximumFractionDigits = digits
        format.roundingMode = RoundingMode.HALF_EVEN
        return (if (plus && amount.signum() > 0) "+" else "") + format.format(amount) +
            (if (unit == null) " $currency" else "")
    }

    operator fun minus(other: Money): Money {
        require(currency == other.currency)
        return copy(amount = amount - other.amount)
    }

    companion object {
        fun minor(units: Long, currency: String): Money {
            requireData(units != Long.MIN_VALUE)
            val code = currency.uppercase(Locale.ROOT)
            return Money(units.toBigDecimal().divide(denominator(code).toBigDecimal()), code)
        }

        fun recorded(value: BigDecimal, currency: String): Money {
            validInput(value.scale() in -24..24 && value.precision() <= 32 && currency in supported)
            val units = value * denominator(currency).toBigDecimal()
            validInput(units.stripTrailingZeros().scale() <= 0 && units.abs() <= Long.MAX_VALUE.toBigDecimal())
            return Money(value, currency)
        }

        fun entered(raw: String, currency: String): Money {
            val normalized = raw.trim().replace(',', '.')
            validInput(normalized.length <= 32 && normalized.matches(Regex("""[0-9]+(\.[0-9]+)?""")))
            val value = normalized.toBigDecimal()
            validInput(value.signum() > 0)
            return recorded(value, currency)
        }
    }
}
