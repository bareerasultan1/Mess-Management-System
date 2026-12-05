package com.giki.mess.campus.attendance;

import com.mess.adapter.BiometricDeviceAdapter;
import com.mess.adapter.DeviceType;
import com.mess.adapter.RawScan;
import com.mess.domain.ScanType;
import com.mess.exception.ValidationException;
import com.mess.observer.AttendanceSubject;
import com.mess.repository.jdbc.JdbcScanLogRepository;
import com.mess.repository.jdbc.JdbcUserRepository;
import com.mess.service.AttendanceTracker;
import com.mess.service.ScanResult;
import java.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

@Configuration(proxyBeanMethods = false)
@Profile("integrated")
class AttendanceConfiguration {
    @Bean AttendanceSubject attendanceSubject() {
        return new AttendanceSubject();
    }

    @Bean AttendanceTracker sharedAttendance(DataSource source, AttendanceSubject subject, Clock clock, MealWindows windows) {
        return new AttendanceTracker(new JdbcUserRepository(source::getConnection),
                new JdbcScanLogRepository(source::getConnection), windows::mealAt, subject, clock.getZone(),
                AttendanceTracker.DEFAULT_DEBOUNCE);
    }

}

@RestController
@Profile("integrated")
class IntegratedAttendance {
    private final AttendanceTracker attendance;
    private final Clock clock;
    private final JdbcClient db;
    private final MealWindows windows;
    private final BiometricDeviceAdapter reader = new BiometricDeviceAdapter();

    IntegratedAttendance(AttendanceTracker attendance, Clock clock, JdbcClient db, MealWindows windows) {
        this.attendance = attendance;
        this.clock = clock;
        this.db = db;
        this.windows = windows;
    }

    record Scan(DeviceType device, String credential) {}
    record Visit(OffsetDateTime scannedAt, String scanType, String mealType) {}
    enum MealGroup { BREAKFAST, LUNCH_DINNER }
    record StatusChange(ScanType status, MealGroup group) {}
    record LastStatus(String scanType, String mealType) {}
    record DayEntries(LocalDate day, long entries) {}
    record AttendanceSummary(LocalDate today, String status, String breakfastStatus, String lunchDinnerStatus,
                             long monthlyEntries, List<DayEntries> days) {}
    record RosterEntry(String username, String fullName, boolean active, String status,
                       String meal, OffsetDateTime lastScan, long entries,
                       String breakfastStatus, String lunchDinnerStatus) {}

    @PostMapping("/api/staff/attendance")
    ScanResult scan(@RequestBody Scan scan) {
        if (scan.device() == null) throw new ValidationException("Choose a reader type.");
        return attendance.processScan(reader.read(new RawScan(scan.device(), scan.credential(),
                "portal-terminal", clock.instant())));
    }

    @GetMapping("/api/student/attendance")
    List<Visit> visits(Principal student) {
        return db.sql("""
                select s.scanned_at,s.scan_type,s.meal_type from scan_logs s join users u on u.id=s.user_id
                where u.username=? order by s.scanned_at desc,s.id desc limit 20
                """).param(student.getName()).query(Visit.class).list();
    }

    private record StudentAccount(long id, String fullName) {}

    @PostMapping("/api/student/attendance/status")
    @org.springframework.transaction.annotation.Transactional
    ScanResult changeStatus(Principal student, @RequestBody StatusChange change) {
        if (change.status() == null || change.group() == null) throw new ValidationException("Choose a meal group and IN or OUT.");
        var account = db.sql("select id,full_name from users where username=? and active and role='STUDENT' for update")
                .param(student.getName()).query(StudentAccount.class).optional()
                .orElseThrow(() -> new ValidationException("Active student account required."));
        var now = clock.instant();
        var local = now.atZone(clock.getZone());
        var today = local.toLocalDate();
        var time = local.toLocalTime();
        boolean entering = change.status() == ScanType.IN;

        if (change.group() == MealGroup.BREAKFAST) {
            if (time.isBefore(java.time.LocalTime.of(7,0)) || !time.isBefore(java.time.LocalTime.of(9,0))) {
                throw new ValidationException("Breakfast IN and OUT are available from 7 a.m. to 9 a.m.");
            }
            var last = db.sql("""
                    select scan_type from scan_logs where user_id=? and scan_date=? and meal_type='BREAKFAST'
                    order by scanned_at desc,id desc limit 1
                    """).params(account.id(),today).query(String.class).optional();
            if (entering ? last.isPresent() : !last.filter("IN"::equals).isPresent()) {
                throw new ValidationException("Breakfast allows one IN and one OUT per day.");
            }
            db.sql("""
                    insert into scan_logs(user_id,scan_type,meal_type,scanned_at,scan_date,device_id)
                    values (?,?,'BREAKFAST',?,?,'student-portal')
                    """).params(account.id(),change.status().name(),local.toOffsetDateTime(),today).update();
            return new ScanResult(change.status(),com.mess.domain.MealType.BREAKFAST,account.fullName(),now);
        }

        if (entering) {
            if (!time.isBefore(java.time.LocalTime.of(10,0)) && time.isBefore(java.time.LocalTime.of(20,0))) {
                throw new ValidationException("Lunch & Dinner IN is available from 8 p.m. until 10 a.m.");
            }
            if (lunchDinnerIn(account.id())) throw new ValidationException("Lunch & Dinner is already IN.");
            db.sql("""
                    insert into campus_lunch_dinner(user_id,starts_on) values (?,?)
                    on conflict (user_id,starts_on) do update set ends_on=null
                    """).params(account.id(),today).update();
        } else if (db.sql("update campus_lunch_dinner set ends_on=? where user_id=? and ends_on is null")
                .params(today,account.id()).update() == 0) {
            throw new ValidationException("Lunch & Dinner is already OUT.");
        }
        return new ScanResult(change.status(),com.mess.domain.MealType.LUNCH,account.fullName(),now);
    }

