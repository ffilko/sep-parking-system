package psp.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import psp.dto.AuditLogDto;
import psp.service.AuditService;

import java.util.List;

@RestController
@RequestMapping("/api/admin/audit-logs")
public class AuditController {

	private final AuditService audit;

	public AuditController(AuditService audit) { this.audit = audit; }

	@GetMapping
	public List<AuditLogDto> list(@RequestParam(defaultValue = "0") int page,
	                              @RequestParam(defaultValue = "50") int size) {
		return audit.list(page, size);
	}
}
