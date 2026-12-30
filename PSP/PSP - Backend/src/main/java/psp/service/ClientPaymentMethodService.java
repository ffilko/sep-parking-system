package psp.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import psp.common.ApiException;
import psp.dto.ClientPaymentMethodDto;
import psp.dto.SubscribeRequest;
import psp.model.Client;
import psp.model.ClientPaymentMethod;
import psp.model.PaymentMethod;
import psp.repository.ClientPaymentMethodRepository;
import psp.repository.ClientRepository;
import psp.repository.PaymentMethodRepository;
import psp.security.CryptoService;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ClientPaymentMethodService {

	private final ClientRepository clientRepository;
	private final ClientPaymentMethodRepository cpmRepository;
	private final PaymentMethodRepository paymentMethodRepository;
	private final CryptoService crypto;
	private final AuditService audit;
	private final Map<String, PaymentMethodHandler> handlers;

	public ClientPaymentMethodService(ClientRepository clientRepository,
	                                  ClientPaymentMethodRepository cpmRepository,
	                                  PaymentMethodRepository paymentMethodRepository,
	                                  CryptoService crypto, AuditService audit,
	                                  List<PaymentMethodHandler> handlers) {
		this.clientRepository = clientRepository;
		this.cpmRepository = cpmRepository;
		this.paymentMethodRepository = paymentMethodRepository;
		this.crypto = crypto;
		this.audit = audit;
		this.handlers = handlers.stream().collect(Collectors.toMap(PaymentMethodHandler::code, Function.identity()));
	}

	@Transactional(readOnly = true)
	public List<ClientPaymentMethodDto> list(UUID clientId) {
		Map<String, ClientPaymentMethod> mine = cpmRepository.findByClientId(clientId).stream()
				.collect(Collectors.toMap(c -> c.getPaymentMethod().getCode(), c -> c));

		return paymentMethodRepository.findAll().stream()
				.filter(PaymentMethod::isActive)
				.map(pm -> {
					ClientPaymentMethod cpm = mine.get(pm.getCode());
					return new ClientPaymentMethodDto(pm.getCode(), pm.getName(),
							cpm != null, cpm != null && cpm.isActive(),
							cpm != null && cpm.getConfigEncrypted() != null);
				})
				.toList();
	}

	@Transactional
	public ClientPaymentMethodDto subscribe(UUID clientId, SubscribeRequest req) {
		Client client = lockClient(clientId);

		PaymentMethod pm = paymentMethodRepository.findByCode(req.code())
				.filter(PaymentMethod::isActive)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Payment method doesn't exist or is unavailable"));

		if (cpmRepository.findByClientIdAndPaymentMethodCode(clientId, pm.getCode()).isPresent()) {
			throw new ApiException(HttpStatus.CONFLICT, "You are already subscribed to this payment method");
		}

		String config = req.config() == null || req.config().isBlank() ? null : crypto.encrypt(req.config());
		cpmRepository.save(new ClientPaymentMethod(client, pm, config));

		audit.logByCurrentUser("PAYMENT_METHOD_SUBSCRIBED", pm.getCode(), client.getMerchantId());
		return new ClientPaymentMethodDto(pm.getCode(), pm.getName(), true, true, config != null);
	}

	@Transactional
	public ClientPaymentMethodDto setActive(UUID clientId, String code, boolean active) {
		Client client = lockClient(clientId);

		ClientPaymentMethod cpm = cpmRepository.findByClientIdAndPaymentMethodCode(clientId, code)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "You aren't subscribed to this payment method"));

		if (!active && cpm.isActive() && cpmRepository.countByClientIdAndActiveTrue(clientId) <= 1) {
			throw new ApiException(HttpStatus.CONFLICT, "At least one payment method must remain active");
		}
		if (active && !cpm.getPaymentMethod().isActive()) {
			throw new ApiException(HttpStatus.CONFLICT, "Payment method is currently unvailable");
		}

		cpm.setActive(active);
		cpmRepository.save(cpm);

		audit.logByCurrentUser(active ? "PAYMENT_METHOD_ACTIVATED" : "PAYMENT_METHOD_DEACTIVATED",
				code, client.getMerchantId());
		return new ClientPaymentMethodDto(code, cpm.getPaymentMethod().getName(), true, active,
				cpm.getConfigEncrypted() != null);
	}

	public void validateConfig(String code, String config) {
		PaymentMethodHandler handler = handlers.get(code);
		if (handler != null) {
			handler.validateConfig(config);
		}
	}

	@Transactional
	public ClientPaymentMethodDto updateConfig(UUID clientId, String code, String config) {
		Client client = lockClient(clientId);
		ClientPaymentMethod cpm = cpmRepository.findByClientIdAndPaymentMethodCode(clientId, code)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "You are not subscribed to this payment method"));
		cpm.setConfigEncrypted(crypto.encrypt(config));
		cpmRepository.save(cpm);
		audit.logByCurrentUser("PAYMENT_METHOD_CONFIG_UPDATED", code, client.getMerchantId());
		return new ClientPaymentMethodDto(code, cpm.getPaymentMethod().getName(), true, cpm.isActive(), true);
	}

	private Client lockClient(UUID clientId) {
		return clientRepository.findByIdForUpdate(clientId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Client doesn't exist"));
	}
}
