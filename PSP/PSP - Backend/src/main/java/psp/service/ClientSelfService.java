package psp.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import psp.common.ApiException;
import psp.dto.ClientDto;
import psp.dto.UpdateClientRequest;
import psp.model.Client;
import psp.repository.ClientRepository;

import java.util.UUID;

@Service
public class ClientSelfService {

	private final ClientRepository clientRepository;
	private final AuditService audit;

	public ClientSelfService(ClientRepository clientRepository, AuditService audit) {
		this.clientRepository = clientRepository;
		this.audit = audit;
	}

	@Transactional(readOnly = true)
	public UUID clientIdOf(String username) {
		return require(username).getId();
	}

	@Transactional(readOnly = true)
	public ClientDto me(String username) {
		return ClientDto.from(require(username));
	}

	@Transactional
	public ClientDto update(String username, UpdateClientRequest req) {
		Client client = require(username);
		client.setSuccessUrl(req.successUrl());
		client.setFailedUrl(req.failedUrl());
		client.setErrorUrl(req.errorUrl());
		client.setNotificationUrl(req.notificationUrl());
		clientRepository.save(client);
		audit.logByCurrentUser("CLIENT_UPDATED", client.getMerchantId(), null);
		return ClientDto.from(client);
	}

	private Client require(String username) {
		return clientRepository.findByUser_Username(username)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Client doesn't exist"));
	}
}
