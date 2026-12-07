package psp.dto;

import java.time.Instant;

public record AuditLogDto(Instant timestamp, String actor, String action, String target,
                          String ipAddress, boolean success, String details) {}
