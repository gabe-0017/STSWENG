package ph.civiccare.web;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import ph.civiccare.TestcontainersConfiguration;
import ph.civiccare.application.auth.AuthService;
import ph.civiccare.application.ledger.LedgerIntegrityService;
import ph.civiccare.application.ledger.OutboxProcessor;
import ph.civiccare.domain.account.Role;

/** Approvals and revocations reach the hash-chained ledger, and tampering with it is detected. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class LedgerIntegrationTest {

    private static final String PASSWORD = "Test-password-1";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private AuthService authService;
    @Autowired
    private OutboxProcessor processor;
    @Autowired
    private LedgerIntegrityService integrity;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private jakarta.persistence.EntityManager em;

    private String lguToken;
    private String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        lguToken = accountToken("lgu", Role.LGU_STAFF);
        adminToken = accountToken("admin", Role.GOV_ADMIN);
    }

    @Test
    void approvalAndRevocationAreWrittenToTheLedger() throws Exception {
        String registrationId = approvedRegistration();
        mvc.perform(withToken(get("/api/v1/registrations/" + registrationId), lguToken))
                .andExpect(jsonPath("$.ledgerStatus").value("PENDING"));

        drainOutbox();
        mvc.perform(withToken(get("/api/v1/registrations/" + registrationId), lguToken))
                .andExpect(jsonPath("$.ledgerStatus").value("CONFIRMED"));

        mvc.perform(withToken(post("/api/v1/registrations/" + registrationId + "/revoke"), lguToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Test revocation\"}"))
                .andExpect(status().isOk());
        drainOutbox();

        mvc.perform(withToken(get("/api/v1/admin/ledger/consistency"), adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intact").value(true))
                .andExpect(jsonPath("$.entries").value(greaterThanOrEqualTo(2)))
                .andExpect(jsonPath("$.pendingWrites").value(0))
                .andExpect(jsonPath("$.brokenAtSeq").value(nullValue()));

        mvc.perform(withToken(get("/api/v1/admin/ledger/entries").param("size", "2"), adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].operation").value("REVOKE"));
    }

    @Test
    void onlyGovernmentCanSeeTheLedger() throws Exception {
        mvc.perform(withToken(get("/api/v1/admin/ledger/consistency"), lguToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/ledger/consistency")).andExpect(status().isUnauthorized());
    }

    /** Rolled back at the end of the test, so the tampering never reaches other tests. */
    @Test
    @Transactional
    void editingAnOldEntryBreaksTheChain() throws Exception {
        approvedRegistration();
        drainOutbox();
        em.flush();
        Long lastSeq = jdbc.queryForObject("select max(seq) from ledger_entries", Long.class);

        jdbc.update("update ledger_entries set payload = '{\"tampered\":true}' where seq = ?", lastSeq);
        em.clear(); // forget the cached copy so the check reads what is really in the table

        LedgerIntegrityService.Report report = integrity.check();
        org.assertj.core.api.Assertions.assertThat(report.intact()).isFalse();
        org.assertj.core.api.Assertions.assertThat(report.brokenAtSeq()).isEqualTo(lastSeq);
        org.assertj.core.api.Assertions.assertThat(report.problem()).contains("changed after it was written");
    }

    // ---- helpers -----------------------------------------------------------------------------

    private void drainOutbox() {
        int guard = 0;
        while (processor.processBatch() > 0 && guard++ < 50) {
            // keep going until nothing is pending
        }
    }

    private String approvedRegistration() throws Exception {
        String citizenToken = signUpToken();
        String submitted = mvc.perform(withToken(post("/api/v1/registrations"), citizenToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"recordType":"SC","fullName":"Test Sample Person","birthDate":"1950-06-01",
                                 "address":"1 Test St, Quezon City","govIdNumber":"%s","lguCode":"QC-OSCA"}
                                """.formatted("TEST-%012d".formatted(ThreadLocalRandom.current().nextLong(1_000_000_000_000L)))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(submitted, "$.id");
        mvc.perform(withToken(post("/api/v1/registrations/" + id + "/approve"), lguToken))
                .andExpect(status().isOk());
        return id;
    }

    private String accountToken(String prefix, Role role) throws Exception {
        String email = prefix + "-" + UUID.randomUUID() + "@civiccare.test";
        authService.createAccount(email, PASSWORD, "Test " + prefix, role);
        return login(email);
    }

    private String signUpToken() throws Exception {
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
