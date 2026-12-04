package ph.civiccare.web;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import ph.civiccare.TestcontainersConfiguration;
import ph.civiccare.application.auth.AuthService;
import ph.civiccare.domain.account.Role;

/** Tax claims: establishment files its discounts, government admin reviews, rejection releases them. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class TaxClaimFlowIntegrationTest {

    private static final String PASSWORD = "Test-password-1";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private AuthService authService;

    private String lguToken;
    private String shopToken;
    private String adminToken;
    private String cardNumber;

    @BeforeEach
    void setUp() throws Exception {
        lguToken = accountToken("lgu", "Test LGU Staff", Role.LGU_STAFF);
        shopToken = accountToken("shop", "Test Botika", Role.ESTABLISHMENT);
        adminToken = accountToken("admin", "Test NCSC Admin", Role.GOV_ADMIN);
        cardNumber = approvedSeniorCard();
    }

    @Test
    void shopFilesClaimAndAdminApproves() throws Exception {
        logDiscount("1000.00");
        logDiscount("500.00");

        mvc.perform(withToken(get("/api/v1/tax-claims/unclaimed"), shopToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.totalDiscount").value(300.00));

        String body = mvc.perform(withToken(post("/api/v1/tax-claims"), shopToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.transactionCount").value(2))
                .andExpect(jsonPath("$.totalDiscount").value(300.00))
                .andExpect(jsonPath("$.establishmentName").value("Test Botika"))
                .andReturn().getResponse().getContentAsString();
        String claimId = JsonPath.read(body, "$.id");

        // Nothing left to claim, so a second filing is refused
        mvc.perform(withToken(get("/api/v1/tax-claims/unclaimed"), shopToken))
                .andExpect(jsonPath("$.count").value(0));
        mvc.perform(withToken(post("/api/v1/tax-claims"), shopToken))
                .andExpect(status().isBadRequest());

        mvc.perform(withToken(get("/api/v1/tax-claims").param("status", "SUBMITTED").param("size", "100"), adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id", hasItem(claimId)));

        mvc.perform(withToken(post("/api/v1/tax-claims/" + claimId + "/approve"), adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
        mvc.perform(withToken(post("/api/v1/tax-claims/" + claimId + "/approve"), adminToken))
                .andExpect(status().isConflict());

        mvc.perform(withToken(get("/api/v1/tax-claims/mine"), shopToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("APPROVED"));
    }

    @Test
    void rejectedClaimReleasesDiscountsForANewClaim() throws Exception {
        logDiscount("1000.00");
        String body = mvc.perform(withToken(post("/api/v1/tax-claims"), shopToken))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String claimId = JsonPath.read(body, "$.id");

        mvc.perform(withToken(post("/api/v1/tax-claims/" + claimId + "/reject"), adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(withToken(post("/api/v1/tax-claims/" + claimId + "/reject"), adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Receipts missing\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.reason").value("Receipts missing"));

        mvc.perform(withToken(get("/api/v1/tax-claims/unclaimed"), shopToken))
                .andExpect(jsonPath("$.count").value(1));
        mvc.perform(withToken(post("/api/v1/tax-claims"), shopToken))
                .andExpect(status().isCreated());
    }

    @Test
    void rolesAreEnforced() throws Exception {
        mvc.perform(withToken(post("/api/v1/tax-claims"), adminToken)).andExpect(status().isForbidden());
        mvc.perform(withToken(get("/api/v1/tax-claims"), shopToken)).andExpect(status().isForbidden());
        mvc.perform(withToken(get("/api/v1/tax-claims"), lguToken)).andExpect(status().isForbidden());
        mvc.perform(withToken(get("/api/v1/admin/overview"), shopToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/tax-claims")).andExpect(status().isUnauthorized());
    }

    @Test
    void adminOverviewReturnsTotalsOnly() throws Exception {
        logDiscount("1000.00");

        mvc.perform(withToken(get("/api/v1/admin/overview"), adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeSeniorIds").value(greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.establishments").value(greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.discountsLogged").value(greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.fullName").doesNotExist());
    }

    // ---- helpers -----------------------------------------------------------------------------

    private void logDiscount(String amount) throws Exception {
        mvc.perform(withToken(post("/api/v1/discounts"), shopToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardNumber\":\"%s\",\"category\":\"MEDICINE\",\"purchaseAmount\":%s}"
                                .formatted(cardNumber, amount)))
                .andExpect(status().isCreated());
    }

    private String approvedSeniorCard() throws Exception {
        String citizenToken = accountTokenSignUp();
        String submitted = mvc.perform(withToken(post("/api/v1/registrations"), citizenToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"recordType":"SC","fullName":"Test Sample Person","birthDate":"1950-06-01",
                                 "address":"1 Test St, Quezon City","govIdNumber":"%s","lguCode":"QC-OSCA"}
                                """.formatted("TEST-%012d".formatted(ThreadLocalRandom.current().nextLong(1_000_000_000_000L)))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(submitted, "$.id");
        String approved = mvc.perform(withToken(post("/api/v1/registrations/" + id + "/approve"), lguToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(approved, "$.idCard.cardNumber");
    }

    private String accountToken(String prefix, String name, Role role) throws Exception {
        String email = prefix + "-" + UUID.randomUUID() + "@civiccare.test";
        authService.createAccount(email, PASSWORD, name, role);
        return login(email);
    }

    private String accountTokenSignUp() throws Exception {
        String email = "citizen-" + UUID.randomUUID() + "@civiccare.test";
        mvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\",\"fullName\":\"Test Sample\"}"
                                .formatted(email, PASSWORD)))
                .andExpect(status().isCreated());
        return login(email);
    }

    private String login(String email) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private static MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }
}
