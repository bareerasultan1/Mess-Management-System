package com.giki.mess.campus.web;

import com.giki.mess.BillingPaymentModule;
import com.giki.mess.api.ApiResult;
import com.giki.mess.billing.model.Bill;
import com.giki.mess.billing.model.MealType;
import com.giki.mess.billing.model.PaymentStatus;
import com.giki.mess.billing.model.StudentCategory;
import com.giki.mess.billing.model.StudentLedger;
import com.giki.mess.billing.service.AttendanceDataSource;
import com.giki.mess.billing.service.MealRecord;
import com.giki.mess.campus.alerts.BillReminders;
import com.giki.mess.campus.contract.AlertEvent;
import com.giki.mess.payment.model.CallbackStatus;
import com.giki.mess.payment.model.PaymentCallback;
import com.giki.mess.payment.model.PaymentChannel;
import com.giki.mess.repository.DatabaseConfig;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

@Configuration(proxyBeanMethods = false)
@Profile("integrated")
class IntegratedBillingConfiguration {
    @Bean BillingPaymentModule connectedBilling(JdbcClient db, Clock clock,
            @Value("${spring.datasource.url}") String url,
            @Value("${spring.datasource.username}") String user,
            @Value("${spring.datasource.password}") String password) {
        // The integration uses the bundled simulator. Its signing keys are private to this process.
        var secrets = Map.of(PaymentChannel.JAZZCASH, UUID.randomUUID().toString(),
                PaymentChannel.EASYPAISA, UUID.randomUUID().toString(),
                PaymentChannel.BANK_TRANSFER, UUID.randomUUID().toString());
        return BillingPaymentModule.create(new DatabaseConfig(url, user, password), clock, secrets,
                new AttendanceDataSource() {
                    @Override public boolean postsMealChargesBeforeBilling() {
                        return false;
                    }

                    @Override public List<MealRecord> mealsFor(String registration, int month, int year) {
                        var period = YearMonth.of(year, month);
                        return db.sql("""
                                select s.id, s.scanned_at, s.meal_type from scan_logs s
                                join campus_billing_student b on s.user_id=b.user_id
                                where b.registration_number=? and s.scan_type='IN'
                                  and s.scan_date>=? and s.scan_date<?
                                order by s.scanned_at,s.id
                                """).params(registration, period.atDay(1), period.plusMonths(1).atDay(1))
                                .query((rs, row) -> new MealRecord(Long.toString(rs.getLong("id")),
                                        rs.getObject("scanned_at", OffsetDateTime.class).atZoneSameInstant(clock.getZone())
                                                .toLocalDateTime(),
                                        MealType.valueOf(rs.getString("meal_type")))).list();
                    }
                    @Override public Set<LocalDate> registeredAbsences(String registration, int month, int year) {
                        return Set.of();
                    }
                });
    }
}

@RestController
@Profile("integrated")
class IntegratedBilling {
    private final BillingPaymentModule billing;
    private final JdbcClient db;
    private final BillReminders reminders;
    private final Clock clock;

    IntegratedBilling(BillingPaymentModule billing, JdbcClient db, BillReminders reminders, Clock clock) {
        this.billing = billing;
        this.db = db;
        this.reminders = reminders;
        this.clock = clock;
    }

    record Issue(String username, YearMonth period) {}
    record BillView(String id, int meals, long payablePaisa, LocalDate due, PaymentStatus status) {}

    @PostMapping("/api/staff/bills")
    synchronized BillView issue(@RequestBody Issue request) {
        if (request.username() == null || request.period() == null) {
            throw new IllegalArgumentException("Enter a student username and billing month.");
        }
        String id = registration(request.username());
        billing.ledgers().findByStudentId(id)
                .orElseGet(() -> billing.ledgers().save(new StudentLedger(id, StudentCategory.REGULAR)));
        Bill bill = result(billing.api().generateMonthlyBill(id, request.period().getMonthValue(),
                request.period().getYear(), LocalDate.now(clock)));
        db.sql("insert into campus_student(id) values (?) on conflict do nothing").param(request.username()).update();
        db.sql("insert into campus_bill_issue(bill_id,occurred_at) values (?,?) on conflict do nothing")
                .params(bill.getBillId(), OffsetDateTime.now(clock)).update();
        var issuedAt = db.sql("select occurred_at from campus_bill_issue where bill_id=?")
                .param(bill.getBillId()).query(OffsetDateTime.class).single().toInstant();
        UUID eventId = UUID.nameUUIDFromBytes(("issued:" + bill.getBillId()).getBytes(StandardCharsets.UTF_8));
        reminders.issued(new AlertEvent(eventId, issuedAt, AlertEvent.Kind.BILL,
                request.username(), "Your mess bill is available."), bill.getBillId(), bill.getDueDate());
        if (bill.getPaymentStatus() == PaymentStatus.PAID) reminders.settled(bill.getBillId());
        return view(bill);
    }

    @GetMapping("/api/student/bills")
    List<BillView> bills(Principal student) {
        return lookupRegistration(student.getName())
                .map(id -> billing.bills().findByStudentId(id).stream()
                        .map(IntegratedBilling::view).toList())
                .orElseGet(List::of);
    }

    synchronized BillView simulatePayment(String username, String id) {
        String student = registration(username);
        Bill bill = billing.bills().findById(id).filter(b -> student.equals(b.getStudentId())).orElseThrow();
        if (bill.getPaymentStatus() != PaymentStatus.PAID) {
            var amount = bill.getNetPayable();
            var payment = result(billing.api().startPayment(student, id, BigDecimal.valueOf(amount.paisa(), 2),
                    PaymentChannel.JAZZCASH.name(), UUID.randomUUID().toString()));
            var at = clock.instant();
            String signature = billing.jazzCash().sign(payment.transactionId(), student, id, amount,
                    CallbackStatus.SUCCESS, payment.gatewayReference(), at);
            result(billing.api().handleGatewayCallback(new PaymentCallback(payment.transactionId(), student, id, amount,
                    CallbackStatus.SUCCESS, payment.gatewayReference(), at, signature)));
            bill = billing.bills().findById(id).orElseThrow();
        }
        if (bill.getPaymentStatus() == PaymentStatus.PAID) reminders.settled(id);
        return view(bill);
    }

    private java.util.Optional<String> lookupRegistration(String username) {
        return db.sql("""
                select b.registration_number from campus_billing_student b join users u on u.id=b.user_id
                where u.username=? and u.role='STUDENT' and u.active
                """).param(username).query(String.class).optional();
    }

    private String registration(String username) {
        return lookupRegistration(username).orElseThrow(NoSuchElementException::new);
    }

    private static BillView view(Bill bill) {
        return new BillView(bill.getBillId(), bill.getItems().size(), bill.getNetPayable().paisa(),
                bill.getDueDate(), bill.getPaymentStatus());
    }

    private static <T> T result(ApiResult<T> result) {
        if (!result.success()) throw new IllegalArgumentException(result.error().message());
        return result.data();
    }
}

@RestController
@Profile("integrated & demo")
class SimulatedBillPayments {
    private final IntegratedBilling billing;

    SimulatedBillPayments(IntegratedBilling billing) {
        this.billing = billing;
    }

    @PostMapping("/api/student/bills/{id}/simulate-payment")
    IntegratedBilling.BillView pay(Principal student, @PathVariable String id) {
        return billing.simulatePayment(student.getName(), id);
    }
}
