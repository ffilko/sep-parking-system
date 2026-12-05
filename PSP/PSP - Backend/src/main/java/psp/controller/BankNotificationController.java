package psp.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import psp.common.ApiException;
import psp.integration.acquirer.AcquirerClient;
import psp.integration.acquirer.AcquirerClient.PaymentResponse;
import psp.service.AuditService;
import psp.service.BankPaymentReconciliation;

@RestController
public class BankNotificationController {

    private final AcquirerClient bank;
    private final BankPaymentReconciliation reconciliation;
    private final AuditService audit;

    public BankNotificationController(AcquirerClient bank, BankPaymentReconciliation reconciliation,
                                      AuditService audit) {
        this.bank = bank;
        this.reconciliation = reconciliation;
        this.audit = audit;
    }

    @PostMapping("/api/bank/payment-status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void paymentStatus(@RequestHeader(value = "X-Acquirer-Api-Key", required = false) String key,
                              @RequestBody PaymentResponse report) {
        if (!bank.isBankKey(key)) {
            audit.log("bank", "BANK_REPORT_AUTH_FAILED", null, false, null);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid acquirer credential");
        }
        reconciliation.applyBankReport(report);
    }
}
