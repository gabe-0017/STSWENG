package ph.civiccare.web.auth;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ph.civiccare.application.auth.AccessRequestService;
import ph.civiccare.application.auth.AuthService;
import ph.civiccare.application.auth.PasswordResetService;
import ph.civiccare.web.auth.AuthDtos.AccessRequestSubmit;
import ph.civiccare.web.auth.AuthDtos.AccountResponse;
import ph.civiccare.web.auth.AuthDtos.ForgotPasswordRequest;
import ph.civiccare.web.auth.AuthDtos.LoginRequest;
import ph.civiccare.web.auth.AuthDtos.MessageResponse;
import ph.civiccare.web.auth.AuthDtos.ResetPasswordRequest;
import ph.civiccare.web.auth.AuthDtos.SignupRequest;
import ph.civiccare.web.auth.AuthDtos.TokenResponse;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final PasswordResetService passwordReset;
    private final AccessRequestService accessRequests;

    public AuthController(AuthService authService, PasswordResetService passwordReset,
                          AccessRequestService accessRequests) {
        this.authService = authService;
        this.passwordReset = passwordReset;
        this.accessRequests = accessRequests;
    }

    @PostMapping("/login")
    TokenResponse login(@Valid @RequestBody LoginRequest request) {
        return TokenResponse.from(authService.login(request.email(), request.password()));
    }

    /** Citizen self sign-up (senior citizen and/or PWD). Log in afterwards to get a token. */
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    AccountResponse signup(@Valid @RequestBody SignupRequest request) {
        return AccountResponse.from(
                authService.signUpCitizen(request.email(), request.password(), request.fullName()));
    }

    /** Always answers 202, whether or not the email has an account. */
    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    MessageResponse forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        passwordReset.requestReset(request.email());
        return new MessageResponse("If an account exists for that email, a reset link has been sent.");
    }

    @PostMapping("/reset-password")
    MessageResponse resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        passwordReset.resetPassword(request.token(), request.newPassword());
        return new MessageResponse("Your password has been changed. You can log in now.");
    }

    /** LGU staff and establishments ask for an account; a government admin approves it. */
    @PostMapping("/access-request")
    @ResponseStatus(HttpStatus.CREATED)
    MessageResponse requestAccess(@Valid @RequestBody AccessRequestSubmit request) {
        accessRequests.submit(request.email(), request.password(), request.fullName(), request.role(),
                request.details());
        return new MessageResponse("Request received. A government admin will review it. "
                + "You can log in once it is approved.");
    }
}
