package psp.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import psp.model.User;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Date;

@Service
public class JwtService {

	private final SecretKey key;
	private final long expirationSeconds;
	private final boolean mfaRequired;

	public JwtService(@Value("${psp.auth.jwt-secret}") String secret,
	                  @Value("${psp.auth.jwt-expiration-seconds}") long expirationSeconds,
	                  @Value("${psp.auth.mfa-required:true}") boolean mfaRequired) {
		this.key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret));
		this.expirationSeconds = expirationSeconds;
		this.mfaRequired = mfaRequired;
	}

	public boolean mfaSetupPending(User user) {
		return mfaRequired && !user.isMfaEnabled();
	}

	public String generate(User user) {
		Instant now = Instant.now();
		return Jwts.builder()
				.subject(user.getUsername())
				.claim("role", user.getRole().name())
				.claim("pwdChange", user.isMustChangePassword())
				.claim("mfaSetup", mfaSetupPending(user))
				.issuedAt(Date.from(now))
				.expiration(Date.from(now.plusSeconds(expirationSeconds)))
				.signWith(key)
				.compact();
	}

	public Claims parse(String token) {
		return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
	}
}