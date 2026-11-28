package psp.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import psp.common.ApiException;
import psp.dto.CreatePaymentMethodRequest;
import psp.dto.PaymentMethodDto;
import psp.model.PaymentMethod;
import psp.repository.PaymentMethodRepository;

import java.util.List;

@Service
public class PaymentMethodAdminService {

	private final PaymentMethodRepository repository;
	private final AuditService audit;

	public PaymentMethodAdminService(PaymentMethodRepository repository, AuditService audit) {
		this.repository = repository;
		this.audit = audit;
	}

	@Transactional(readOnly = true)
	public List<PaymentMethodDto> list() {
		return repository.findAll().stream().map(PaymentMethodDto::from).toList();
	}

	@Transactional
	public PaymentMethodDto create(CreatePaymentMethodRequest req) {
		if (repository.findByCode(req.code()).isPresent()) {
			throw new ApiException(HttpStatus.CONFLICT, "Payment method with this code already exists");
		}
		PaymentMethod saved = repository.save(new PaymentMethod(req.code(), req.name()));
		audit.logByCurrentUser("PAYMENT_METHOD_CREATED", req.code(), null);
		return PaymentMethodDto.from(saved);
	}

	@Transactional
	public PaymentMethodDto setActive(String code, boolean active) {
		PaymentMethod pm = repository.findByCode(code).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "This payment method doesn't exist"));
		pm.setActive(active);
		audit.logByCurrentUser(active ? "PAYMENT_METHOD_ENABLED" : "PAYMENT_METHOD_DISABLED", code, null);
		return PaymentMethodDto.from(repository.save(pm));
	}
}
