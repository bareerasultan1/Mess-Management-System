package com.giki.mess.campus;

import com.giki.mess.campus.alerts.Delivery;
import com.mess.adapter.ScanEvent;
import com.mess.exception.ScanRejectedException;
import com.mess.observer.AttendanceSubject;
import com.mess.repository.jdbc.JdbcScanLogRepository;
import com.mess.repository.jdbc.JdbcUserRepository;
import com.mess.service.AttendanceTracker;
import com.mess.service.MealSchedule;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles({"demo", "integrated"})
@TestPropertySource(properties = "MESS_DEMO_PASSWORD=integration-test-only")
class IntegratedMessTest extends PostgresSuite {
    @Autowired MockMvc mvc;
    @Autowired Delivery delivery;
    @Autowired DataSource dataSource;

    @Test void independentTerminalsRecordOneExit() throws Exception {
        Instant midday = Instant.parse("2026-11-19T08:00:00Z");
        try (var subject = new AttendanceSubject(); var pool = Executors.newFixedThreadPool(2)) {
            AttendanceTracker first = terminal(subject);
            AttendanceTracker second = terminal(subject);
            first.processScan(new ScanEvent("BIO:1023", "first", midday));
            var ready = new CyclicBarrier(2);
            var left = pool.submit(exit(first, ready, midday.plusSeconds(6)));
            var right = pool.submit(exit(second, ready, midday.plusSeconds(6)));
            assertThat(java.util.List.of(left.get(10, TimeUnit.SECONDS), right.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("OUT", "DUPLICATE_SCAN");
        }
    }

    private AttendanceTracker terminal(AttendanceSubject subject) {
        return new AttendanceTracker(new JdbcUserRepository(dataSource::getConnection),
                new JdbcScanLogRepository(dataSource::getConnection), MealSchedule.defaults(), subject, clock.getZone());
    }

    private Callable<String> exit(AttendanceTracker tracker, CyclicBarrier ready, Instant at) {
        return () -> {
            ready.await(5, TimeUnit.SECONDS);
            try {
                return tracker.processScan(new ScanEvent("BIO:1023", "exit", at)).scanType().name();
            } catch (ScanRejectedException rejected) {
                return rejected.getReason().name();
            }
        };
    }

    @Test void loginAttendanceBillAndInboxUseSharedData() throws Exception {
        clock.time.set(Instant.parse("2026-11-19T08:00:00Z")); // 13:00 in Karachi
        MockHttpSession staff = login("staff");
        MockHttpSession student = login("student");
        String scan = "{\"device\":\"RFID\",\"credential\":\"04A3B2C1\"}";
        mvc.perform(post("/api/staff/attendance").session(student).with(csrf())
                .contentType("application/json").content(scan)).andExpect(status().isForbidden());
        mvc.perform(post("/api/staff/attendance").session(staff).with(csrf())
                .contentType("application/json").content(scan))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scanType").value("IN"));
        mvc.perform(post("/api/staff/attendance").session(staff).with(csrf())
                .contentType("application/json").content(scan)).andExpect(status().isConflict());
        clock.advance(Duration.ofSeconds(6));
        mvc.perform(post("/api/staff/attendance").session(staff).with(csrf())
                .contentType("application/json").content(scan))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scanType").value("OUT"));
        mvc.perform(get("/api/student/attendance").session(login("student")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/api/staff/bills").session(staff).with(csrf()).contentType("application/json")
                    .content("{\"username\":\"student\",\"period\":\"2026-11\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.meals").value(1));
        }
        assertThat(delivery.runOne()).isTrue();
        assertThat(delivery.runOne()).isFalse();
        mvc.perform(get("/api/student/inbox").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(post("/api/student/bills/BILL-2026001-2026-11/simulate-payment").session(student).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID"));
        assertThat(db.sql("select count(*) from campus_reminder where next_at is not null")
                .query(Integer.class).single()).isZero();
    }

    private MockHttpSession login(String username) throws Exception {
        return (MockHttpSession) mvc.perform(formLogin().user(username).password("integration-test-only"))
                .andExpect(authenticated().withUsername(username)).andReturn().getRequest().getSession(false);
    }
}
