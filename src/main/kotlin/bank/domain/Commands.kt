package bank.domain

sealed interface BankCommand {
    val key: IdempotencyKey
}

data class OpenAccount(override val key: IdempotencyKey, val ownerName: String, val initialDeposit: Money) : BankCommand {
    init {
        require(ownerName.isNotBlank()) { "Owner name must not be blank" }
        require(initialDeposit.isPositive) { "Initial deposit must be positive: $initialDeposit" }
    }
}

data class Deposit(override val key: IdempotencyKey, val to: AccountNumber, val amount: Money) : BankCommand {
    init {
        require(amount.isPositive) { "Amount must be positive: $amount" }
    }
}

data class Withdraw(override val key: IdempotencyKey, val from: AccountNumber, val amount: Money) : BankCommand {
    init {
        require(amount.isPositive) { "Amount must be positive: $amount" }
    }
}

data class Transfer(
    override val key: IdempotencyKey,
    val from: AccountNumber,
    val to: AccountNumber,
    val amount: Money,
) : BankCommand {
    init {
        require(amount.isPositive) { "Amount must be positive: $amount" }
    }
}
