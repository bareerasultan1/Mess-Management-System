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
    @Autowired org.springframework.context.ApplicationContext context;

    @Test void studentCanToggleOwnAttendanceAndAdminCanIssueTheirBill() throws Exception {
        clock.time.set(Instant.parse("2026-12-15T03:00:00Z"));
        accounts.register("toggleuser","Toggle Demo Student","integration-test-only",Role.STUDENT,null);
        var student=login("toggleuser");
        var admin=login("admin");
        String change="/api/student/attendance/status";
        mvc.perform(post(change).session(student).with(csrf()).contentType("application/json").content("{\"status\":\"IN\",\"group\":\"BREAKFAST\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scanType").value("IN"));
        clock.advance(Duration.ofSeconds(6));
        mvc.perform(post(change).session(student).with(csrf()).contentType("application/json").content("{\"status\":\"IN\",\"group\":\"BREAKFAST\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(change).session(student).with(csrf()).contentType("application/json").content("{\"status\":\"OUT\",\"group\":\"BREAKFAST\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scanType").value("OUT"));
        mvc.perform(get("/api/student/attendance/summary").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.monthlyEntries").value(1)).andExpect(jsonPath("$.status").value("OUT"));
        mvc.perform(post("/api/admin/bills").session(admin).with(csrf()).contentType("application/json")
                .content("{\"username\":\"toggleuser\",\"period\":\"2026-12\",\"registrationNumber\":\"2026009\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.meals").value(1));
        mvc.perform(get("/api/admin/bills").session(admin).param("period","2026-12"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.username=='toggleuser')].billId").value("BILL-2026009-2026-12"));
        mvc.perform(get("/api/admin/bills").session(student)).andExpect(status().isForbidden());
        mvc.perform(get("/api/student/bills").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post("/api/student/bills/BILL-2026009-2026-12/simulate-payment").session(student).with(csrf()))
                .andExpect(status().isBadRequest());
    }

    @Test void mealGroupsKeepSeparateStatusAndChargeLunchAndDinnerOnlyOnce() throws Exception {
        accounts.register("mealplanstudent", "Meal Plan Student", "integration-test-only", Role.STUDENT, null);
        var student = login("mealplanstudent");
        var admin = login("admin");
        clock.time.set(Instant.parse("2026-12-18T08:00:00Z"));
        changeMealStatus(student, "LUNCH_DINNER", "IN").andExpect(status().isBadRequest());
        changeMealStatus(student, "BREAKFAST", "IN").andExpect(status().isBadRequest());
        clock.time.set(Instant.parse("2026-12-18T03:00:00Z"));
        changeMealStatus(student, "BREAKFAST", "IN").andExpect(status().isOk())
                .andExpect(jsonPath("$.mealType").value("BREAKFAST"));

        clock.advance(Duration.ofSeconds(6));
        changeMealStatus(student, "LUNCH_DINNER", "IN").andExpect(status().isOk())
                .andExpect(jsonPath("$.mealType").value("LUNCH"));
        clock.advance(Duration.ofSeconds(6));
        changeMealStatus(student, "BREAKFAST", "OUT").andExpect(status().isOk())
                .andExpect(jsonPath("$.mealType").value("BREAKFAST"));
        mvc.perform(get("/api/student/attendance/summary").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.breakfastStatus").value("OUT"))
                .andExpect(jsonPath("$.lunchDinnerStatus").value("IN"));
        clock.time.set(Instant.parse("2026-12-19T08:00:00Z"));
        mvc.perform(get("/api/student/attendance/summary").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lunchDinnerStatus").value("IN"));
        mvc.perform(get("/api/student/bills/weekly").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalPaisa").value(147000));
        mvc.perform(get("/api/admin/bills/daily").param("day","2026-12-19").session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.username=='mealplanstudent')].totalPaisa").value(60000));
        changeMealStatus(student, "LUNCH_DINNER", "OUT").andExpect(status().isOk());
        clock.time.set(Instant.parse("2026-12-20T08:00:00Z"));
        mvc.perform(get("/api/student/attendance/summary").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lunchDinnerStatus").value("OUT"));
        mvc.perform(get("/api/student/attendance/summary").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.monthlyEntries").value(3));
        mvc.perform(get("/api/admin/attendance/roster").param("day","2026-12-18").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.username=='mealplanstudent')].breakfastStatus").value("OUT"))
                .andExpect(jsonPath("$[?(@.username=='mealplanstudent')].lunchDinnerStatus").value("IN"))
                .andExpect(jsonPath("$[?(@.username=='mealplanstudent')].entries").value(2));

        mvc.perform(post("/api/admin/bills").session(admin).with(csrf()).contentType("application/json")
                .content("""
                        {"username":"mealplanstudent","period":"2026-12","registrationNumber":"2026010"}
                        """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.meals").value(3))
                .andExpect(jsonPath("$.mealPaisa").value(147000))
                .andExpect(jsonPath("$.projectTopiPaisa").value(2500))
                .andExpect(jsonPath("$.internetPaisa").value(70000))
                .andExpect(jsonPath("$.servicePaisa").value(4390))
                .andExpect(jsonPath("$.gasPaisa").value(4390))
                .andExpect(jsonPath("$.payablePaisa").value(228280));
        assertThat(db.sql("select gas_paisa from bills where student_id='2026010'").query(Long.class).single())
                .isEqualTo(4390L);
        mvc.perform(get("/api/student/bills").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

        db.sql("update users set created_at='2026-12-01' where username='mealplanstudent'").update();
        clock.time.set(Instant.parse("2026-12-31T19:05:00Z"));
        var monthlyBilling = context.getBean("integratedBilling");
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(monthlyBilling,"closePreviousMonth");
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(monthlyBilling,"closePreviousMonth");
        assertThat(db.sql("select count(*) from campus_bill_close where registration_number='2026010'")
                .query(Long.class).single()).isEqualTo(1L);
        mvc.perform(get("/api/student/bills").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].payablePaisa").value(228280));
        assertThat(db.sql("select net_paisa from bills where student_id='2026010'").query(Long.class).single())
                .isEqualTo(228280L);
    }

    private org.springframework.test.web.servlet.ResultActions changeMealStatus(
            MockHttpSession student, String group, String state) throws Exception {
        return mvc.perform(post("/api/student/attendance/status").session(student).with(csrf())
                .contentType("application/json").content("""
                        {"group":"%s","status":"%s"}
                        """.formatted(group,state)));
    }

    @Test void adminsPublishDatedMenusForStudentsAndStaff() throws Exception {
        var admin=login("admin");
        var staff=login("staff");
        var student=login("student");
        mvc.perform(post("/api/admin/menus").session(admin).with(csrf()).contentType("application/json")
                .content("""
                        {"day":"2027-01-20","meal":"LUNCH","dishes":"Rice and daal","special":false}
                        """)).andExpect(status().isOk());
        var saved=mvc.perform(get("/api/admin/menus").param("day","2027-01-20").session(admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id=new com.fasterxml.jackson.databind.ObjectMapper().readTree(saved).get(0).get("id").asText();
        mvc.perform(get("/api/staff/menus/published").param("day","2027-01-20").session(staff))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post("/api/admin/menus/{id}/publish",id).session(admin).with(csrf()).contentType("application/json")
                .content("{\"version\":0}")).andExpect(status().isOk());
        mvc.perform(get("/api/staff/menus/published").param("day","2027-01-20").session(staff))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].dishes").value("Rice and daal"));
        mvc.perform(get("/api/student/menus").param("day","2027-01-20").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].dishes").value("Rice and daal"));
        mvc.perform(put("/api/admin/menus/{id}",id).session(admin).with(csrf()).contentType("application/json")
                .content("""
                        {"version":1,"dishes":"Chicken and rice","special":false}
                        """)).andExpect(status().isOk());
        mvc.perform(get("/api/student/menus").param("day","2027-01-20").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].dishes").value("Chicken and rice"));
        mvc.perform(get("/api/student/menus").param("day","2027-01-21").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test void csvPublishesUpdatesAndRepeatsOnlyTheMatchingWeekday() throws Exception {
        var admin = login("admin");
        var student = login("student");
        var staff = login("staff");
        String rows = """
                [{"day":"2027-02-01","meal":"BREAKFAST","dishes":"Paratha, tea"},
                 {"day":"2027-02-01","meal":"LUNCH","dishes":"Daal and rice"},
                 {"day":"2027-02-02","meal":"LUNCH","dishes":"Chicken karahi"}]
                """;
        mvc.perform(post("/api/admin/menus/import").session(admin).with(csrf()).contentType("application/json")
                .content(rows)).andExpect(status().isOk()).andExpect(jsonPath("$.published").value(3));
        mvc.perform(get("/api/student/menus").param("day","2027-02-01").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$[1].dishes").value("Daal and rice"));

        String update = """
                [{"day":"2027-02-01","meal":"LUNCH","dishes":"Vegetable pulao"},
                 {"day":"2027-02-08","meal":"BREAKFAST","dishes":"Eggs and tea"}]
                """;
        mvc.perform(post("/api/staff/menus/import").session(staff).with(csrf()).contentType("application/json")
                .content(update)).andExpect(status().isOk()).andExpect(jsonPath("$.published").value(2));
        mvc.perform(get("/api/student/menus").param("day","2027-02-01").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].dishes").value("Paratha, tea"))
                .andExpect(jsonPath("$[1].dishes").value("Vegetable pulao"));
        mvc.perform(get("/api/staff/menus/published").param("day","2027-02-08").session(staff))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].dishes").value("Eggs and tea"))
                .andExpect(jsonPath("$[1].day").value("2027-02-01"))
                .andExpect(jsonPath("$[1].dishes").value("Vegetable pulao"));
        mvc.perform(get("/api/student/menus").param("day","2027-02-09").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].dishes").value("Chicken karahi"));
    }

    @Test void adminsSeeNewComplaintsAndStudentsSeeTheUpdatedStatus() throws Exception {
        var student = login("student");
        var admin = login("admin");
        var submitted = mvc.perform(post("/api/student/feedback").session(student).with(csrf())
                .contentType("application/json").content("""
                        {"kind":"COMPLAINT","body":"Please check the water dispenser."}
                        """)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String ref = new com.fasterxml.jackson.databind.ObjectMapper().readTree(submitted).get("ref").asText();
        mvc.perform(get("/api/admin/cases").session(student)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/cases").session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].ref").value(ref)).andExpect(jsonPath("$[0].status").value("OPEN"));
        var update = org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .patch("/api/admin/cases/{ref}",ref).with(csrf()).contentType("application/json")
                .content("""
                        {"from":"OPEN","to":"IN_REVIEW"}
                        """);
        mvc.perform(update.session(admin)).andExpect(status().isOk());
        mvc.perform(post("/api/track").session(student).with(csrf()).contentType("application/json").content(submitted))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_REVIEW"));
    }

    @Test void allRolesCanChangeTheirOwnPasswordAndManageMenuNotices() throws Exception {
        var admin = login("admin");
        mvc.perform(post("/api/admin/menus/import").session(admin).with(csrf()).contentType("application/json")
                .content("""
                        [{"day":"2027-03-01","meal":"DINNER","dishes":"Chana and naan"}]
                        """)).andExpect(status().isOk());
        mvc.perform(get("/api/account/profile")).andExpect(status().isUnauthorized());
        for (Role role : java.util.List.of(Role.STUDENT,Role.STAFF,Role.ADMIN)) {
            String username = "profile" + role.name().toLowerCase(java.util.Locale.ROOT);
            accounts.register(username,"Profile Test", "integration-test-only",role,null);
            var account = login(username);
            mvc.perform(get("/api/account/profile").session(account))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Profile Test"));
            mvc.perform(get("/api/account/notices").session(account))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].kind").value("MENU"));
            mvc.perform(put("/api/account/settings").session(account).with(csrf()).contentType("application/json")
                    .content("""
                            {"notifications":true,"menuUpdates":false,"paymentReminders":true,"darkMode":true}
                            """)).andExpect(status().isOk());
            mvc.perform(get("/api/account/notices").session(account))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            mvc.perform(get("/api/account/profile").session(account))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.darkMode").value(true));
            mvc.perform(post("/api/account/password").session(account).with(csrf()).contentType("application/json")
                    .content("""
                            {"currentPassword":"wrong-password","password":"new-profile-password","confirmPassword":"new-profile-password"}
                            """)).andExpect(status().isBadRequest());
            mvc.perform(post("/api/account/password").session(account).with(csrf()).contentType("application/json")
                    .content("""
                            {"currentPassword":"integration-test-only","password":"new-profile-password","confirmPassword":"new-profile-password"}
                            """)).andExpect(status().isOk());
            mvc.perform(formLogin().user(username).password("new-profile-password"))
                    .andExpect(authenticated().withUsername(username));
        }
    }

    @Test void loginHistoryRememberMeAndSingleUsePasswordReset() throws Exception {
        accounts.register("recoverstudent", "Recovery Student", "integration-test-only", Role.STUDENT, null);
        var remembered = mvc.perform(portalLogin("recoverstudent", "student").param("remember-me","true"))
                .andExpect(authenticated().withUsername("recoverstudent")).andReturn().getResponse().getCookie("remember-me");
        assertThat(remembered).isNotNull();
        mvc.perform(get("/api/student/attendance").cookie(remembered))
                .andExpect(status().isOk()).andExpect(authenticated().withUsername("recoverstudent"));
        assertThat(db.sql("""
                select h.role from campus_login_history h join users u on u.id=h.user_id
                where u.username='recoverstudent'
                """).query(String.class).list()).containsExactly("STUDENT");
        var admin = login("admin");
        var staff = login("staff");
        assertThat(db.sql("select distinct role from campus_login_history").query(String.class).list())
                .contains("STUDENT","STAFF","ADMIN");
        String issue = "{\"username\":\"recoverstudent\"}";
        mvc.perform(post("/api/admin/reset-codes").session(staff).with(csrf()).contentType("application/json").content(issue))
                .andExpect(status().isForbidden());
        String codeResponse = mvc.perform(post("/api/admin/reset-codes").session(admin).with(csrf())
                .contentType("application/json").content(issue)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String code = new com.fasterxml.jackson.databind.ObjectMapper().readTree(codeResponse).get("code").asText();
        String reset = """
                {"username":"recoverstudent","code":"%s","password":"changed-password","confirmPassword":"changed-password"}
                """.formatted(code);
        mvc.perform(post("/api/reset-password").with(csrf()).contentType("application/json").content(reset))
                .andExpect(status().isOk());
        mvc.perform(post("/api/reset-password").with(csrf()).contentType("application/json").content(reset))
                .andExpect(status().isBadRequest());
        assertThat(db.sql("select count(*) from persistent_logins where username='recoverstudent'").query(Integer.class).single())
                .isZero();
        mvc.perform(formLogin().user("recoverstudent").password("changed-password"))
                .andExpect(authenticated().withUsername("recoverstudent"));
    }

    @Test void loginScreensKeepStudentAndOperationsAccountsSeparate() throws Exception {
        mvc.perform(portalLogin("student", "student"))
                .andExpect(authenticated().withUsername("student"));
        mvc.perform(portalLogin("admin", "admin"))
                .andExpect(authenticated().withUsername("admin"));
        mvc.perform(portalLogin("staff", "staff"))
                .andExpect(authenticated().withUsername("staff"));
        mvc.perform(portalLogin("student", "admin"))
                .andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl("/?login=failed#admin"));
        mvc.perform(portalLogin("admin", "student"))
                .andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl("/?login=failed#login"));
        mvc.perform(portalLogin("admin", "staff"))
                .andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl("/?login=failed#staff"));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder portalLogin(String user, String portal) {
        return post("/login").with(csrf()).param("username", user).param("password", "integration-test-only")
                .param("portal", portal);
    }

    @Test void visitorsRegisterStudentAccountsAndSignIn() throws Exception {
        String registration = """
                {"fullName":"New Student","username":"newstudent","password":"integration-test-only",
                 "confirmPassword":"integration-test-only"}
                """;
        mvc.perform(post("/api/register").contentType("application/json").content(registration))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/register").with(csrf()).contentType("application/json").content(registration))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/register").with(csrf()).contentType("application/json").content(registration))
                .andExpect(status().isBadRequest());
        var account = login("newstudent");
        mvc.perform(get("/api/student/attendance").session(account)).andExpect(status().isOk());
        mvc.perform(get("/api/staff/inventory").session(account)).andExpect(status().isForbidden());
    }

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
        mvc.perform(get("/api/student/attendance/summary").session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OUT"))
                .andExpect(jsonPath("$.monthlyEntries").value(1))
                .andExpect(jsonPath("$.days[0].day").value("2026-11-19"));
        mvc.perform(get("/api/staff/attendance/roster").session(staff).param("day","2026-11-19"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.username=='student')].entries").value(1));
        mvc.perform(get("/api/admin/attendance/roster").session(login("admin")).param("allStudents","true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.username=='student2')]").isNotEmpty());
        mvc.perform(get("/api/staff/attendance/roster").session(student)).andExpect(status().isForbidden());
        mvc.perform(post("/api/staff/bills").session(staff).with(csrf()).contentType("application/json")
                .content("{\"username\":\"student\",\"period\":\"2026-11\"}")).andExpect(status().isForbidden());
        clock.time.set(Instant.parse("2026-12-01T08:00:00Z"));
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/api/admin/bills").session(login("admin")).with(csrf()).contentType("application/json")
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
