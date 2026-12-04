package ph.civiccare.web;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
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
import ph.civiccare.domain.account.Role;
import ph.civiccare.domain.registration.RegistrationService;

/**
 * QR codes on ID cards: the citizen gets a signed code per usable card, the establishment scans it, sees only the
 * minimal result, and logs a discount that is tied to that card automatically.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class QrCodeFlowIntegrationTest {

    private static final String PASSWORD = "Test-password-1";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private AuthService authService;
    @Autowired
    private JdbcTemplate jdbc;

    private String lguToken;
    private String shopToken;

    @BeforeEach
    void createStaff() throws Exception {
        String lguEmail = "lgu-" + UUID.randomUUID() + "@civiccare.test";
        authService.createAccount(lguEmail, PASSWORD, "Test LGU Staff", Role.LGU_STAFF);
        lguToken = login(lguEmail);
        String shopEmail = "shop-" + UUID.randomUUID() + "@civiccare.test";
        authService.createAccount(shopEmail, PASSWORD, "Test Botika", Role.ESTABLISHMENT);
        shopToken = login(shopEmail);
    }

    @Test
    void citizenGetsOneQrCodePerUsableCardAndOnlyTheirOwn() throws Exception {
        String citizenToken = signUpAndLogin();
        String govId = randomGovId();
        String scId = submitWith(citizenToken, seniorJson(govId));
        approve(scId);
        submitWith(citizenToken, pwdJson(govId)); // still waiting for review: no card, no code yet

        mvc.perform(withToken(get("/api/v1/me/id-cards"), citizenToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].registrationId").value(scId))
                .andExpect(jsonPath("$[0].recordType").value("SC"))
                .andExpect(jsonPath("$[0].qrToken").isString());

        mvc.perform(withToken(get("/api/v1/me/id-cards"), signUpAndLogin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(withToken(get("/api/v1/me/id-cards"), shopToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/me/id-cards")).andExpect(status().isUnauthorized());
    }

    @Test
    void scanShowsOnlyTheMinimumAndTheDiscountIsTiedToTheCard() throws Exception {
        String citizenToken = signUpAndLogin();
        approve(submitWith(citizenToken, seniorJson(randomGovId())));
        String qr = qrCodeOf(citizenToken);

        mvc.perform(verify(qr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("VALID"))
                .andExpect(jsonPath("$.recordType").value("SC"))
                .andExpect(jsonPath("$.seniorAgeConfirmed").value(true))
                .andExpect(jsonPath("$.fullName").doesNotExist())
                .andExpect(jsonPath("$.birthDate").doesNotExist())
                .andExpect(jsonPath("$.address").doesNotExist())
                .andExpect(jsonPath("$.cardNumber").doesNotExist());

        // No card number needed: the server reads the card from the scanned code and checks it again
        mvc.perform(postDiscount(shopToken).contentType(MediaType.APPLICATION_JSON)
                        .content(discountJson(qr, "MEDICINE", "1000.00")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.recordType").value("SC"))
                .andExpect(jsonPath("$.discountAmount").value(200.00));

        mvc.perform(withToken(get("/api/v1/me/discounts"), citizenToken))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].establishmentName").value("Test Botika"));
    }

    @Test
    void pwdScanHidesDisabilityAndAge() throws Exception {
        String citizenToken = signUpAndLogin();
        approve(submitWith(citizenToken, pwdJson(randomGovId())));

        mvc.perform(verify(qrCodeOf(citizenToken)))
                .andExpect(jsonPath("$.outcome").value("VALID"))
                .andExpect(jsonPath("$.recordType").value("PWD"))
                .andExpect(jsonPath("$.seniorAgeConfirmed").value(nullValue()))
                .andExpect(jsonPath("$.disabilityClassification").doesNotExist());
    }

    @Test
    void revokedCardsCodeStopsWorkingAtOnce() throws Exception {
        String citizenToken = signUpAndLogin();
        String registrationId = submitWith(citizenToken, seniorJson(randomGovId()));
        approve(registrationId);
        String qr = qrCodeOf(citizenToken); // e.g. printed on the card before the revocation

        mvc.perform(withToken(post("/api/v1/registrations/" + registrationId + "/revoke"), lguToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Issued in error\"}"))
                .andExpect(status().isOk());

        mvc.perform(verify(qr))
                .andExpect(jsonPath("$.outcome").value("NOT_ACTIVE"))
                .andExpect(jsonPath("$.recordType").value(nullValue()));
        mvc.perform(postDiscount(shopToken).contentType(MediaType.APPLICATION_JSON)
                        .content(discountJson(qr, "GROCERIES", "300.00")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Not eligible"));
        mvc.perform(withToken(get("/api/v1/me/id-cards"), citizenToken)).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void codeExpiresWithTheCard() throws Exception {
        String citizenToken = signUpAndLogin();
        String registrationId = submitWith(citizenToken, seniorJson(randomGovId()));
        approve(registrationId);
        // The card's last valid day was yesterday (Philippine time); the daily job has not run yet
        jdbc.update("update id_cards set valid_until = ? where registration_id = ?",
                LocalDate.now(RegistrationService.PH_ZONE).minusDays(1), UUID.fromString(registrationId));
        String qr = qrCodeOf(citizenToken);

        mvc.perform(verify(qr))
                .andExpect(jsonPath("$.outcome").value("EXPIRED"))
                .andExpect(jsonPath("$.validUntil").value(nullValue()));
        mvc.perform(postDiscount(shopToken).contentType(MediaType.APPLICATION_JSON)
                        .content(discountJson(qr, "FOOD_AND_DINING", "500.00")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void alteredOrForeignCodesAreNotGenuine() throws Exception {
        String citizenToken = signUpAndLogin();
        approve(submitWith(citizenToken, seniorJson(randomGovId())));
        String[] parts = qrCodeOf(citizenToken).split("\\.");
        String badSignature = parts[0] + "." + parts[1] + "." + (parts[2].startsWith("A") ? "B" : "A")
                + parts[2].substring(1);
        String otherCard = parts[0] + "." + pointAtAnotherCard(parts[1]) + "." + parts[2];

        for (String fake : new String[] {badSignature, otherCard, "not-a-civiccare-code"}) {
            mvc.perform(verify(fake))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.outcome").value("NOT_GENUINE"))
                    .andExpect(jsonPath("$.recordType").value(nullValue()));
            mvc.perform(postDiscount(shopToken).contentType(MediaType.APPLICATION_JSON)
                            .content(discountJson(fake, "OTHER", "100.00")))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(withToken(get("/api/v1/discounts/summary"), shopToken))
                .andExpect(jsonPath("$.totalTransactions").value(0));
    }

    @Test
    void retryOfAScannedDiscountIsLoggedOnce() throws Exception {
        String citizenToken = signUpAndLogin();
        approve(submitWith(citizenToken, seniorJson(randomGovId())));
        String json = discountJson(qrCodeOf(citizenToken), "TRANSPORT", "80.00");
        String key = UUID.randomUUID().toString();

        mvc.perform(postDiscount(shopToken, key).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated());
        mvc.perform(postDiscount(shopToken, key).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"));
        mvc.perform(withToken(get("/api/v1/discounts/summary"), shopToken))
                .andExpect(jsonPath("$.totalTransactions").value(1));
    }

    @Test
    void exactlyOneOfQrCodeOrCardNumberIsAccepted() throws Exception {
        String citizenToken = signUpAndLogin();
        String cardNumber = approve(submitWith(citizenToken, seniorJson(randomGovId())));
        String qr = qrCodeOf(citizenToken);

        mvc.perform(withToken(post("/api/v1/id-verifications"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardNumber\":\"%s\",\"qrToken\":\"%s\"}".formatted(cardNumber, qr)))
                .andExpect(status().isBadRequest());
        mvc.perform(withToken(post("/api/v1/id-verifications"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        // Typing the card number still works as a fallback, with the same answer
        mvc.perform(withToken(post("/api/v1/id-verifications"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardNumber\":\"%s\"}".formatted(cardNumber)))
                .andExpect(jsonPath("$.outcome").value("VALID"));
    }

    // ---- helpers -----------------------------------------------------------------------------

    private String qrCodeOf(String citizenToken) throws Exception {
        String body = mvc.perform(withToken(get("/api/v1/me/id-cards"), citizenToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$[0].qrToken");
    }

    private MockHttpServletRequestBuilder verify(String qr) {
        return withToken(post("/api/v1/id-verifications"), shopToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"qrToken\":\"%s\"}".formatted(qr));
    }

    /** The same payload, re-encoded to name a different (random) card id; the signature no longer matches. */
    private static String pointAtAnotherCard(String payloadPart) {
        String json = new String(Base64.getUrlDecoder().decode(payloadPart), StandardCharsets.UTF_8);
        String changed = json.replaceFirst("\"sub\":\"[0-9a-f-]{36}\"", "\"sub\":\"" + UUID.randomUUID() + "\"");
        return Base64.getUrlEncoder().withoutPadding().encodeToString(changed.getBytes(StandardCharsets.UTF_8));
    }

    private static MockHttpServletRequestBuilder postDiscount(String token) {
        return postDiscount(token, UUID.randomUUID().toString());
    }

    private static MockHttpServletRequestBuilder postDiscount(String token, String idempotencyKey) {
        return withToken(post("/api/v1/discounts"), token).header("Idempotency-Key", idempotencyKey);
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

    private static String discountJson(String qrToken, String category, String amount) {
        return "{\"qrToken\":\"%s\",\"category\":\"%s\",\"purchaseAmount\":%s}".formatted(qrToken, category, amount);
    }

    private static String seniorJson(String govId) {
        return """
                {"recordType":"SC","fullName":"Test Sample Person","birthDate":"1950-06-01",
                 "address":"1 Test St, Quezon City","contactNumber":"09170000000",
                 "govIdNumber":"%s","lguCode":"QC-OSCA"}
                """.formatted(govId);
    }

    private static String pwdJson(String govId) {
        return """
                {"recordType":"PWD","disabilityClassification":"VISUAL","fullName":"Test Sample Person",
                 "birthDate":"1950-06-01","address":"1 Test St, Quezon City","govIdNumber":"%s","lguCode":"QC-OSCA"}
                """.formatted(govId);
    }

    private static String randomGovId() {
        return "TEST-%012d".formatted(ThreadLocalRandom.current().nextLong(1_000_000_000_000L));
    }
}
