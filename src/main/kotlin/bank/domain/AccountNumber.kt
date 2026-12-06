package bank.domain

@JvmInline
value class AccountNumber(val value: String) : Comparable<AccountNumber> {
    init {
        require(value.length == LENGTH && value.all { it in '0'..'9' }) {
            "Account number must be $LENGTH digits: $value"
        }
        require(luhnCheckDigit(value.substring(0, LENGTH - 1)) == value.last() - '0') {
            "Account number has an invalid check digit: $value"
        }
    }

    override fun compareTo(other: AccountNumber): Int = value.compareTo(other.value)

    override fun toString(): String = value

    companion object {
        private const val LENGTH = 10
        private const val MAX_SEQUENCE = 999_999_999L

        fun fromSequence(sequence: Long): AccountNumber {
            require(sequence in 1..MAX_SEQUENCE) { "Sequence out of range 1..$MAX_SEQUENCE: $sequence" }
            val payload = sequence.toString().padStart(LENGTH - 1, '0')
            return AccountNumber(payload + luhnCheckDigit(payload))
        }

        private fun luhnCheckDigit(payload: String): Int {
            val sum = payload.reversed().mapIndexed { index, char ->
                val digit = char - '0'
                if (index % 2 == 0) (digit * 2).let { if (it > 9) it - 9 else it } else digit
            }.sum()
            return (10 - sum % 10) % 10
        }
    }
}
