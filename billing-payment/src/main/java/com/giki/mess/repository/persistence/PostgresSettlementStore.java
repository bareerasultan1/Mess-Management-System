package com.giki.mess.repository.persistence;

import com.giki.mess.billing.model.Bill;
import com.giki.mess.billing.model.StudentLedger;
import com.giki.mess.payment.model.PaymentTransaction;
import com.giki.mess.repository.ISettlementStore;
import com.giki.mess.repository.PersistenceException;
import java.sql.SQLException;

/**
 * One database transaction for the whole settlement. The caller holds the bill and ledger locks.
 */
public class PostgresSettlementStore implements ISettlementStore {

    private final PostgresDatabase db;

    /**
     * Creates the store on the same database as the repositories.
     */
    public PostgresSettlementStore(PostgresDatabase db) {
        this.db = db;
    }

    @Override
    public void saveSettlement(StudentLedger ledger, Bill bill, PaymentTransaction settled) {
        try {
            db.inTransaction(c -> {
                PostgresLedgerRepository.write(c, ledger);
                PostgresBillRepository.write(c, bill);
                PostgresPaymentRepository.write(c, settled);
                return null;
            });
        } catch (SQLException e) {
            throw new PersistenceException("Could not save settlement " + settled.getTransactionId(), e);
        }
    }
}
