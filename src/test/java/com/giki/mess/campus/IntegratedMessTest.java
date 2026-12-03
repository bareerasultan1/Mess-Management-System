package com.giki.mess.campus;

import com.giki.mess.campus.alerts.Delivery;
import com.giki.mess.campus.inventory.InventoryManager;
import com.mess.adapter.ScanEvent;
import com.mess.domain.Role;
import com.mess.exception.ScanRejectedException;
import com.mess.observer.AttendanceSubject;
import com.mess.repository.jdbc.JdbcScanLogRepository;
import com.mess.repository.jdbc.JdbcUserRepository;
import com.mess.service.AttendanceTracker;
import com.mess.service.AuthService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles({"demo", "integrated"})
@TestPropertySource(properties = "MESS_DEMO_PASSWORD=integration-test-only")
class IntegratedMessTest extends PostgresSuite {
    @Autowired MockMvc mvc;
    @Autowired Delivery delivery;
    @Autowired DataSource dataSource;
    @Autowired AuthService accounts;
    @Autowired InventoryManager inventory;

    @Test void adminMealWindowChangesAreUsedByTerminal() throws Exception {
        var admin = login("admin");
        var staff = login("staff");
        String windows = """
                [{"mealType":"BREAKFAST","startsAt":"10:00","endsAt":"11:00"},
                 {"mealType":"LUNCH","startsAt":"12:00","endsAt":"14:30"},
                 {"mealType":"DINNER","startsAt":"19:00","endsAt":"21:30"}]
                """;
        mvc.perform(put("/api/admin/meal-windows")
                .session(staff).with(csrf()).contentType("application/json").content(windows))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/admin/meal-windows")
                .session(admin).with(csrf()).contentType("application/json").content(windows.replace("11:00", "13:00")))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/admin/meal-windows")
                .session(admin).with(csrf()).contentType("application/json").content(windows))
                .andExpect(status().isOk());
        clock.time.set(Instant.parse("2026-11-28T05:15:00Z"));
        accounts.register("windowstudent", "Window Student", "test-password", Role.STUDENT, "RFID:ABCDEF03");
        mvc.perform(post("/api/staff/attendance").session(staff).with(csrf()).contentType("application/json")
                .content("{\"device\":\"RFID\",\"credential\":\"ABCDEF03\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mealType").value("BREAKFAST"));
    }

    @Test void inventoryCountsEntriesOnceAndAlertsBelowFifteenPercent() throws Exception {
        clock.time.set(Instant.parse("2026-12-10T08:00:00Z"));
        var staff = login("staff");
        var student = login("student");
        mvc.perform(get("/api/staff/inventory").session(student)).andExpect(status().isForbidden());
        mvc.perform(post("/api/staff/inventory").session(staff).with(csrf()).contentType("application/json")
                .content("""
                        {"name":"Rice","capacityGrams":1000,"stockGrams":250,
                         "breakfastGrams":0,"lunchGrams":100,"dinnerGrams":0}
                        """)).andExpect(status().isOk());
        accounts.register("stockfirst", "First Inventory Student", "test-password", Role.STUDENT, "RFID:ABCDEF01");
        accounts.register("stocknext", "Second Inventory Student", "test-password", Role.STUDENT, "RFID:ABCDEF02");
        scan(staff, "ABCDEF01");
        try (var workers = Executors.newFixedThreadPool(2)) {
            var one = workers.submit(inventory::reconcile);
            var two = workers.submit(inventory::reconcile);
            one.get(10, TimeUnit.SECONDS);
            two.get(10, TimeUnit.SECONDS);
        }
        mvc.perform(get("/api/staff/inventory").session(staff)).andExpect(status().isOk())
                .andExpect(jsonPath("$.ingredients[0].stockGrams").value(150))
                .andExpect(jsonPath("$.ingredients[0].low").value(false))
                .andExpect(jsonPath("$.alerts.length()").value(0));
        clock.advance(Duration.ofSeconds(6));
        scan(staff, "ABCDEF01");
        scan(staff, "ABCDEF02");
        inventory.reconcile();
        inventory.reconcile();
        clock.advance(Duration.ofDays(1));
        mvc.perform(get("/api/staff/inventory").session(staff)).andExpect(status().isOk())
                .andExpect(jsonPath("$.ingredients[0].stockGrams").value(50))
                .andExpect(jsonPath("$.ingredients[0].low").value(true))
                .andExpect(jsonPath("$.ingredients[0].forecastGrams").value(29))
                .andExpect(jsonPath("$.alerts.length()").value(1));
    }

    private void scan(MockHttpSession staff, String credential) throws Exception {
        mvc.perform(post("/api/staff/attendance").session(staff).with(csrf())
                .contentType("application/json").content("{\"device\":\"RFID\",\"credential\":\"" + credential + "\"}"))
                .andExpect(status().isOk());
    }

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
