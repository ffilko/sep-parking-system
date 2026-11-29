package psp.controller;

import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import psp.dto.ChangePasswordRequest;
import psp.dto.LoginRequest;
import psp.dto.LoginResponse;
import psp.dto.MfaCodeRequest;
import psp.service.AuthService;
import psp.service.MfaService;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

	private final AuthService authService;
	private final MfaService mfaService;

	public AuthController(AuthService authService, MfaService mfaService) {
		this.authService = authService;
		this.mfaService = mfaService;
	}

	@PostMapping("/login")
	public LoginResponse login(@Valid @RequestBody LoginRequest req) {
		return authService.login(req);
	}

	@PostMapping("/change-password")
	public LoginResponse changePassword(Authentication auth, @Valid @RequestBody ChangePasswordRequest req) {
		return authService.changePassword(auth.getName(), req);
	}

	@PostMapping("/mfa/setup")
	public MfaService.MfaSetupResponse mfaSetup(Authentication auth) {
		return mfaService.setup(auth.getName());
	}

	@PostMapping("/mfa/enable")
	public LoginResponse mfaEnable(Authentication auth, @Valid @RequestBody MfaCodeRequest req) {
		return mfaService.enable(auth.getName(), req.code());
	}
}
