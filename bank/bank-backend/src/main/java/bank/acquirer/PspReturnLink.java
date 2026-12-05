package bank.acquirer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;

/** The link that takes the buyer from a bank page back to the PSP. */
@Component
class PspReturnLink {

    private final URI base;

    PspReturnLink(@Value("${bank.psp-return-base-url}") URI base) {
        if (!"https".equalsIgnoreCase(base.getScheme()) || base.getHost() == null || base.getUserInfo() != null
                || base.getRawQuery() != null || base.getRawFragment() != null) {
            throw new IllegalArgumentException("Configure an HTTPS PSP return base URL");
        }
        this.base = base;
    }

    String to(AcquirerPayment payment) {
        return UriComponentsBuilder.fromUri(base)
                .pathSegment("api", "public", "payments", payment.pspTransactionId().toString(), "parking-return")
                .build().toUriString();
    }
}
