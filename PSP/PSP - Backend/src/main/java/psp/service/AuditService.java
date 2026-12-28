package psp.service;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import psp.common.ApiException;
import psp.dto.AuditLogDto;
import psp.model.AuditLog;
import psp.model.Transaction;
import psp.model.TransactionStatus;
import psp.repository.AuditLogRepository;

import java.util.List;

@Service
public class AuditService {

	private final AuditLogRepository repository;

	public AuditService(AuditLogRepository repository) { this.repository = repository; }

	@Transactional(readOnly = true)
	public List<AuditLogDto> list(int page, int size) {
		if (page < 0 || size < 1) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid audit log pagination");
		}
		return repository.findAllByOrderByTimestampDesc(PageRequest.of(page, Math.min(size, 200)))
				.map(entry -> new AuditLogDto(entry.getTimestamp(), entry.getActor(), entry.getAction(),
						entry.getTarget(), entry.getIpAddress(), entry.isSuccess(), entry.getDetails()))
				.getContent();
	}

	// Joins the caller's transaction: a second connection per request can exhaust the pool and block everyone.
	// A caller that logs a refusal keeps the entry with noRollbackFor.
	@Transactional
	public void log(String actor, String action, String target, boolean success, String details) {
		write(actor, action, target, success, details);
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void logPaymentFinalized(Transaction payment) {
		TransactionStatus outcome = payment.getStatus();
		write(payment.getClient().getMerchantId(), "PAYMENT_FINALIZED", payment.getId().toString(),
				outcome == TransactionStatus.SUCCESS, payment.getPaymentMethod().getCode() + " · " + outcome.name());
	}

	@Transactional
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
