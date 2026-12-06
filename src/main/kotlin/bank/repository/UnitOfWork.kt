package bank.repository

interface UnitOfWork {
    /**
     * Runs [work] as one unit: locks acquired by repositories inside it are held until it
     * ends. Our stand-in for @Transactional / TransactionTemplate.execute.
     * In-memory implementation: atomic with respect to business failures (all checks run
     * before the first write, and the only write that can fail, openAccount's insert of a taken
     * number, is the first one and writes nothing); JVM errors during the write phase are fatal.
     * A database implementation gets full rollback from its DB transaction.
     */
    fun <T> execute(work: () -> T): T
}
