package psp.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {

	private final JwtService jwtService;

	public JwtAuthFilter(JwtService jwtService) {
		this.jwtService = jwtService;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
		String header = req.getHeader("Authorization");
		if (header != null && header.startsWith("Bearer ")) {
			try {
				Claims claims = jwtService.parse(header.substring(7));
				String uri = req.getRequestURI();

				boolean mustChange = Boolean.TRUE.equals(claims.get("pwdChange", Boolean.class));
				boolean mfaSetup = Boolean.TRUE.equals(claims.get("mfaSetup", Boolean.class));
				if (mustChange && !uri.equals("/api/auth/change-password")) {
					reject(res, "Change password is required");
					return;
				}
				if (!mustChange && mfaSetup && !uri.startsWith("/api/auth/mfa/")) {
					reject(res, "MFA is required");
					return;
				}

				var auth = new UsernamePasswordAuthenticationToken(
						claims.getSubject(), null,
						List.of(new SimpleGrantedAuthority("ROLE_" + claims.get("role", String.class))));
				SecurityContextHolder.getContext().setAuthentication(auth);
			} catch (JwtException | IllegalArgumentException e) {
			}
		}
		chain.doFilter(req, res);
	}

	private void reject(HttpServletResponse res, String message) throws IOException {
		res.setStatus(HttpServletResponse.SC_FORBIDDEN);
		res.setContentType("application/json;charset=UTF-8");
		res.getWriter().write("{\"error\":\"" + message + "\"}");
	}
}