package com.giki.mess.repository.persistence;

import com.giki.mess.billing.model.StudentLedger;
import com.giki.mess.repository.ILedgerRepository;
import com.giki.mess.repository.IScanEventStore;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Event ids kept in memory, for use with stores that do not survive a restart. */
public class InMemoryScanEventStore implements IScanEventStore {

    private final ILedgerRepository ledgers;
    private final Set<String> processed = ConcurrentHashMap.newKeySet();

    /**
     * Saves ledgers through the given repository.
     */
    public InMemoryScanEventStore(ILedgerRepository ledgers) {
        this.ledgers = ledgers;
    }

    @Override
    public boolean isProcessed(String eventId) {
        return processed.contains(eventId);
    }

    @Override
    public void saveDebit(StudentLedger ledger, String eventId) {
        ledgers.save(ledger);
        processed.add(eventId);      // only after the ledger is safely stored
    }
}
