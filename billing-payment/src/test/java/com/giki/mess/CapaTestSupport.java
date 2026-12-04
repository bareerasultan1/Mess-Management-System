package com.giki.mess;

import com.giki.mess.billing.model.Bill;
import com.giki.mess.billing.model.MealType;
import com.giki.mess.billing.model.StudentCategory;
import com.giki.mess.billing.model.StudentLedger;
import com.giki.mess.billing.service.AttendanceDataSource;
import com.giki.mess.billing.service.MealRecord;
import com.giki.mess.common.Money;
import com.giki.mess.payment.gateway.JazzCashProcessor;
import com.giki.mess.payment.model.CallbackStatus;
import com.giki.mess.payment.model.PaymentCallback;
import com.giki.mess.payment.model.PaymentChannel;
import com.giki.mess.repository.DatabaseConfig;
import com.giki.mess.repository.persistence.PostgresDatabase;
import com.giki.mess.repository.persistence.TestPostgres;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;

/** Shared set-up for the tests that close the deferred inspection defects (DEF-05, 06, 07, 10). */
abstract class CapaTestSupport {

    static final String STUDENT = "2023294";
    static final String BILL_ID = "BILL-2023294-2026-11";
    static final Instant NOW = Instant.parse("2026-11-30T10:00:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    static final LocalDate AS_OF = LocalDate.of(2026, 11, 30);
    static final Map<PaymentChannel, String> SECRETS = Map.of(
        PaymentChannel.JAZZCASH, "jazz-secret",
        PaymentChannel.EASYPAISA, "easy-secret",
        PaymentChannel.BANK_TRANSFER, "bank-secret");

    /** Ten lunches in November; {@code duringRead} runs while a bill is being calculated. */
    static class Attendance implements AttendanceDataSource {
        Runnable duringRead = () -> { };

        @Override
        public List<MealRecord> mealsFor(String studentId, int month, int year) {
            duringRead.run();
            return java.util.stream.IntStream.rangeClosed(1, 10)
                .mapToObj(d -> new MealRecord("M-" + d, LocalDateTime.of(2026, 11, d, 13, 0), MealType.LUNCH))
                .toList();
        }

        @Override
        public Set<LocalDate> registeredAbsences(String studentId, int month, int year) {
            return Set.of();
        }
    }

    final Attendance attendance = new Attendance();
    DatabaseConfig database;

    @BeforeEach
    void freshDatabase() {
        database = TestPostgres.freshDatabase();
    }

    BillingPaymentModule start() {
        return BillingPaymentModule.create(database, CLOCK, SECRETS, attendance);
    }

    /** A student whose ten lunches (1,500 PKR) are on the ledger and on the November bill. */
    Bill studentWithBill(BillingPaymentModule app) {
        StudentLedger ledger = new StudentLedger(STUDENT, StudentCategory.REGULAR);
        for (int i = 0; i < 10; i++) {
            ledger.debitAmount(Money.pkr(150));
        }
        app.ledgers().save(ledger);
        return app.api().generateMonthlyBill(STUDENT, 11, 2026, AS_OF).data();
    }

    String startPayment(BillingPaymentModule app, int pkr, String key) {
        return app.api().startPayment(STUDENT, BILL_ID, BigDecimal.valueOf(pkr), "JAZZCASH", key)
            .data().transactionId();
    }

    PaymentCallback callback(String transactionId, int pkr, CallbackStatus status, String reference) {
        JazzCashProcessor gateway = new JazzCashProcessor(SECRETS.get(PaymentChannel.JAZZCASH), CLOCK);
        Money amount = Money.pkr(pkr);
        return new PaymentCallback(transactionId, STUDENT, BILL_ID, amount, status, reference, NOW,
            gateway.sign(transactionId, STUDENT, BILL_ID, amount, status, reference, NOW));
    }

    /** Reads one value straight from the database, past the repository caches. */
    String stored(String sql) throws Exception {
        try (PostgresDatabase db = PostgresDatabase.connect(database)) {
            return db.read(c -> {
                try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
                    rs.next();
                    return rs.getString(1);
                }
            });
        }
    }

    void execute(String sql) throws Exception {
        try (PostgresDatabase db = PostgresDatabase.connect(database)) {
            db.inTransaction(c -> {
                try (Statement st = c.createStatement()) {
                    st.execute(sql);
                }
                return null;
            });
        }
    }
}
