package com.giki.mess;

import static org.assertj.core.api.Assertions.assertThat;

import com.giki.mess.billing.model.MealType;
import com.giki.mess.billing.model.StudentCategory;
import com.giki.mess.billing.model.StudentLedger;
import com.giki.mess.common.Money;
import com.giki.mess.observer.ScanEvent;
import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DEF-10: a scan replayed after a restart is not billed again")
class CapaDurableScanReplayTest extends CapaTestSupport {

    private static final ScanEvent LUNCH = new ScanEvent("scan-1", STUDENT,
        LocalDateTime.of(2026, 11, 20, 13, 0), MealType.LUNCH, "T1");

    @Test
    @DisplayName("the processed event id is remembered in the database")
    void replayAfterRestartIsIgnored() throws Exception {
        try (BillingPaymentModule app = start()) {
            app.ledgers().save(new StudentLedger(STUDENT, StudentCategory.REGULAR));
            app.attendanceSubject().publish(LUNCH).get(30, TimeUnit.SECONDS);
        }
        try (BillingPaymentModule restarted = start()) {
            restarted.attendanceSubject().publish(LUNCH).get(30, TimeUnit.SECONDS);

            StudentLedger ledger = restarted.ledgers().findByStudentId(STUDENT).orElseThrow();
            assertThat(ledger.getBalance()).isEqualTo(Money.pkr(150));
            assertThat(ledger.getUnbilledMealCount()).isEqualTo(1);
            assertThat(stored("SELECT balance_paisa FROM student_ledgers")).isEqualTo("15000");
        }
    }
}
