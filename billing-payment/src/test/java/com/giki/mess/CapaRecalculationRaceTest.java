package com.giki.mess;

import static org.assertj.core.api.Assertions.assertThat;

import com.giki.mess.billing.model.Bill;
import com.giki.mess.billing.model.PaymentStatus;
import com.giki.mess.common.Money;
import com.giki.mess.payment.model.CallbackStatus;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DEF-07: recalculating a bill must not lose a payment made at the same time")
class CapaRecalculationRaceTest extends CapaTestSupport {

    @Test
    @DisplayName("a payment arriving while the bill is being recalculated is kept")
    void paymentDuringRecalculationIsNotOverwritten() throws Exception {
        try (BillingPaymentModule app = start()) {
            studentWithBill(app);
            String tx = startPayment(app, 500, "KEY-RACE-1");
            AtomicReference<Thread> payer = new AtomicReference<>();
            // The callback is sent from another thread in the middle of the recalculation.
            attendance.duringRead = () -> {
                attendance.duringRead = () -> { };
                Thread t = new Thread(() ->
                    app.api().handleGatewayCallback(callback(tx, 500, CallbackStatus.SUCCESS, "REF-R")));
                payer.set(t);
                t.start();
                try {
                    t.join(2_000);      // finishes here only if nothing makes it wait
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            };

            app.api().generateMonthlyBill(STUDENT, 11, 2026, AS_OF);
            payer.get().join(10_000);

            Bill bill = app.bills().findById(BILL_ID).orElseThrow();
            assertThat(bill.getPaymentStatus()).isEqualTo(PaymentStatus.PARTIALLY_PAID);
            assertThat(bill.getNetPayable()).isEqualTo(Money.pkr(1_000));
            assertThat(stored("SELECT net_paisa FROM bills")).isEqualTo("100000");
            assertThat(app.ledgers().findByStudentId(STUDENT).orElseThrow().getBalance())
                .isEqualTo(Money.pkr(1_000));
        }
    }
}
