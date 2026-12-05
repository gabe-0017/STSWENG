package ph.civiccare.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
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
import ph.civiccare.TestcontainersConfiguration;
import ph.civiccare.application.auth.AuthService;
import ph.civiccare.application.ledger.OutboxProcessor;
import ph.civiccare.domain.account.Role;
import ph.civiccare.domain.registration.RegistrationService;

/** The daily expiry job: IDs past their validity date become EXPIRED, reach the ledger, and can be renewed. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ExpiryIntegrationTest {

    private static final String PASSWORD = "Test-password-1";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private AuthService authService;
    @Autowired
    private RegistrationService registrations;
    @Autowired
    private OutboxProcessor outbox;
    @Autowired
    private JdbcTemplate jdbc;

    private String lguToken;
    private String shopToken;
    private String adminToken;

    @BeforeEach
    void createStaff() throws Exception {
        lguToken = staffToken("lgu", Role.LGU_STAFF);
        shopToken = staffToken("shop", Role.ESTABLISHMENT);
        adminToken = staffToken("admin", Role.GOV_ADMIN);
    }

    @Test
    void idPastItsValidityDateIsExpiredAndWrittenToTheLedger() throws Exception {
        String citizenToken = signUpAndLogin();
        String govId = randomGovId();
        String registrationId = submitWith(citizenToken, seniorJson(govId));
        String cardNumber = approve(registrationId);
        setLastValidDay(registrationId, today().minusDays(1));

        runExpiryJob();

        mvc.perform(withToken(get("/api/v1/registrations/" + registrationId), lguToken))
                .andExpect(jsonPath("$.status").value("EXPIRED"));
        mvc.perform(withToken(post("/api/v1/id-verifications"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardNumber\":\"%s\"}".formatted(cardNumber)))
                .andExpect(jsonPath("$.outcome").value("EXPIRED"));
        mvc.perform(withToken(get("/api/v1/me/id-cards"), citizenToken)).andExpect(jsonPath("$", hasSize(0)));

        Integer audits = jdbc.queryForObject(
                "select count(*) from audit_log where action = 'REGISTRATION_EXPIRED' and target_id = ?",
                Integer.class, UUID.fromString(registrationId));
        assertThat(audits).isEqualTo(1);

        while (outbox.processBatch() > 0) {
            // write every queued entry to the ledger
        }
        mvc.perform(withToken(get("/api/v1/admin/ledger/entries").param("size", "50"), adminToken))
                .andExpect(jsonPath("$[*].operation", hasItem("EXPIRE")));
        mvc.perform(withToken(get("/api/v1/admin/ledger/consistency"), adminToken))
                .andExpect(jsonPath("$.intact").value(true));

        // Expired is not an open registration: the same person can apply again to renew
        submitWith(citizenToken, seniorJson(govId));
    }

    @Test
    void idsStillWithinTheirValidityAreLeftAlone() throws Exception {
        String lastDayToday = submitWith(signUpAndLogin(), seniorJson(randomGovId()));
        approve(lastDayToday);
        setLastValidDay(lastDayToday, today()); // valid through the end of today
        String fiveYears = submitWith(signUpAndLogin(), seniorJson(randomGovId()));
        approve(fiveYears);

        runExpiryJob();

        for (String id : new String[] {lastDayToday, fiveYears}) {
            mvc.perform(withToken(get("/api/v1/registrations/" + id), lguToken))
                    .andExpect(jsonPath("$.status").value("APPROVED"));
        }
    }

    @Test
    void revokedIdsAreNotTouched() throws Exception {
        String registrationId = submitWith(signUpAndLogin(), seniorJson(randomGovId()));
        approve(registrationId);
        mvc.perform(withToken(post("/api/v1/registrations/" + registrationId + "/revoke"), lguToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Issued in error\"}"))
                .andExpect(status().isOk());
        setLastValidDay(registrationId, today().minusDays(10));

        runExpiryJob();

        mvc.perform(withToken(get("/api/v1/registrations/" + registrationId), lguToken))
                .andExpect(jsonPath("$.status").value("REVOKED"));
    }

    // ---- helpers -----------------------------------------------------------------------------

    /** What the scheduler does: repeat until nothing is left to expire. */
    private void runExpiryJob() {
        while (registrations.expireDue() > 0) {
            // next batch
        }
    }

    private void setLastValidDay(String registrationId, LocalDate day) {
        jdbc.update("update id_cards set valid_until = ? where registration_id = ?", day,
                UUID.fromString(registrationId));
    }

    private static LocalDate today() {
        return LocalDate.now(RegistrationService.PH_ZONE);
    }

    private String staffToken(String prefix, Role role) throws Exception {
        String email = prefix + "-" + UUID.randomUUID() + "@civiccare.test";
        authService.createAccount(email, PASSWORD, "Test " + prefix, role);
        return login(email);
    }

    private String submitWith(String citizenToken, String registrationJson) throws Exception {
        String body = mvc.perform(withToken(post("/api/v1/registrations"), citizenToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registrationJson))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private String approve(String registrationId) throws Exception {
        String body = mvc.perform(withToken(post("/api/v1/registrations/" + registrationId + "/approve"), lguToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.idCard.cardNumber");
    }

    private String signUpAndLogin() throws Exception {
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

    private static String seniorJson(String govId) {
        return """
                {"recordType":"SC","fullName":"Test Sample Person","birthDate":"1950-06-01",
                 "address":"1 Test St, Quezon City","contactNumber":"09170000000",
                 "govIdNumber":"%s","lguCode":"QC-OSCA"}
                """.formatted(govId);
    }

    private static String randomGovId() {
        return "TEST-%012d".formatted(ThreadLocalRandom.current().nextLong(1_000_000_000_000L));
    }
}
