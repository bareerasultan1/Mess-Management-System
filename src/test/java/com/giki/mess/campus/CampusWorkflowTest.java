package com.giki.mess.campus;

import com.giki.mess.campus.alerts.Delivery;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles({"demo", "integrated"})
@TestPropertySource(properties = "MESS_DEMO_PASSWORD=integration-test-only")
class CampusWorkflowTest extends PostgresSuite {
    @Autowired MockMvc mvc;
    @Autowired Delivery delivery;

    @Test void menuEditsRespectVersionVisibilityAndNotificationRules() throws Exception {
        var staff = login("staff");
        var student = login("student");
        var admin = login("admin");
        String draft = """
                {"day":"2026-11-18","meal":"LUNCH","dishes":"Daal","special":false}
                """;
        String created = mvc.perform(post("/api/staff/menus").session(staff).with(csrf())
                .contentType(APPLICATION_JSON).content(draft))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String path = "/api/staff/menus/" + JsonPath.<String>read(created, "$.id");
        mvc.perform(post("/api/staff/menus").session(staff).with(csrf())
                .contentType(APPLICATION_JSON).content(draft))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").isString());

        String edit = """
                {"version":0,"dishes":"Chana","special":false}
                """;
        mvc.perform(put(path).session(student).with(csrf()).contentType(APPLICATION_JSON).content(edit))
                .andExpect(status().isForbidden());
        mvc.perform(put(path).session(admin).with(csrf()).contentType(APPLICATION_JSON).content(edit))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/staff/menus").session(staff))
                .andExpect(jsonPath("$[0].dishes").value("Daal"))
                .andExpect(jsonPath("$[0].version").value(0));
        mvc.perform(put(path).session(staff).with(csrf()).contentType(APPLICATION_JSON).content(edit))
                .andExpect(status().isOk());
        assertThat(delivery.runOne()).isFalse();
        mvc.perform(get("/api/student/menus").session(student)).andExpect(jsonPath("$").isEmpty());

        mvc.perform(post(path + "/publish").session(staff).with(csrf())
                .contentType(APPLICATION_JSON).content("{\"version\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.event").isString());
        assertThat(delivery.runOne()).isTrue();
        mvc.perform(put(path).session(staff).with(csrf()).contentType(APPLICATION_JSON).content(edit))
                .andExpect(status().isConflict());
        assertThat(delivery.runOne()).isFalse();
        mvc.perform(put(path).session(staff).with(csrf()).contentType(APPLICATION_JSON)
                .content("{\"version\":2,\"dishes\":\"Pulao\",\"special\":true}"))
                .andExpect(status().isOk());
        assertThat(delivery.runOne()).isTrue();
        assertThat(delivery.runOne()).isFalse();
        mvc.perform(get("/api/student/menus").session(student))
                .andExpect(jsonPath("$[0].dishes").value("Pulao"))
                .andExpect(jsonPath("$[0].version").value(3));
        for (var recipient : new MockHttpSession[]{student, login("student2")}) {
            mvc.perform(get("/api/student/inbox").session(recipient))
                    .andExpect(jsonPath("$.length()").value(2))
                    .andExpect(jsonPath("$[*].kind", containsInAnyOrder("MENU", "SPECIAL_MEAL")));
        }
    }

    @Test void anonymousFeedbackCanBeResolvedWithoutDisclosingItsBodyInTracking() throws Exception {
        var staff = login("staff");
        var student = login("student");
        String submitted = mvc.perform(post("/api/student/feedback").session(student).with(csrf())
                .contentType(APPLICATION_JSON).content("{\"kind\":\"FEEDBACK\",\"body\":\"Long lunch queue\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ref").isString())
                .andReturn().getResponse().getContentAsString();
        String ref = JsonPath.read(submitted, "$.ref");
        mvc.perform(get("/api/staff/cases").session(student)).andExpect(status().isForbidden());
        mvc.perform(get("/api/staff/cases").session(staff))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].ref").value(ref))
                .andExpect(jsonPath("$[0].body").value("Long lunch queue"));

        String path = "/api/staff/cases/" + ref;
        String review = "{\"from\":\"OPEN\",\"to\":\"IN_REVIEW\"}";
        mvc.perform(patch(path).session(staff).with(csrf()).contentType(APPLICATION_JSON)
                .content("{\"to\":\"IN_REVIEW\"}")).andExpect(status().isBadRequest());
        mvc.perform(patch(path).session(staff).with(csrf()).contentType(APPLICATION_JSON)
                .content("{\"from\":\"OPEN\",\"to\":\"CLOSED\"}")).andExpect(status().isBadRequest());
        mvc.perform(patch(path).session(student).with(csrf()).contentType(APPLICATION_JSON).content(review))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/track").with(csrf()).contentType(APPLICATION_JSON).content(submitted))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN"));
        mvc.perform(patch(path).session(staff).with(csrf()).contentType(APPLICATION_JSON).content(review))
                .andExpect(status().isOk());
        mvc.perform(patch(path).session(staff).with(csrf()).contentType(APPLICATION_JSON).content(review))
                .andExpect(status().isConflict());
        mvc.perform(patch(path).session(staff).with(csrf()).contentType(APPLICATION_JSON)
                .content("{\"from\":\"IN_REVIEW\",\"to\":\"RESOLVED\"}")).andExpect(status().isOk());
        mvc.perform(post("/api/track").with(csrf()).contentType(APPLICATION_JSON).content(submitted))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolved").exists()).andExpect(jsonPath("$.body").doesNotExist());
        mvc.perform(post("/api/track").with(csrf()).contentType(APPLICATION_JSON)
                .content("{\"ref\":\"" + UUID.randomUUID() + "\"}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/track").with(csrf()).contentType(APPLICATION_JSON)
                .content("{\"ref\":\"invalid\"}")).andExpect(status().isBadRequest());
    }

    private MockHttpSession login(String username) throws Exception {
        return (MockHttpSession) mvc.perform(formLogin().user(username).password("integration-test-only"))
                .andExpect(authenticated().withUsername(username)).andReturn().getRequest().getSession(false);
    }
}
