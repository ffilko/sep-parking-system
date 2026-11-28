package psp.service;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import psp.common.ApiException;
import psp.dto.ClientDto;
import psp.dto.CreateClientRequest;
import psp.dto.CreateClientResponse;
import psp.dto.RotatedCredentialsResponse;
import psp.model.Client;
import psp.model.Role;
import psp.model.User;
import psp.repository.ClientRepository;
import psp.repository.UserRepository;
import psp.security.CredentialGenerator;
import psp.security.CryptoService;

import java.util.List;
import java.util.UUID;

@Service
public class ClientAdminService {

	private final ClientRepository clientRepository;
	private final UserRepository userRepository;
	private final PasswordEncoder passwordEncoder;
	private final CredentialGenerator credentials;
	private final CryptoService crypto;
	private final AuditService audit;

	public ClientAdminService(ClientRepository clientRepository, UserRepository userRepository,
	                          PasswordEncoder passwordEncoder, CredentialGenerator credentials,
	                          CryptoService crypto, AuditService audit) {
		this.clientRepository = clientRepository;
		this.userRepository = userRepository;
		this.passwordEncoder = passwordEncoder;
		this.credentials = credentials;
		this.crypto = crypto;
		this.audit = audit;
	}

	@Transactional
	public CreateClientResponse create(CreateClientRequest req) {
		if (userRepository.findByUsername(req.username()).isPresent()) {
			throw new ApiException(HttpStatus.CONFLICT, "Username is already used");
		}

		String tempPassword = credentials.temporaryPassword();
		User user = userRepository.save(
				new User(req.username(), passwordEncoder.encode(tempPassword), Role.CLIENT));

		String merchantId = credentials.merchantId();
		String apiKey = credentials.apiKey();
		String callbackSecret = credentials.callbackSecret();

		Client client = new Client(req.name(), user, merchantId,
				credentials.hash(apiKey), crypto.encrypt(callbackSecret));
		client.setSuccessUrl(req.successUrl());
		client.setFailedUrl(req.failedUrl());
		client.setErrorUrl(req.errorUrl());
		client.setNotificationUrl(req.notificationUrl());
		clientRepository.save(client);

		audit.logByCurrentUser("CLIENT_CREATED", merchantId, null);
		return new CreateClientResponse(client.getId(), client.getName(), user.getUsername(),
				tempPassword, merchantId, apiKey, callbackSecret);
	}

	@Transactional(readOnly = true)
	public List<ClientDto> list() {
		return clientRepository.findAll().stream().map(ClientDto::from).toList();
	}

	@Transactional(readOnly = true)
	public ClientDto get(UUID id) {
		return ClientDto.from(find(id));
	}

	@Transactional
	public ClientDto setActive(UUID id, boolean active) {
		Client client = find(id);
		client.setActive(active);
		audit.logByCurrentUser(active ? "CLIENT_ACTIVATED" : "CLIENT_DEACTIVATED", client.getMerchantId(), null);
		return ClientDto.from(clientRepository.save(client));
	}

	@Transactional
	public RotatedCredentialsResponse rotateCredentials(UUID id) {
		Client client = find(id);
		String apiKey = credentials.apiKey();
		String callbackSecret = credentials.callbackSecret();
		client.setApiKeyHash(credentials.hash(apiKey));
		client.setCallbackSecretEncrypted(crypto.encrypt(callbackSecret));
		clientRepository.save(client);
		audit.logByCurrentUser("CREDENTIALS_ROTATED", client.getMerchantId(), null);
		return new RotatedCredentialsResponse(client.getMerchantId(), apiKey, callbackSecret);
	}

	private Client find(UUID id) {
		return clientRepository.findById(id)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Client doesn't exist"));
	}
}
