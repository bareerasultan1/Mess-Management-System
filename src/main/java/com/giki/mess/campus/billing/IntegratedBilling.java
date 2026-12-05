package com.giki.mess.campus.billing;

import com.giki.mess.BillingPaymentModule;
import com.giki.mess.api.ApiResult;
import com.giki.mess.billing.config.TariffConfiguration;
import com.giki.mess.billing.model.Bill;
import com.giki.mess.billing.model.MealType;
import com.giki.mess.billing.model.PaymentStatus;
import com.giki.mess.billing.model.StudentCategory;
import com.giki.mess.billing.model.StudentLedger;
import com.giki.mess.billing.service.AttendanceDataSource;
import com.giki.mess.billing.service.MealRecord;
import com.giki.mess.campus.alerts.BillReminders;
import com.giki.mess.payment.model.CallbackStatus;
import com.giki.mess.payment.model.PaymentCallback;
import com.giki.mess.payment.model.PaymentChannel;
import com.giki.mess.repository.DatabaseConfig;
import java.math.BigDecimal;
import java.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.DayOfWeek;
import java.time.temporal.TemporalAdjusters;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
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
                                select s.day,s.breakfast from campus_meal_days(?,?) s
                                join campus_billing_student b on s.user_id=b.user_id
                                where b.registration_number=? order by s.day,s.breakfast desc
                                """).params(period.atDay(1), period.atEndOfMonth().isBefore(LocalDate.now(clock)) ? period.atEndOfMonth() : LocalDate.now(clock),registration)
                                .query((rs, row) -> {
                                    LocalDate day = rs.getObject("day",LocalDate.class);
                                    MealType meal = rs.getBoolean("breakfast") ? MealType.BREAKFAST : MealType.LUNCH;
                                    return new MealRecord(registration + "-" + day + "-" + meal,day.atStartOfDay(),meal);
                                }).list();
                    }
                    @Override public Set<LocalDate> registeredAbsences(String registration, int month, int year) {
                        return Set.of();
                    }
                }, TariffConfiguration.campusMonthlyPlan());
    }
}

@RestController
@Profile("integrated")
class IntegratedBilling {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(IntegratedBilling.class);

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

    record Issue(String username, YearMonth period, String registrationNumber) {}
    record BillView(String id, YearMonth period, int meals, long payablePaisa, LocalDate due, PaymentStatus status,
                    long mealPaisa, long projectTopiPaisa, long internetPaisa, long servicePaisa, long gasPaisa) {}
    record StudentBill(String username, String fullName, String registrationNumber, String billId,
                       Long payablePaisa, LocalDate due, String status) {}

    @PostMapping("/api/admin/bills")
    synchronized BillView issue(@RequestBody Issue request) {
        if (request.username() == null || request.period() == null) {
            throw new IllegalArgumentException("Enter a student username and billing month.");
        }
        if (request.period().isAfter(YearMonth.now(clock))) {
            throw new IllegalArgumentException("Choose the current month or an earlier month.");
        }
        String requestedRegistration = request.registrationNumber();
        if (requestedRegistration != null && !requestedRegistration.isBlank()) {
            assignRegistration(request.username(), requestedRegistration.strip());
        }
        String id = lookupRegistration(request.username()).orElseThrow(
                () -> new IllegalArgumentException("Choose an active student and provide their registration number for the first bill."));
        return view(issueBill(request.username(), id, request.period()));
    }

    @Scheduled(cron = "0 5 0 * * *", zone = "Asia/Karachi")
    synchronized void closePreviousMonth() {
        var period = YearMonth.now(clock).minusMonths(1);
        var candidates = db.sql("""
                select u.username,b.registration_number from campus_billing_student b
                join users u on u.id=b.user_id
                where u.role='STUDENT' and u.active and u.created_at < ?
                  and not exists (select 1 from campus_bill_close c
                                  where c.registration_number=b.registration_number and c.period_start=?)
                """).params(period.plusMonths(1).atDay(1).atStartOfDay(clock.getZone()).toOffsetDateTime(),
                    period.atDay(1)).query(BillAccount.class).list();
        for (BillAccount account : candidates) {
            try {
                issueBill(account.username(), account.registrationNumber(), period);
            } catch (RuntimeException error) {
                LOG.warn("Monthly bill close failed for {}", period, error);
            }
        }
    }

    private record BillAccount(String username, String registrationNumber) {}

    private Bill issueBill(String username, String id, YearMonth period) {
        billing.ledgers().findByStudentId(id)
                .orElseGet(() -> billing.ledgers().save(new StudentLedger(id, StudentCategory.REGULAR)));
        Bill bill = result(billing.api().generateMonthlyBill(id, period.getMonthValue(),
                period.getYear(), LocalDate.now(clock)));
        if (period.isBefore(YearMonth.now(clock))) {
            reminders.publishIssuedBill(bill.getBillId(), username, bill.getDueDate(),
                    bill.getPaymentStatus() == PaymentStatus.PAID);
            db.sql("""
                    insert into campus_bill_close(registration_number,period_start)
                    values (?,?) on conflict do nothing
                    """).params(id,period.atDay(1)).update();
        }
        return bill;
    }

    @GetMapping("/api/admin/bills")
    List<StudentBill> monthlyBills(@RequestParam(required=false) YearMonth period) {
        YearMonth month = period == null ? YearMonth.now(clock) : period;
        return db.sql("""
                select u.username,u.full_name,b.registration_number,i.bill_id,i.net_paisa as payable_paisa,
                       i.due_date as due,i.status
                from users u
                left join campus_billing_student b on b.user_id=u.id
                left join bills i on i.student_id=b.registration_number and i.month=? and i.year=?
                where u.role='STUDENT' order by u.full_name,u.username
                """).params(month.getMonthValue(),month.getYear()).query(StudentBill.class).list();
    }

    private static final TariffConfiguration DAILY_TARIFF = TariffConfiguration.campusMonthlyPlan();
    private static final long BREAKFAST_PAISA = DAILY_TARIFF.rateFor(MealType.BREAKFAST).paisa();
    private static final long PLAN_PAISA = DAILY_TARIFF.rateFor(MealType.LUNCH).paisa();

    record DailyStudent(String username, String fullName, long breakfastPaisa, long lunchDinnerPaisa, long totalPaisa) {}
    record DailyAmount(LocalDate day, long breakfastPaisa, long lunchDinnerPaisa, long totalPaisa) {}
    record WeekPreview(LocalDate start, LocalDate end, List<DailyAmount> days, long totalPaisa) {}

    @GetMapping("/api/admin/bills/daily")
    List<DailyStudent> daily(@RequestParam(required=false) LocalDate day) {
        LocalDate today = LocalDate.now(clock);
        var date = day == null ? today : day;
        if (date.isAfter(today)) throw new IllegalArgumentException("Choose today or an earlier date.");
        return db.sql("""
                select u.username,u.full_name,
                       coalesce(d.breakfast_paisa,0) breakfast_paisa,
                       coalesce(d.lunch_dinner_paisa,0) lunch_dinner_paisa,
                       coalesce(d.breakfast_paisa+d.lunch_dinner_paisa,0) total_paisa
                from users u left join (
                    select user_id, count(*) filter (where breakfast)*? breakfast_paisa,
                           count(*) filter (where not breakfast)*? lunch_dinner_paisa
                    from campus_meal_days(?,?) group by user_id
                ) d on d.user_id=u.id
                where u.role='STUDENT' order by u.full_name,u.username
                """).params(BREAKFAST_PAISA,PLAN_PAISA,date,date).query(DailyStudent.class).list();
    }

    @GetMapping("/api/student/bills/weekly")
    WeekPreview weekly(Principal student, @RequestParam(required=false) LocalDate day) {
        LocalDate today = LocalDate.now(clock);
        LocalDate first = (day == null ? today : day).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate last = first.plusDays(6);
        if (first.isAfter(today)) throw new IllegalArgumentException("Choose this week or an earlier week.");
        LocalDate cutoff = last.isBefore(today) ? last : today;
        var days = db.sql("""
                select series.day::date as day,coalesce(d.breakfast_paisa,0) breakfast_paisa,
                       coalesce(d.lunch_dinner_paisa,0) lunch_dinner_paisa,
                       coalesce(d.breakfast_paisa+d.lunch_dinner_paisa,0) total_paisa
                from generate_series(cast(? as date)::timestamp,cast(? as date)::timestamp,interval '1 day') series(day)
                left join (
                    select c.day,count(*) filter (where c.breakfast)*? breakfast_paisa,
                           count(*) filter (where not c.breakfast)*? lunch_dinner_paisa
                    from campus_meal_days(?,?) c join users u on u.id=c.user_id
                    where u.username=? group by c.day
                ) d on d.day=series.day::date order by series.day
                """).params(first,cutoff,BREAKFAST_PAISA,PLAN_PAISA,first,cutoff,student.getName())
                .query(DailyAmount.class).list();
        return new WeekPreview(first,last,days,days.stream().mapToLong(DailyAmount::totalPaisa).sum());
    }

    private void assignRegistration(String username, String registration) {
        if (!registration.matches("20[0-9]{5}")) throw new IllegalArgumentException("Enter a seven-digit registration number starting with 20.");
        db.sql("""
                insert into campus_billing_student(user_id,registration_number)
                select id,? from users where username=? and role='STUDENT' and active
                on conflict (user_id) do nothing
                """).params(registration,username).update();
        if (!lookupRegistration(username).filter(registration::equals).isPresent()) {
            throw new IllegalArgumentException("This student already has a different registration number, or the account is inactive.");
        }
    }

    @GetMapping("/api/student/bills")
    List<BillView> bills(Principal student) {
        return lookupRegistration(student.getName())
                .map(id -> billing.bills().findByStudentId(id).stream()
                        .filter(this::finalized)
                        .map(IntegratedBilling::view).toList())
                .orElseGet(List::of);
    }

    synchronized BillView simulatePayment(String username, String id) {
        String student = registration(username);
        Bill bill = billing.bills().findById(id).filter(b -> student.equals(b.getStudentId())).orElseThrow();
        if (!finalized(bill)) {
            throw new IllegalArgumentException("Payment opens after the billing month ends.");
        }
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

    private boolean finalized(Bill bill) {
        var period = YearMonth.of(bill.getYear(),bill.getMonth());
        if (!period.isBefore(YearMonth.now(clock))) return false;
        return db.sql("""
                select exists(select 1 from campus_bill_close where registration_number=? and period_start=?)
                    or exists(select 1 from campus_bill_issue where bill_id=?)
                """).params(bill.getStudentId(),period.atDay(1),bill.getBillId()).query(Boolean.class).single();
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
        var charges = bill.getMonthlyCharges();
        return new BillView(bill.getBillId(), YearMonth.of(bill.getYear(),bill.getMonth()), bill.getItems().size(), bill.getNetPayable().paisa(),
                bill.getDueDate(), bill.getPaymentStatus(), bill.getBaseAmount().paisa(), charges.projectTopi().paisa(),
                charges.internet().paisa(), charges.service().paisa(), charges.gas().paisa());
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
