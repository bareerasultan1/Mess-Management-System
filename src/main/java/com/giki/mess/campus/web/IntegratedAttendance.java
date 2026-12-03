package com.giki.mess.campus.web;

import com.mess.adapter.BiometricDeviceAdapter;
import com.mess.adapter.DeviceType;
import com.mess.adapter.RawScan;
import com.mess.domain.Role;
import com.mess.exception.AuthenticationException;
import com.mess.exception.ValidationException;
import com.mess.observer.AttendanceSubject;
import com.mess.repository.jdbc.JdbcScanLogRepository;
import com.mess.repository.jdbc.JdbcUserRepository;
import com.mess.service.AttendanceTracker;
import com.mess.service.AuthService;
import com.mess.service.PasswordHasher;
import com.mess.service.ScanResult;
import java.security.Principal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.web.bind.annotation.*;

@Configuration(proxyBeanMethods = false)
@Profile("integrated")
class IntegratedAccounts {
    private record DemoAccount(String username, String name, Role role, String credential) {}

    @Bean AuthService attendanceAccounts(DataSource source) {
        return new AuthService(new JdbcUserRepository(source::getConnection), new PasswordHasher());
    }

    @Bean AuthenticationProvider sharedAuthentication(AuthService accounts, JdbcClient db) {
        return new AuthenticationProvider() {
            @Override public org.springframework.security.core.Authentication authenticate(
                    org.springframework.security.core.Authentication attempt) {
                try {
                    var user = accounts.login(attempt.getName(), attempt.getCredentials().toString());
                    if (user.getRole() == Role.STUDENT) {
                        db.sql("insert into campus_student(id) values (?) on conflict do nothing")
                                .param(user.getUsername()).update();
                    }
                    return UsernamePasswordAuthenticationToken.authenticated(user.getUsername(), null,
                            AuthorityUtils.createAuthorityList("ROLE_" + user.getRole().name()));
                } catch (AuthenticationException | ValidationException rejected) {
                    throw new BadCredentialsException("Invalid username or password");
                }
            }

            @Override public boolean supports(Class<?> authentication) {
                return UsernamePasswordAuthenticationToken.class.isAssignableFrom(authentication);
            }
        };
    }

    @Bean AttendanceSubject attendanceSubject() {
        return new AttendanceSubject();
    }

    @Bean AttendanceTracker sharedAttendance(DataSource source, AttendanceSubject subject, Clock clock, MealWindows windows) {
        return new AttendanceTracker(new JdbcUserRepository(source::getConnection),
                new JdbcScanLogRepository(source::getConnection), windows::mealAt, subject, clock.getZone(),
                AttendanceTracker.DEFAULT_DEBOUNCE);
    }

    @Bean @Profile("demo")
    ApplicationRunner seedIntegratedDemo(AuthService accounts, DataSource source, JdbcClient db,
            @Value("${MESS_DEMO_PASSWORD}") String password) {
        return args -> {
            var users = new JdbcUserRepository(source::getConnection);
            var demoAccounts = List.of(
                    new DemoAccount("student", "Demo Student", Role.STUDENT, "RFID:04A3B2C1"),
                    new DemoAccount("student2", "Demo Student Two", Role.STUDENT, "BIO:1023"),
                    new DemoAccount("staff", "Demo Staff", Role.STAFF, null),
                    new DemoAccount("admin", "Demo Administrator", Role.ADMIN, null));
            for (DemoAccount account : demoAccounts) {
                if (users.findByUsername(account.username()).isEmpty()) {
                    accounts.register(account.username(), account.name(), password, account.role(), account.credential());
                }
            }
            db.sql("""
                    insert into campus_billing_student(user_id,registration_number)
                    select id,case username when 'student' then '2026001' else '2026002' end
                    from users where username in ('student','student2') and role='STUDENT'
                    on conflict do nothing
                    """).update();
        };
    }
}

@RestController
@Profile("integrated")
class IntegratedAttendance {
    private final AttendanceTracker attendance;
    private final Clock clock;
    private final JdbcClient db;
    private final BiometricDeviceAdapter reader = new BiometricDeviceAdapter();

    IntegratedAttendance(AttendanceTracker attendance, Clock clock, JdbcClient db) {
        this.attendance = attendance;
        this.clock = clock;
        this.db = db;
    }

    record Scan(DeviceType device, String credential) {}
    record Visit(OffsetDateTime scannedAt, String scanType, String mealType) {}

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
}