    private boolean lunchDinnerIn(long userId) {
        return db.sql("select exists(select 1 from campus_lunch_dinner where user_id=? and ends_on is null)")
                .param(userId).query(Boolean.class).single();
    }

    @GetMapping("/api/student/attendance/summary")
    AttendanceSummary summary(Principal student) {
        LocalDate today = LocalDate.now(clock);
        LocalDate first = today.withDayOfMonth(1);
        String username = student.getName();
        var days = db.sql("""
                select s.day,count(*) as entries from campus_meal_days(?,?) s join users u on u.id=s.user_id
                where u.username=? group by s.day order by s.day
                """).params(today.minusDays(6),today,username).query(DayEntries.class).list();
        long monthlyEntries = db.sql("""
                select count(*) from campus_meal_days(?,?) s join users u on u.id=s.user_id where u.username=?
                """).params(first,today,username).query(Long.class).single();
        var last = db.sql("""
                select s.scan_type,s.meal_type from scan_logs s join users u on u.id=s.user_id
                where u.username=? and s.scan_date=? order by s.scanned_at desc,s.id desc limit 1
                """).params(username,today).query(LastStatus.class).optional();
        var meal = windows.mealAt(java.time.LocalTime.now(clock));
        String status = last.filter(s -> "IN".equals(s.scanType())
                && (meal.isEmpty() || meal.get().name().equals(s.mealType()))).isPresent() ? "IN" : "OUT";
        String breakfastStatus = "OUT";
        if (java.time.LocalTime.now(clock).isBefore(java.time.LocalTime.of(9,0))) {
            breakfastStatus = db.sql("""
                    select s.scan_type from scan_logs s join users u on u.id=s.user_id
                    where u.username=? and s.scan_date=? and s.meal_type='BREAKFAST'
                    order by s.scanned_at desc,s.id desc limit 1
                    """).params(username,today).query(String.class).optional().orElse("OUT");
        }
        boolean enrolled = db.sql("""
                select exists(select 1 from campus_lunch_dinner p join users u on u.id=p.user_id
                              where u.username=? and p.ends_on is null)
                """).param(username).query(Boolean.class).single();
        String lunchDinnerStatus = enrolled ? "IN" : "OUT";
        return new AttendanceSummary(today,status,breakfastStatus,lunchDinnerStatus,monthlyEntries,days);
    }

    @GetMapping({"/api/staff/attendance/roster","/api/admin/attendance/roster"})
    List<RosterEntry> roster(@RequestParam(required=false) LocalDate day,
                             @RequestParam(defaultValue="false") boolean allStudents) {
        LocalDate selected = day == null ? LocalDate.now(clock) : day;
        return db.sql("""
                select u.username,u.full_name,u.active,coalesce(last.scan_type,'—') as status,
                       last.meal_type as meal,last.scanned_at as last_scan,coalesce(charges.entries,0) as entries,
                       coalesce(total.breakfast_status,'OUT') as breakfast_status,
                       case when exists (
                           select 1 from campus_lunch_dinner p where p.user_id=u.id and p.starts_on<=?
                           and (p.ends_on is null or p.ends_on>?)
                       ) then 'IN' else 'OUT' end as lunch_dinner_status
                from users u
                left join lateral (
                    select s.scan_type,s.meal_type,s.scanned_at from scan_logs s
                    where s.user_id=u.id and s.scan_date=? order by s.scanned_at desc,s.id desc limit 1
                ) last on true
                left join lateral (
                    select s.scan_type as breakfast_status from scan_logs s
                    where s.user_id=u.id and s.scan_date=? and s.meal_type='BREAKFAST'
                    order by s.scanned_at desc,s.id desc limit 1
                ) total on true
                left join (select user_id,count(*) entries from campus_meal_days(?,?) group by user_id) charges
                    on charges.user_id=u.id
                where u.role='STUDENT' and (? or charges.entries>0)
                order by u.full_name,u.username
                """).params(selected,selected,selected,selected,selected,selected,allStudents).query(RosterEntry.class).list();
    }
}
