package crypto.common;

import org.springframework.http.HttpStatus;

public class ApiException extends RuntimeException {
    private final HttpStatus status;

    public ApiException(HttpStatus status, String publicMessage) {
        super(publicMessage);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
