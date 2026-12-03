package com.giki.mess.repository;

import com.giki.mess.billing.model.StudentLedger;

/**
 * Remembers which scan events were already billed, so a replay is ignored even after a restart
 * (inspection defect DEF-10).
 */
@SuppressWarnings("checkstyle:abbreviationaswordinname") // I-prefix convention approved in the M1 design
public interface IScanEventStore {

    /**
     * Tells whether this event has already been billed.
     */
    boolean isProcessed(String eventId);

    /**
     * Stores the debited ledger and the event id together: both or neither.
     */
    void saveDebit(StudentLedger ledger, String eventId);
}
