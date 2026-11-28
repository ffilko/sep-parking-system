package psp.service;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import psp.model.AuditLog;
import psp.repository.AuditLogRepository;

@Service
public class AuditService {

	private final AuditLogRepository repository;

	public AuditService(AuditLogRepository repository) { this.repository = repository; }

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void log(String actor, String action, String target, boolean success, String details) {
		write(actor, action, target, success, details);
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void logByCurrentUser(String action, String target, String details) {
		var auth = SecurityContextHolder.getContext().getAuthentication();
		write(auth != null ? auth.getName() : "anonymous", action, target, true, details);
	}

	private void write(String actor, String action, String target, boolean success, String details) {
		repository.save(new AuditLog(actor, action, target, currentIp(), success, details));
	}

	private String currentIp() {
		if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes sra) {
			return sra.getRequest().getRemoteAddr();
		}
		return null;
	}
}
