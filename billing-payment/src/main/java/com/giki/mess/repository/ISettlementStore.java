package com.giki.mess.repository;

import com.giki.mess.billing.model.Bill;
import com.giki.mess.billing.model.StudentLedger;
import com.giki.mess.payment.model.PaymentTransaction;

/**
 * Writes the three records changed by one settlement as a single unit: either all of them are
 * stored or none is (inspection defect DEF-05).
 */
@FunctionalInterface
@SuppressWarnings("checkstyle:abbreviationaswordinname") // I-prefix convention approved in the M1 design
public interface ISettlementStore {

    /**
     * Stores the credited ledger, the paid bill and the settled transaction together.
     */
    void saveSettlement(StudentLedger ledger, Bill bill, PaymentTransaction settled);
}
