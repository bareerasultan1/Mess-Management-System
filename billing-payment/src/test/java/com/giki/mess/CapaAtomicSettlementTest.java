package com.giki.mess;

import static org.assertj.core.api.Assertions.assertThat;

import com.giki.mess.api.CallbackOutcome;
import com.giki.mess.billing.model.Bill;
import com.giki.mess.billing.model.PaymentStatus;
import com.giki.mess.common.Money;
import com.giki.mess.payment.model.CallbackStatus;
import com.giki.mess.payment.model.TransactionStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DEF-05: settlement is all or nothing")
class CapaAtomicSettlementTest extends CapaTestSupport {

    @Test
    @DisplayName("if the bill cannot be written, nothing is changed and the gateway can retry")
    void failedSecondWriteLeavesNothingHalfDone() throws Exception {
        try (BillingPaymentModule app = start()) {
            studentWithBill(app);
            String tx = startPayment(app, 1_500, "KEY-ATOMIC-1");
            execute("CREATE FUNCTION fail_write() RETURNS trigger LANGUAGE plpgsql AS "
                + "$$ BEGIN RAISE EXCEPTION 'injected failure'; END $$");
            execute("CREATE TRIGGER injected BEFORE UPDATE ON bills FOR EACH ROW EXECUTE FUNCTION fail_write()");

            var failed = app.api().handleGatewayCallback(callback(tx, 1_500, CallbackStatus.SUCCESS, "REF-1"));

            assertThat(failed.success()).isFalse();
            assertThat(stored("SELECT balance_paisa FROM student_ledgers")).isEqualTo("150000");
            assertThat(stored("SELECT status FROM bills")).isEqualTo("UNPAID");
            assertThat(stored("SELECT status FROM payment_transactions")).isEqualTo("INITIATED");
            assertThat(app.ledgers().findByStudentId(STUDENT).orElseThrow().getBalance())
                .isEqualTo(Money.pkr(1_500));
            Bill bill = app.bills().findById(BILL_ID).orElseThrow();
            assertThat(bill.getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
            assertThat(bill.getNetPayable()).isEqualTo(Money.pkr(1_500));
            assertThat(app.payments().findById(tx).orElseThrow().getStatus())
                .isEqualTo(TransactionStatus.INITIATED);

            execute("DROP TRIGGER injected ON bills");
            var retried = app.api().handleGatewayCallback(callback(tx, 1_500, CallbackStatus.SUCCESS, "REF-1"));

            assertThat(retried.data()).isEqualTo(CallbackOutcome.SETTLED);
            assertThat(stored("SELECT balance_paisa FROM student_ledgers")).isEqualTo("0");
            assertThat(stored("SELECT status FROM bills")).isEqualTo("PAID");
            assertThat(stored("SELECT status FROM payment_transactions")).isEqualTo("RECONCILED");
        }
    }
}
