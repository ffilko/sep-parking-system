package crypto.common;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.Map;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<?> handleApi(ApiException ex) {
        return ResponseEntity.status(ex.getStatus()).body(Map.of("error", ex.getMessage()));
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String message = switch (ex) {
            case MethodArgumentNotValidException invalid -> invalid.getBindingResult().getFieldErrors()
                    .stream()
                    .map(field -> field.getField() + ": " + field.getDefaultMessage())
                    .distinct().sorted().collect(Collectors.joining(", "));
            case HttpMessageNotReadableException ignored -> "Invalid or missing JSON body";
            default -> "";
        };
        if (message.isBlank()) {
            HttpStatus known = HttpStatus.resolve(status.value());
            message = known == null ? "Request failed" : known.getReasonPhrase();
        }
        return super.handleExceptionInternal(ex, Map.of("error", message), headers, status, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> handleUnexpected(Exception ex) {
        // Upstream exception messages may contain credentials in the RPC URL.
        logger.error("Unexpected request failure: " + ex.getClass().getName());
        return ResponseEntity.internalServerError().body(Map.of("error", "Internal server error"));
    }
}
