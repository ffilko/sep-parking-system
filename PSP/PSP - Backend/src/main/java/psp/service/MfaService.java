package psp.service;

import dev.samstevens.totp.code.CodeVerifier;
import dev.samstevens.totp.code.DefaultCodeGenerator;
import dev.samstevens.totp.code.DefaultCodeVerifier;
import dev.samstevens.totp.code.HashingAlgorithm;
import dev.samstevens.totp.exceptions.QrGenerationException;
import dev.samstevens.totp.qr.QrData;
import dev.samstevens.totp.qr.QrGenerator;
import dev.samstevens.totp.qr.ZxingPngQrGenerator;
import dev.samstevens.totp.secret.DefaultSecretGenerator;
import dev.samstevens.totp.secret.SecretGenerator;
import dev.samstevens.totp.time.SystemTimeProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import psp.auth.JwtService;
import psp.common.ApiException;
import psp.dto.LoginResponse;
import psp.model.User;
import psp.repository.UserRepository;
import psp.security.CryptoService;

import static dev.samstevens.totp.util.Utils.getDataUriForImage;

@Service
public class MfaService {

	public record MfaSetupResponse(String secret, String otpauthUri, String qrCodeDataUri) {}

	private final UserRepository userRepository;
	private final CryptoService crypto;
	private final JwtService jwtService;
	private final AuditService audit;

	private final SecretGenerator secretGenerator = new DefaultSecretGenerator();
	private final CodeVerifier verifier = new DefaultCodeVerifier(new DefaultCodeGenerator(), new SystemTimeProvider());

	public MfaService(UserRepository userRepository, CryptoService crypto,
	                  JwtService jwtService, AuditService audit) {
		this.userRepository = userRepository;
		this.crypto = crypto;
		this.jwtService = jwtService;
		this.audit = audit;
	}

	@Transactional
	public MfaSetupResponse setup(String username) {
		User user = find(username);
		if (user.isMfaEnabled()) {
			throw new ApiException(HttpStatus.CONFLICT, "MFA is enabled");
		}
		String secret = secretGenerator.generate();
		user.setMfaSecretEncrypted(crypto.encrypt(secret));
		userRepository.save(user);

		QrData data = new QrData.Builder()
				.label(username).secret(secret).issuer("PSP")
				.algorithm(HashingAlgorithm.SHA1).digits(6).period(30).build();
		try {
			QrGenerator generator = new ZxingPngQrGenerator();
			String qr = getDataUriForImage(generator.generate(data), generator.getImageMimeType());
			return new MfaSetupResponse(secret, data.getUri(), qr);
		} catch (QrGenerationException e) {
			throw new IllegalStateException("Generating QR error", e);
		}
	}

	@Transactional(noRollbackFor = ApiException.class)
	public LoginResponse enable(String username, String code) {
		User user = find(username);
		if (user.isMfaEnabled()) {
			throw new ApiException(HttpStatus.CONFLICT, "MFA is already enabled");
		}
		if (!verify(user, code)) {
			audit.log(username, "MFA_ENABLE_FAILED", username, false, null);
			throw new ApiException(HttpStatus.BAD_REQUEST, "Wrong code");
		}
		user.setMfaEnabled(true);
		userRepository.save(user);
		audit.log(username, "MFA_ENABLED", username, true, null);
		return new LoginResponse(jwtService.generate(user), user.isMustChangePassword(), false);
	}

	public boolean verify(User user, String code) {
		if (user.getMfaSecretEncrypted() == null || code == null) return false;
		return verifier.isValidCode(crypto.decrypt(user.getMfaSecretEncrypted()), code);
	}

	private User find(String username) {
		return userRepository.findByUsername(username).orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Unknown user"));
	}
}