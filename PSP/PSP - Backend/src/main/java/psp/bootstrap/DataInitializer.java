package psp.bootstrap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import psp.model.PaymentMethod;
import psp.repository.PaymentMethodRepository;
import psp.model.Role;
import psp.model.User;
import psp.repository.UserRepository;

import java.util.List;

@Component
public class DataInitializer implements CommandLineRunner {

	private final UserRepository userRepository;
	private final PaymentMethodRepository paymentMethodRepository;
	private final PasswordEncoder passwordEncoder;
	private final String adminUsername;
	private final String adminPassword;

	public DataInitializer(UserRepository userRepository,
	                       PaymentMethodRepository paymentMethodRepository,
	                       PasswordEncoder passwordEncoder,
	                       @Value("${psp.bootstrap.admin-username}") String adminUsername,
	                       @Value("${psp.bootstrap.admin-password}") String adminPassword) {
		this.userRepository = userRepository;
		this.paymentMethodRepository = paymentMethodRepository;
		this.passwordEncoder = passwordEncoder;
		this.adminUsername = adminUsername;
		this.adminPassword = adminPassword;
	}

	@Override
	@Transactional
	public void run(String... args) {
		if (userRepository.findByUsername(adminUsername).isEmpty()) {
			userRepository.save(new User(adminUsername, passwordEncoder.encode(adminPassword), Role.SUPER_ADMIN));
		}

		List<String[]> methods = List.of(
				new String[]{"CARD", "Card payment"},
				new String[]{"QR", "QR code payment"},
				new String[]{"PAYPAL", "PayPal"},
				new String[]{"CRYPTO", "Cryptocurrency"});

		for (String[] m : methods) {
			if (paymentMethodRepository.findByCode(m[0]).isEmpty()) {
				paymentMethodRepository.save(new PaymentMethod(m[0], m[1]));
			}
		}
	}
}