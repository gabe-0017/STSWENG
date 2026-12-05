package ph.civiccare.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import ph.civiccare.application.identity.QrTokenService;
import ph.civiccare.config.CivicCareProperties;
import ph.civiccare.domain.account.Role;
import ph.civiccare.domain.account.UserAccount;
import ph.civiccare.domain.registration.BirthDate;
import ph.civiccare.domain.registration.Citizen;
import ph.civiccare.domain.registration.IdCard;
import ph.civiccare.domain.registration.IdCardTokens;
import ph.civiccare.domain.registration.IdHmac;
import ph.civiccare.domain.registration.PersonalDetails;
import ph.civiccare.domain.registration.RecordType;
import ph.civiccare.domain.registration.Registration;

/** The signed code in each ID card's QR: what it contains, how long it lasts, and that it cannot be forged. */
class QrTokenServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-10T02:00:00Z");
    private static final LocalDate VALID_UNTIL = LocalDate.of(2031, 11, 10);
    private static final String KEY = "k".repeat(32);

    private final QrTokenService service = withKey(KEY);
    private final IdCard card = approvedCard();

    @Test
    void codeReadsBackToTheSameCardAndValidity() {
        IdCardTokens.Claims claims = service.read(service.issue(card)).orElseThrow();

        assertThat(claims.cardId()).isEqualTo(card.id());
        assertThat(claims.validUntil()).isEqualTo(VALID_UNTIL);
    }

    @Test
    void codeLastsExactlyAsLongAsTheCard() throws Exception {
        SignedJWT jwt = SignedJWT.parse(service.issue(card));

        // Valid through the whole validUntil day in Philippine time (UTC+8), expiring at the next midnight there
        assertThat(jwt.getJWTClaimsSet().getExpirationTime().toInstant())
                .isEqualTo(Instant.parse("2031-11-10T16:00:00Z"));
    }

    @Test
    void sameCardAlwaysGetsTheSameCode() {
        assertThat(service.issue(card)).isEqualTo(service.issue(card));
    }

    @Test
    void codeHoldsNoPersonalDataOrCardNumber() {
        String payload = new String(Base64.getUrlDecoder().decode(service.issue(card).split("\\.")[1]),
                StandardCharsets.UTF_8);

        assertThat(payload).doesNotContain("Test Person", "1950", "1 Test St", card.cardNumber(), "a".repeat(64));
        assertThat(payload).contains(card.id().toString());
    }

    @Test
    void alteredCodeIsRejected() {
        String[] parts = service.issue(card).split("\\.");
        // A payload naming another card, with the original signature
        String otherCard = parts[0] + "." + reencode(parts[1], card.id(), UUID.randomUUID()) + "." + parts[2];
        // The original payload with a changed signature
        String badSignature = parts[0] + "." + parts[1] + "." + (parts[2].startsWith("A") ? "B" : "A")
                + parts[2].substring(1);

        assertThat(service.read(otherCard)).isEmpty();
        assertThat(service.read(badSignature)).isEmpty();
    }

    @Test
    void codeSignedWithAnotherKeyIsRejected() {
        String forged = withKey("x".repeat(32)).issue(card);

        assertThat(service.read(forged)).isEmpty();
    }

    @Test
    void tokenForAnotherPurposeIsRejectedEvenWithTheRightKey() throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(card.id().toString())
                .audience("something-else")
                .expirationTime(Date.from(NOW.plus(Duration.ofDays(1))))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(KEY.getBytes(StandardCharsets.UTF_8)));

        assertThat(service.read(jwt.serialize())).isEmpty();
    }

    @Test
    void unsignedAndMalformedCodesAreRejected() {
        String unsigned = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".getBytes())
                + "." + service.issue(card).split("\\.")[1] + ".";

        assertThat(service.read(unsigned)).isEmpty();
        assertThat(service.read("SC-2026-12345678")).isEmpty();
        assertThat(service.read("")).isEmpty();
        assertThat(service.read(null)).isEmpty();
        assertThat(service.read("a".repeat(5000))).isEmpty();
    }

    // ---- helpers -----------------------------------------------------------------------------

    private static String reencode(String payloadPart, UUID from, UUID to) {
        String json = new String(Base64.getUrlDecoder().decode(payloadPart), StandardCharsets.UTF_8);
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(json.replace(from.toString(), to.toString()).getBytes(StandardCharsets.UTF_8));
    }

    private static QrTokenService withKey(String key) {
        return new QrTokenService(new CivicCareProperties(
                new CivicCareProperties.Jwt("j".repeat(32), Duration.ofHours(1)),
                new CivicCareProperties.IdHmacSettings("h".repeat(32)),
                new CivicCareProperties.Cors(List.of("http://localhost")),
                new CivicCareProperties.IdCardSettings(5),
                new CivicCareProperties.DemoData(false, null),
                new CivicCareProperties.QrSettings(key)));
    }

    private static IdCard approvedCard() {
        UserAccount account = new UserAccount("qr@civiccare.test", "hash", "Test Person", Role.CITIZEN, NOW);
        PersonalDetails details = new PersonalDetails("Test Person", new BirthDate(LocalDate.of(1950, 1, 1)),
                "1 Test St", null);
        Citizen citizen = new Citizen(account, details, new IdHmac("a".repeat(64)), NOW);
        Registration registration = Registration.submit(citizen, RecordType.SC, null, "QC-OSCA", NOW);
        registration.approve(UUID.randomUUID(), NOW);
        return IdCard.issue(registration, "SC-2026-12345678", NOW, VALID_UNTIL);
    }
}
