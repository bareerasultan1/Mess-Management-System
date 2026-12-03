package com.giki.mess.repository.persistence;

import com.giki.mess.billing.model.StudentLedger;
import com.giki.mess.repository.IScanEventStore;
import com.giki.mess.repository.PersistenceException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Event ids in the {@code processed_scan_events} table, written with the ledger in one transaction. */
public class PostgresScanEventStore implements IScanEventStore {

    private final PostgresDatabase db;

    /**
     * Creates the store on the same database as the ledger repository.
     */
    public PostgresScanEventStore(PostgresDatabase db) {
        this.db = db;
    }

    @Override
    public boolean isProcessed(String eventId) {
        try {
            return db.read(c -> {
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT 1 FROM processed_scan_events WHERE event_id = ?")) {
                    ps.setString(1, eventId);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next();
                    }
                }
            });
        } catch (SQLException e) {
            throw new PersistenceException("Could not look up scan event " + eventId, e);
        }
    }

    @Override
    public void saveDebit(StudentLedger ledger, String eventId) {
        try {
            db.inTransaction(c -> {
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO processed_scan_events (event_id, student_id) VALUES (?, ?)")) {
                    ps.setString(1, eventId);
                    ps.setString(2, ledger.getStudentId());
                    ps.executeUpdate();      // the primary key rejects a second billing of the same event
                }
                PostgresLedgerRepository.write(c, ledger);
                return null;
            });
        } catch (SQLException e) {
            throw new PersistenceException("Could not save scan event " + eventId, e);
        }
    }
}
