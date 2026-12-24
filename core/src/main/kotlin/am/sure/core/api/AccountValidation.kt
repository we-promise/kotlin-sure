package am.sure.core.api

import kotlinx.serialization.Serializable

/** Only the account-creation form can display these lines. The exception message is a fixed code. */
class AccountValidation internal constructor(val sentences: List<String>) : Failure(Problem.InvalidInput)

@Serializable private class Validation(val errors: List<String>? = null, val message: String? = null)
// ErrorResponse.details may also be an object. Only a flat array of messages is displayable.
@Serializable private class Details(val details: List<String>)

internal fun accountValidation(body: String, sensitive: List<String>): Failure {
    val generic = Failure(Problem.InvalidInput)
    if (body.length > 16_384) return generic
    val envelope = try { decode<Validation>(body) } catch (_: Failure) { return generic }
    val candidates = envelope.errors?.takeIf { it.isNotEmpty() }
        ?: (try { decode<Details>(body).details } catch (_: Failure) { null })?.takeIf { it.isNotEmpty() }
        ?: listOfNotNull(envelope.message)
    val sentences = candidates.asSequence().map(String::trim).filter { line ->
        line.isNotEmpty() && line.none { it.isISOControl() || it.category == CharCategory.FORMAT } &&
            sensitive.none { value -> value.isNotBlank() && line.contains(value, ignoreCase = true) }
    }.take(3).map { line ->
        if (line.length <= 160) line else line.substring(0, line.offsetByCodePoints(0, minOf(160, line.codePointCount(0, line.length))))
    }.toList()
    return if (sentences.isEmpty()) generic else AccountValidation(sentences)
}
