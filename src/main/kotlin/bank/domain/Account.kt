package bank.domain

import java.time.Instant
import java.util.Currency

data class Account(val number: AccountNumber, val ownerName: String, val balance: Money, val openedAt: Instant) {
    init {
        requireValidOwnerName(ownerName)
    }

    val currency: Currency get() = balance.currency
}

/** Longest owner name accepted; sized for a typical bank name field (e.g. a VARCHAR(140) column). */
const val MAX_OWNER_NAME_LENGTH = 140

/**
 * An owner name is non-blank, at most [MAX_OWNER_NAME_LENGTH] characters, has no leading or trailing
 * whitespace and contains no control characters (newlines, tabs, NUL). Callers trim input before
 * building a command; the domain rejects rather than silently changing what it was given.
 */
internal fun requireValidOwnerName(name: String) {
    require(name.isNotBlank()) { "Owner name must not be blank" }
    require(name.length <= MAX_OWNER_NAME_LENGTH) { "Owner name must be at most $MAX_OWNER_NAME_LENGTH characters" }
    require(name == name.trim()) { "Owner name must not start or end with whitespace" }
    require(name.none { it.isISOControl() }) { "Owner name must not contain control characters" }
}
