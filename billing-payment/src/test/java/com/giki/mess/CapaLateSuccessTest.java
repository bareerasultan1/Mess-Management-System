package com.giki.mess;

import static org.assertj.core.api.Assertions.assertThat;

import com.giki.mess.common.Money;
import com.giki.mess.payment.model.CallbackStatus;
import com.giki.mess.payment.model.TransactionStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DEF-06: a SUCCESS that arrives after FAILED must not disappear silently")
class CapaLateSuccessTest extends CapaTestSupport {

    @Test
    @DisplayName("it is refused with a reconciliation error and no money is moved automatically")
    void lateSuccessIsFlaggedForReconciliation() {
        try (BillingPaymentModule app = start()) {
            studentWithBill(app);
            String tx = startPayment(app, 1_500, "KEY-LATE-1");
            app.api().handleGatewayCallback(callback(tx, 1_500, CallbackStatus.FAILED, "REF-F"));

            var late = app.api().handleGatewayCallback(callback(tx, 1_500, CallbackStatus.SUCCESS, "REF-S"));

            assertThat(late.success()).isFalse();
            assertThat(late.error().code()).isEqualTo("RECONCILIATION_REQUIRED");
            assertThat(app.payments().findById(tx).orElseThrow().getStatus())
                .isEqualTo(TransactionStatus.FAILED);
            assertThat(app.ledgers().findByStudentId(STUDENT).orElseThrow().getBalance())
                .isEqualTo(Money.pkr(1_500));
        }
    }

    @Test
    @DisplayName("a repeated FAILED callback is still only a duplicate")
    void repeatedFailureStaysADuplicate() {
        try (BillingPaymentModule app = start()) {
            studentWithBill(app);
            String tx = startPayment(app, 1_500, "KEY-LATE-2");
            app.api().handleGatewayCallback(callback(tx, 1_500, CallbackStatus.FAILED, "REF-F"));

            var again = app.api().handleGatewayCallback(callback(tx, 1_500, CallbackStatus.FAILED, "REF-F"));

            assertThat(again.success()).isTrue();
        }
    }
}
