package ph.civiccare.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import ph.civiccare.TestcontainersConfiguration;
import ph.civiccare.application.auth.ResetLinkSender;

/** Forgot password: request a link, use it once, then log in with the new password. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class PasswordResetIntegrationTest {

    private static final String OLD_PASSWORD = "Old-password-1";
    private static final String NEW_PASSWORD = "New-password-1";

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private ResetLinkSender sender;

    @Test
    void resetLinkChangesThePasswordOnceOnly() throws Exception {
        String email = signUp();

        mvc.perform(forgot(email)).andExpect(status().isAccepted());
        String token = capturedToken(email);

        mvc.perform(reset(token, NEW_PASSWORD)).andExpect(status().isOk());
        login(email, NEW_PASSWORD).andExpect(status().isOk());
        login(email, OLD_PASSWORD).andExpect(status().isUnauthorized());

        // The link only works once
        mvc.perform(reset(token, "Another-password-1")).andExpect(status().isBadRequest());
        login(email, NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void unknownEmailLooksTheSameAndSendsNothing() throws Exception {
        String email = "nobody-" + UUID.randomUUID() + "@civiccare.test";

        mvc.perform(forgot(email)).andExpect(status().isAccepted());

        verify(sender, never()).send(eq(email), any(), any());
    }

    @Test
    void secondRequestWithinAMinuteSendsNoSecondEmail() throws Exception {
        String email = signUp();

        mvc.perform(forgot(email)).andExpect(status().isAccepted());
        mvc.perform(forgot(email)).andExpect(status().isAccepted());

        verify(sender, times(1)).send(eq(email), any(), any());
    }

    @Test
    void badTokensAndWeakPasswordsAreRejected() throws Exception {
        String email = signUp();
        mvc.perform(forgot(email)).andExpect(status().isAccepted());
        String token = capturedToken(email);

        mvc.perform(reset("not-a-real-token", NEW_PASSWORD)).andExpect(status().isBadRequest());
        mvc.perform(reset(token, "short")).andExpect(status().isBadRequest());
        // The failed attempts did not use up the real link
        mvc.perform(reset(token, NEW_PASSWORD)).andExpect(status().isOk());
    }

    // ---- helpers -----------------------------------------------------------------------------

    private String signUp() throws Exception {
        String email = "reset-" + UUID.randomUUID() + "@civiccare.test";
        mvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\",\"fullName\":\"Test Sample\"}"
                                .formatted(email, OLD_PASSWORD)))
                .andExpect(status().isCreated());
        return email;
    }

    private String capturedToken(String email) {
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(sender).send(eq(email), any(), link.capture());
        String value = link.getValue();
        return value.substring(value.indexOf("token=") + "token=".length());
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder forgot(String email) {
        return post("/api/v1/auth/forgot-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\"}".formatted(email));
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder reset(
            String token, String newPassword) {
        return post("/api/v1/auth/reset-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"%s\",\"newPassword\":\"%s\"}".formatted(token, newPassword));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }
}
