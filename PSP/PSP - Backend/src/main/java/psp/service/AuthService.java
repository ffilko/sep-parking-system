package psp.service;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import psp.auth.JwtService;
import psp.common.ApiException;
import psp.dto.ChangePasswordRequest;
import psp.dto.LoginRequest;
import psp.dto.LoginResponse;
import psp.model.Client;
import psp.model.Role;
import psp.model.User;
import psp.repository.ClientRepository;
import psp.repository.UserRepository;

import java.time.Duration;
import java.time.Instant;

@Service
public class AuthService {

	private static final int MAX_FAILED_ATTEMPTS = 5;
	private static final Duration LOCK_DURATION = Duration.ofMinutes(15);
	private static final String BAD_CREDENTIALS = "Wrong username or password";

	private final UserRepository userRepository;
	private final ClientRepository clientRepository;
	private final PasswordEncoder passwordEncoder;
	private final JwtService jwtService;
	//private final MfaService mfaService;
	private final AuditService audit;

	public AuthService(UserRepository userRepository, ClientRepository clientRepository,
	                   PasswordEncoder passwordEncoder, JwtService jwtService,
	                   /*MfaService mfaService,*/ AuditService audit) {
		this.userRepository = userRepository;
		this.clientRepository = clientRepository;
		this.passwordEncoder = passwordEncoder;
		this.jwtService = jwtService;
		//this.mfaService = mfaService;
		this.audit = audit;
	}

	@Transactional(noRollbackFor = ApiException.class)
	public LoginResponse login(LoginRequest req) {
		User user = userRepository.findByUsername(req.username()).orElse(null);
		if (user == null) {
			audit.log(req.username(), "LOGIN_FAILED", null, false, "unknown user");
			throw new ApiException(HttpStatus.UNAUTHORIZED, BAD_CREDENTIALS);
		}

		if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(Instant.now())) {
			audit.log(user.getUsername(), "LOGIN_BLOCKED", user.getUsername(), false, "account is locked");
			throw new ApiException(HttpStatus.LOCKED, "Account is temporary locked");
		}

		if (!passwordEncoder.matches(req.password(), user.getPasswordHash())) {
			registerFailure(user);
			audit.log(user.getUsername(), "LOGIN_FAILED", user.getUsername(), false, "wrong password");
			throw new ApiException(HttpStatus.UNAUTHORIZED, BAD_CREDENTIALS);
		}

		/*if (user.isMfaEnabled()) {
			if (req.totpCode() == null || req.totpCode().isBlank()) {
				throw new ApiException(HttpStatus.UNAUTHORIZED, "MFA_REQUIRED");
			}
			if (!mfaService.verify(user, req.totpCode())) {
				registerFailure(user);
				audit.log(user.getUsername(), "LOGIN_FAILED", user.getUsername(), false, "wrong MFA code");
				throw new ApiException(HttpStatus.UNAUTHORIZED, "Wrong MFA code");
			}
		}
	*/
		if (user.getRole() == Role.CLIENT) {
			boolean active = clientRepository.findByUser_Id(user.getId()).map(Client::isActive).orElse(false);
			if (!active) {
				audit.log(user.getUsername(), "LOGIN_BLOCKED", user.getUsername(), false, "account unactive");
				throw new ApiException(HttpStatus.FORBIDDEN, "Account is unactive");
			}
		}

		user.setFailedLoginAttempts(0);
		user.setLockedUntil(null);
		userRepository.save(user);
		audit.log(user.getUsername(), "LOGIN_SUCCESS", user.getUsername(), true, null);
		return response(user);
	}

	@Transactional
	public LoginResponse changePassword(String username, ChangePasswordRequest req) {
		User user = userRepository.findByUsername(username)
				.orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Unknown user"));

		if (!passwordEncoder.matches(req.currentPassword(), user.getPasswordHash())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Wrong password");
		}
		if (passwordEncoder.matches(req.newPassword(), user.getPasswordHash())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "New password must be different from the previous on");
		}

		user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
		user.setMustChangePassword(false);
		userRepository.save(user);
		audit.log(username, "PASSWORD_CHANGED", username, true, null);
		return response(user);
	}

	private void registerFailure(User user) {
		int attempts = user.getFailedLoginAttempts() + 1;
		if (attempts >= MAX_FAILED_ATTEMPTS) {
			user.setLockedUntil(Instant.now().plus(LOCK_DURATION));
			user.setFailedLoginAttempts(0);
			audit.log(user.getUsername(), "ACCOUNT_LOCKED", user.getUsername(), false, null);
		} else {
			user.setFailedLoginAttempts(attempts);
		}
		userRepository.save(user);
	}

	private LoginResponse response(User user) {
		return new LoginResponse(jwtService.generate(user), user.isMustChangePassword(), jwtService.mfaSetupPending(user));
	}
}