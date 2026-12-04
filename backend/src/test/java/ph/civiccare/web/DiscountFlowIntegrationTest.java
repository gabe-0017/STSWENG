package ph.civiccare.web;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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

/** Establishment flow: check an ID (minimal disclosure), log a discount, see it in the history. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class DiscountFlowIntegrationTest {

    private static final String PASSWORD = "Test-password-1";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private AuthService authService;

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
    void verifyThenLogDiscountThenSeeHistory() throws Exception {
        String cardNumber = approvedCard(seniorJson("1950-06-01", randomGovId()));

        // Card numbers are accepted in any case with stray spaces; only minimal details come back
        mvc.perform(withToken(post("/api/v1/id-verifications"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardNumber\":\" %s \"}".formatted(cardNumber.toLowerCase())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("VALID"))
                .andExpect(jsonPath("$.recordType").value("SC"))
                .andExpect(jsonPath("$.seniorAgeConfirmed").value(true))
                .andExpect(jsonPath("$.fullName").doesNotExist())
                .andExpect(jsonPath("$.birthDate").doesNotExist())
                .andExpect(jsonPath("$.address").doesNotExist());

        mvc.perform(postDiscount(shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(discountJson(cardNumber, "MEDICINE", "1250.50")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.recordType").value("SC"))
                .andExpect(jsonPath("$.category").value("MEDICINE"))
                .andExpect(jsonPath("$.purchaseAmount").value(1250.50))
                .andExpect(jsonPath("$.discountAmount").value(250.10));

        mvc.perform(withToken(get("/api/v1/discounts"), shopToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.totalElements").value(1));

        mvc.perform(withToken(get("/api/v1/discounts/summary"), shopToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalTransactions").value(1))
                .andExpect(jsonPath("$.transactionsToday").value(1))
                .andExpect(jsonPath("$.totalDiscountGiven").value(250.10));
    }

    @Test
    void pwdCheckHidesDisabilityAndAge() throws Exception {
        String cardNumber = approvedCard(pwdJson("1995-04-01", randomGovId(), "VISUAL"));

        mvc.perform(withToken(post("/api/v1/id-verifications"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardNumber\":\"%s\"}".formatted(cardNumber)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("VALID"))
                .andExpect(jsonPath("$.recordType").value("PWD"))
                .andExpect(jsonPath("$.seniorAgeConfirmed").value(nullValue()))
                .andExpect(jsonPath("$.disabilityClassification").doesNotExist());
    }

    @Test
    void unknownIdIsNotFoundAndGetsNoDiscount() throws Exception {
        mvc.perform(withToken(post("/api/v1/id-verifications"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardNumber\":\"SC-0000-00000000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("NOT_FOUND"))
                .andExpect(jsonPath("$.recordType").value(nullValue()));

        mvc.perform(postDiscount(shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(discountJson("SC-0000-00000000", "FOOD_AND_DINING", "500.00")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Not eligible"));
    }

    @Test
    void revokedIdIsNotActiveAndGetsNoDiscount() throws Exception {
        String registrationId = submit(seniorJson("1950-06-01", randomGovId()));
        String cardNumber = approve(registrationId);
        mvc.perform(withToken(post("/api/v1/registrations/" + registrationId + "/revoke"), lguToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Issued in error\"}"))
                .andExpect(status().isOk());

        mvc.perform(withToken(post("/api/v1/id-verifications"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardNumber\":\"%s\"}".formatted(cardNumber)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("NOT_ACTIVE"))
                .andExpect(jsonPath("$.recordType").value(nullValue()));

        mvc.perform(postDiscount(shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(discountJson(cardNumber, "GROCERIES", "300.00")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void invalidAmountsAreRejected() throws Exception {
        String cardNumber = approvedCard(seniorJson("1950-06-01", randomGovId()));

        for (String amount : new String[] {"0", "-5.00", "10.123"}) {
            mvc.perform(postDiscount(shopToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(discountJson(cardNumber, "OTHER", amount)))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void onlyEstablishmentsCanUseTheseEndpoints() throws Exception {
        String citizenToken = signUpAndLogin();
        mvc.perform(withToken(post("/api/v1/id-verifications"), citizenToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardNumber\":\"SC-0000-00000000\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(withToken(get("/api/v1/discounts/summary"), lguToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/discounts")).andExpect(status().isUnauthorized());
    }

    @Test
    void historyIsPerEstablishment() throws Exception {
        String cardNumber = approvedCard(seniorJson("1950-06-01", randomGovId()));
        mvc.perform(postDiscount(shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(discountJson(cardNumber, "TRANSPORT", "100.00")))
                .andExpect(status().isCreated());

        String otherEmail = "shop-" + UUID.randomUUID() + "@civiccare.test";
        authService.createAccount(otherEmail, PASSWORD, "Other Shop", Role.ESTABLISHMENT);
        mvc.perform(withToken(get("/api/v1/discounts"), login(otherEmail)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)));
    }

    @Test
    void citizenSeesDiscountsOnTheirOwnIdWithShopName() throws Exception {
        String citizenToken = signUpAndLogin();
        String registrationId = submitWith(citizenToken, seniorJson("1950-06-01", randomGovId()));
        String cardNumber = approve(registrationId);

        mvc.perform(postDiscount(shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(discountJson(cardNumber, "MEDICINE", "1000.00")))
                .andExpect(status().isCreated());

        mvc.perform(withToken(get("/api/v1/me/discounts"), citizenToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].establishmentName").value("Test Botika"))
                .andExpect(jsonPath("$.content[0].discountAmount").value(200.00))
                .andExpect(jsonPath("$.content[0].category").value("MEDICINE"));

        mvc.perform(withToken(get("/api/v1/me/discounts/summary"), citizenToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSaved").value(200.00));

        // Another citizen sees nothing, and shops cannot use the citizen endpoints
        mvc.perform(withToken(get("/api/v1/me/discounts"), signUpAndLogin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)));
        mvc.perform(withToken(get("/api/v1/me/discounts"), shopToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void retryWithSameKeyLogsTheDiscountOnce() throws Exception {
        String cardNumber = approvedCard(seniorJson("1950-06-01", randomGovId()));
        String key = UUID.randomUUID().toString();
        String json = discountJson(cardNumber, "MEDICINE", "500.00");

        String first = mvc.perform(postDiscount(shopToken, key).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andReturn().getResponse().getContentAsString();
        // Same key again, as after a network retry or a double tap: same answer, nothing new recorded
        mvc.perform(postDiscount(shopToken, key).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.id").value(JsonPath.<String>read(first, "$.id")))
                .andExpect(jsonPath("$.discountAmount").value(100.00));

        mvc.perform(withToken(get("/api/v1/discounts/summary"), shopToken))
                .andExpect(jsonPath("$.totalTransactions").value(1))
                .andExpect(jsonPath("$.totalDiscountGiven").value(100.00));
    }

    @Test
    void sameKeyForADifferentDiscountIsRefused() throws Exception {
        String cardNumber = approvedCard(seniorJson("1950-06-01", randomGovId()));
        String key = UUID.randomUUID().toString();
        mvc.perform(postDiscount(shopToken, key).contentType(MediaType.APPLICATION_JSON)
                        .content(discountJson(cardNumber, "MEDICINE", "500.00")))
                .andExpect(status().isCreated());

        mvc.perform(postDiscount(shopToken, key).contentType(MediaType.APPLICATION_JSON)
                        .content(discountJson(cardNumber, "MEDICINE", "750.00")))
                .andExpect(status().isConflict());

        mvc.perform(withToken(get("/api/v1/discounts/summary"), shopToken))
                .andExpect(jsonPath("$.totalTransactions").value(1));
    }

    @Test
    void keysAreScopedPerEstablishmentAndANewKeyLogsAgain() throws Exception {
        String cardNumber = approvedCard(seniorJson("1950-06-01", randomGovId()));
        String key = UUID.randomUUID().toString();
        String json = discountJson(cardNumber, "GROCERIES", "200.00");
        mvc.perform(postDiscount(shopToken, key).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated());

        // Another shop may happen to use the same key: it is a separate discount
        String otherEmail = "shop-" + UUID.randomUUID() + "@civiccare.test";
        authService.createAccount(otherEmail, PASSWORD, "Other Shop", Role.ESTABLISHMENT);
        mvc.perform(postDiscount(login(otherEmail), key).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"));

        // A genuinely new purchase of the same amount gets a new key and is recorded
        mvc.perform(postDiscount(shopToken).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated());
        mvc.perform(withToken(get("/api/v1/discounts/summary"), shopToken))
                .andExpect(jsonPath("$.totalTransactions").value(2));
    }

    @Test
    void missingOrMalformedKeyIsRejected() throws Exception {
        String cardNumber = approvedCard(seniorJson("1950-06-01", randomGovId()));
        String json = discountJson(cardNumber, "OTHER", "100.00");

        mvc.perform(withToken(post("/api/v1/discounts"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest());
        mvc.perform(postDiscount(shopToken, "not a valid key!").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest());

        mvc.perform(withToken(get("/api/v1/discounts/summary"), shopToken))
                .andExpect(jsonPath("$.totalTransactions").value(0));
    }

    @Test
    void replayStillAnswersAfterTheIdIsRevoked() throws Exception {
        String registrationId = submit(seniorJson("1950-06-01", randomGovId()));
        String cardNumber = approve(registrationId);
        String key = UUID.randomUUID().toString();
        String json = discountJson(cardNumber, "TRANSPORT", "80.00");
        mvc.perform(postDiscount(shopToken, key).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated());

        mvc.perform(withToken(post("/api/v1/registrations/" + registrationId + "/revoke"), lguToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Issued in error\"}"))
                .andExpect(status().isOk());

        // The retry refers to the discount given before the revocation, so it is answered, not refused
        mvc.perform(postDiscount(shopToken, key).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"));
    }

    // ---- helpers -----------------------------------------------------------------------------

    /** POST /discounts with a fresh Idempotency-Key, as the frontend sends for each new discount. */
    private static MockHttpServletRequestBuilder postDiscount(String token) {
        return postDiscount(token, UUID.randomUUID().toString());
    }

    private static MockHttpServletRequestBuilder postDiscount(String token, String idempotencyKey) {
        return withToken(post("/api/v1/discounts"), token).header("Idempotency-Key", idempotencyKey);
    }

    private String approvedCard(String registrationJson) throws Exception {
        return approve(submit(registrationJson));
    }

    private String submit(String registrationJson) throws Exception {
        return submitWith(signUpAndLogin(), registrationJson);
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

    private static String discountJson(String cardNumber, String category, String amount) {
        return "{\"cardNumber\":\"%s\",\"category\":\"%s\",\"purchaseAmount\":%s}".formatted(cardNumber, category, amount);
    }

    private static String seniorJson(String birthDate, String govId) {
        return """
                {"recordType":"SC","fullName":"Test Sample Person","birthDate":"%s",
                 "address":"1 Test St, Quezon City","contactNumber":"09170000000",
                 "govIdNumber":"%s","lguCode":"QC-OSCA"}
                """.formatted(birthDate, govId);
    }

    private static String pwdJson(String birthDate, String govId, String classification) {
        return """
                {"recordType":"PWD","disabilityClassification":"%s","fullName":"Test Sample Person",
                 "birthDate":"%s","address":"1 Test St, Quezon City","govIdNumber":"%s","lguCode":"QC-OSCA"}
                """.formatted(classification, birthDate, govId);
    }

    /** Synthetic ID number, unique per test so tests do not collide in the shared database. */
    private static String randomGovId() {
        return "TEST-%012d".formatted(ThreadLocalRandom.current().nextLong(1_000_000_000_000L));
    }
}
