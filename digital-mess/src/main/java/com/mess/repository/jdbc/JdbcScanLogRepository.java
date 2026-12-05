package com.mess.repository.jdbc;

import com.mess.domain.MealType;
import com.mess.domain.ScanLog;
import com.mess.domain.ScanType;
import com.mess.repository.IScanLogRepository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.function.Function;

/** Stateless, like JdbcUserRepository: one connection per call. */
public class JdbcScanLogRepository implements IScanLogRepository {

    private final ConnectionProvider connections;
    private final Connection transaction;

    public JdbcScanLogRepository(ConnectionProvider connections) {
        this(connections, null);
    }

    private JdbcScanLogRepository(ConnectionProvider connections, Connection transaction) {
        this.connections = connections;
        this.transaction = transaction;
    }

    @Override
    public <T> T withStudentLock(long userId, Function<IScanLogRepository, T> action) {
        try (Connection connection = connections.getConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement lock = connection.prepareStatement("SELECT id FROM users WHERE id = ? FOR UPDATE")) {
                lock.setLong(1, userId);
                try (ResultSet rows = lock.executeQuery()) {
                    if (!rows.next()) {
                        throw new SQLException("User no longer exists");
                    }
                }
                T result = action.apply(new JdbcScanLogRepository(connections, connection));
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException failure) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
                throw failure;
            }
        } catch (SQLException failure) {
            throw SqlErrors.translate("record student scan", failure);
        }
    }

    private PreparedStatement prepare(Connection standalone, String sql) throws SQLException {
        return (transaction == null ? standalone : transaction).prepareStatement(sql);
    }

    @Override
    public ScanLog save(ScanLog log) {
        String sql = "INSERT INTO scan_logs (user_id, scan_type, meal_type, scanned_at, scan_date, device_id) "
                + "VALUES (?, ?, ?, ?, ?, ?) RETURNING id";
        try (Connection c = transaction == null ? connections.getConnection() : null;
             PreparedStatement ps = prepare(c, sql)) {
            ps.setLong(1, log.userId());
            ps.setString(2, log.scanType().name());
            ps.setString(3, log.mealType().name());
            ps.setObject(4, OffsetDateTime.ofInstant(log.scannedAt(), ZoneOffset.UTC));
            ps.setObject(5, log.scanDate());
            ps.setString(6, log.deviceId());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return log.withId(rs.getLong(1));
            }
        } catch (SQLException e) {
            throw SqlErrors.translate("save scan log", e);
        }
    }

    @Override
    public Optional<ScanLog> findLastScan(long userId) {
        return findLastScan(userId, "");
    }

    @Override
    public Optional<ScanLog> findLastScanInGroup(long userId, boolean breakfast) {
        return findLastScan(userId, breakfast ? " AND meal_type = 'BREAKFAST'" : " AND meal_type <> 'BREAKFAST'");
    }

    private Optional<ScanLog> findLastScan(long userId, String groupFilter) {
        String sql = "SELECT id, user_id, scan_type, meal_type, scanned_at, scan_date, device_id "
                + "FROM scan_logs WHERE user_id = ?" + groupFilter + " ORDER BY scanned_at DESC, id DESC LIMIT 1";
        try (Connection c = transaction == null ? connections.getConnection() : null;
             PreparedStatement ps = prepare(c, sql)) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw SqlErrors.translate("find last scan", e);
        }
    }

    @Override
    public boolean hasEntry(long userId, MealType mealType, LocalDate scanDate) {
        String sql = "SELECT EXISTS (SELECT 1 FROM scan_logs "
                + "WHERE user_id = ? AND meal_type = ? AND scan_date = ? AND scan_type = 'IN')";
        try (Connection c = transaction == null ? connections.getConnection() : null;
             PreparedStatement ps = prepare(c, sql)) {
            ps.setLong(1, userId);
            ps.setString(2, mealType.name());
            ps.setObject(3, scanDate);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getBoolean(1);
            }
        } catch (SQLException e) {
            throw SqlErrors.translate("check existing entry", e);
        }
    }

    private ScanLog map(ResultSet rs) throws SQLException {
        return new ScanLog(
                rs.getLong("id"),
                rs.getLong("user_id"),
                ScanType.valueOf(rs.getString("scan_type")),
                MealType.valueOf(rs.getString("meal_type")),
                rs.getObject("scanned_at", OffsetDateTime.class).toInstant(),
                rs.getObject("scan_date", LocalDate.class),
                rs.getString("device_id"));
    }
}
