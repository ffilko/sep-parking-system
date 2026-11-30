package bank.acquirer;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/mobile")
class MobileBankController {

    private final MobileBankAccounts accounts;
    private final MobileQrPayments payments;

    MobileBankController(MobileBankAccounts accounts, MobileQrPayments payments) {
        this.accounts = accounts;
        this.payments = payments;
    }

    @PostMapping("/auth/login")
    ResponseEntity<MobileBankAccounts.Session> login(@Valid @RequestBody Login request) {
        return response(accounts.login(request.username(), request.password()));
    }

    @PostMapping("/auth/logout")
    ResponseEntity<Void> logout(@RequestHeader(value = "Authorization", required = false) String authorization) {
        accounts.logout(authorization);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/qr/resolve")
    ResponseEntity<MobileQrPayments.Preview> resolve(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                     @Valid @RequestBody ScannedQr request) {
        return response(payments.resolve(request.content(), accounts.authenticate(authorization)));
    }

    @PostMapping("/payments/{id}/confirm")
    ResponseEntity<Result> confirm(@RequestHeader(value = "Authorization", required = false) String authorization,
                                   @PathVariable UUID id, @Valid @RequestBody ScannedQr request) {
        return response(result(payments.confirm(id, request.content(), accounts.authenticate(authorization))));
    }

    @GetMapping("/payments/{id}")
    ResponseEntity<Result> status(@RequestHeader(value = "Authorization", required = false) String authorization,
                                  @PathVariable UUID id) {
        return response(result(payments.result(id, accounts.authenticate(authorization))));
    }

    private <T> ResponseEntity<T> response(T value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);
    }

    private Result result(QrPaymentResult outcome) {
        return new Result(outcome.status(), outcome.globalTransactionId(), outcome.decidedAt());
    }

    record Login(@NotBlank @Size(max = 80) String username, @NotBlank @Size(max = 72) String password) {}
    record ScannedQr(@NotBlank @Size(max = 425) String content) {}
    record Result(String status, UUID globalTransactionId, Instant decidedAt) {}
}
