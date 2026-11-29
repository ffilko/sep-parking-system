package psp.controller;

import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import psp.repository.AuditLogRepository;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/admin/audit-logs")
public class AuditController {

	private final AuditLogRepository repository;

	public AuditController(AuditLogRepository repository) { this.repository = repository; }

	public record AuditLogDto(Instant timestamp, String actor, String action, String target,
	                          String ipAddress, boolean success, String details) {}

	@GetMapping
	public List<AuditLogDto> list(@RequestParam(defaultValue = "0") int page,
	                              @RequestParam(defaultValue = "50") int size) {
		return repository.findAllByOrderByTimestampDesc(PageRequest.of(page, Math.min(size, 200)))
				.map(a -> new AuditLogDto(a.getTimestamp(), a.getActor(), a.getAction(), a.getTarget(),
						a.getIpAddress(), a.isSuccess(), a.getDetails()))
				.getContent();
	}
}
