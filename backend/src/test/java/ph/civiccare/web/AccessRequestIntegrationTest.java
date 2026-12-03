package ph.civiccare.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import ph.civiccare.TestcontainersConfiguration;
import ph.civiccare.application.auth.AuthService;
import ph.civiccare.domain.account.Role;

/** Request access: LGU staff and shops ask, a government admin decides, only then can they log in. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class AccessRequestIntegrationTest {

    private static final String PASSWORD = "Test-password-1";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private AuthService authService;

    private String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        String email = "admin-" + UUID.randomUUID() + "@civiccare.test";
        authService.createAccount(email, PASSWORD, "Test Admin", Role.GOV_ADMIN);
        adminToken = JsonPath.read(login(email, PASSWORD).andReturn().getResponse().getContentAsString(),
                "$.accessToken");
    }

    @Test
    void approvedShopCanLogInOnlyAfterApproval() throws Exception {
        String email = "shop-" + UUID.randomUUID() + "@civiccare.test";
        mvc.perform(request(email, "ESTABLISHMENT", "Test Mini Mart")).andExpect(status().isCreated());

        // Not yet: the person is told where the request stands
        login(email, PASSWORD).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(containsString("waiting for approval")));
        // A stranger guessing the email learns nothing
        login(email, "Some-other-password-1").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid email or password"));

        String id = pendingIdFor(email);
        mvc.perform(withToken(post("/api/v1/admin/access-requests/" + id + "/approve"), adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        login(email, PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ESTABLISHMENT"));

        // Deciding twice is refused
        mvc.perform(withToken(post("/api/v1/admin/access-requests/" + id + "/approve"), adminToken))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectedRequestExplainsWhy() throws Exception {
        String email = "lgu-" + UUID.randomUUID() + "@civiccare.test";
        mvc.perform(request(email, "LGU_STAFF", "Quezon City OSCA")).andExpect(status().isCreated());
        String id = pendingIdFor(email);

        mvc.perform(withToken(post("/api/v1/admin/access-requests/" + id + "/reject"), adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Could not confirm this office\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));

        login(email, PASSWORD).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(containsString("Could not confirm this office")));
    }

    @Test
    void cannotRequestGovernmentOrCitizenAccessOrReuseAnEmail() throws Exception {
        String email = "x-" + UUID.randomUUID() + "@civiccare.test";
        mvc.perform(request(email, "GOV_ADMIN", "Nope")).andExpect(status().isBadRequest());
        mvc.perform(request(email, "CITIZEN", "Nope")).andExpect(status().isBadRequest());

        mvc.perform(request(email, "ESTABLISHMENT", "Shop")).andExpect(status().isCreated());
        mvc.perform(request(email, "ESTABLISHMENT", "Shop")).andExpect(status().isConflict());

        String taken = "taken-" + UUID.randomUUID() + "@civiccare.test";
        authService.createAccount(taken, PASSWORD, "Existing", Role.CITIZEN);
        mvc.perform(request(taken, "ESTABLISHMENT", "Shop")).andExpect(status().isConflict());
    }

    @Test
    void onlyGovernmentSeesTheQueue() throws Exception {
        mvc.perform(get("/api/v1/admin/access-requests")).andExpect(status().isUnauthorized());

        String email = "shop-" + UUID.randomUUID() + "@civiccare.test";
        authService.createAccount(email, PASSWORD, "Some Shop", Role.ESTABLISHMENT);
        String shopToken = JsonPath.read(login(email, PASSWORD).andReturn().getResponse().getContentAsString(),
                "$.accessToken");
        mvc.perform(withToken(get("/api/v1/admin/access-requests"), shopToken)).andExpect(status().isForbidden());

        mvc.perform(withToken(get("/api/v1/admin/access-requests/pending-count"), adminToken))
                .andExpect(status().isOk());
    }

    // ---- helpers -----------------------------------------------------------------------------

    private String pendingIdFor(String email) throws Exception {
        String body = mvc.perform(withToken(get("/api/v1/admin/access-requests")
                        .param("status", "PENDING").param("size", "100"), adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].email").value(hasItem(email)))
                .andReturn().getResponse().getContentAsString();
        java.util.List<String> ids = JsonPath.read(body, "$.content[?(@.email=='" + email + "')].id");
        return ids.get(0);
    }

    private static MockHttpServletRequestBuilder request(String email, String role, String name) {
        return post("/api/v1/auth/access-request")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email":"%s","password":"%s","fullName":"%s","role":"%s","details":"1 Test St, Quezon City"}
                        """.formatted(email, PASSWORD, name, role));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    private static MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }
}
