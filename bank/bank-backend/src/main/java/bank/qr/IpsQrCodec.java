package bank.qr;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Year;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

public final class IpsQrCodec {

    private static final Set<String> TAGS = Set.of("K", "V", "C", "R", "N", "I", "SF", "M", "RO", "RP", "S");
    private static final String TEXT = "[A-Za-z0-9ČĆŽŠĐčćžšđ !\"#$%&'()*+,./:;<=>?@\\[\\]^`_{|}~–‘’“”-]+";
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999.99");

    public String encode(IpsQrPayload payment) {
        BigDecimal amount = payment.amountRsd();
        require(amount != null && amount.stripTrailingZeros().scale() <= 2, "Invalid RSD precision");
        require(amount.signum() > 0 && amount.compareTo(MAX_AMOUNT) <= 0, "Invalid RSD amount");
        StringJoiner code = new StringJoiner("|");
        code.add("K:EK").add("V:01").add("C:1");
        add(code, "R", payment.account());
        add(code, "N", payment.recipient());
        add(code, "I", "RSD" + amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString().replace('.', ','));
        add(code, "SF", payment.paymentCode());
        add(code, "M", payment.merchantCategory());
        add(code, "RO", payment.creditReference());
        add(code, "RP", payment.transactionReference());
        if (payment.purpose() != null) {
            add(code, "S", payment.purpose());
        }
        String value = code.toString();
        decode(value);
        return value;
    }

    public IpsQrPayload decode(String value) {
        require(value != null && value.getBytes(StandardCharsets.UTF_8).length <= 425,
                "Invalid IPS QR size");
        Map<String, String> fields = new HashMap<>();
        for (String field : value.split("\\|", -1)) {
            int separator = field.indexOf(':');
            require(separator > 0 && separator < field.length() - 1, "Invalid IPS QR field");
            String tag = field.substring(0, separator);
            require(TAGS.contains(tag), "Unsupported IPS QR tag: " + tag);
            require(fields.putIfAbsent(tag, field.substring(separator + 1)) == null,
                    "Duplicate IPS QR tag: " + tag);
        }
        require(value.startsWith("K:EK|V:01|C:1|"), "Expected IPS e-commerce profile EK, version 01, UTF-8");
        String account = field(fields, "R", "[0-9]{18}");
        validateRecipient(fields.get("N"));
        String amount = field(fields, "I", "RSD[0-9]{1,12},[0-9]{0,2}");
        String number = amount.substring(3).replace(',', '.');
        BigDecimal rsd = new BigDecimal(number).setScale(2, RoundingMode.UNNECESSARY);
        require(rsd.signum() > 0 && rsd.compareTo(MAX_AMOUNT) <= 0, "Invalid RSD amount");
        String paymentCode = field(fields, "SF", "[0-9]{3}");
        String category = field(fields, "M", "[0-9]{4}");
        String reference = field(fields, "RO", "[A-Za-z0-9]{1,25}");
        String transactionReference = field(fields, "RP", "[A-Za-z0-9]{8}[0-9]{11}");
        int year = 2000 + Integer.parseInt(transactionReference.substring(8, 10));
        int day = Integer.parseInt(transactionReference.substring(10, 13));
        require(day >= 1 && day <= Year.of(year).length(), "Invalid IPS transaction reference date");
        String purpose = fields.get("S");
        if (purpose != null) {
            require(purpose.length() <= 35 && !purpose.isBlank() && purpose.matches(TEXT), "Invalid IPS purpose");
        }
        return new IpsQrPayload(account, fields.get("N"), rsd, paymentCode, category, reference,
                transactionReference, purpose);
    }

    private static void validateRecipient(String recipient) {
        require(recipient != null && recipient.length() <= 70, "Invalid IPS recipient");
        String[] lines = recipient.split("\\r?\\n", -1);
        require(lines.length <= 3, "Invalid IPS recipient");
        for (String line : lines) {
            require(!line.isBlank() && line.matches(TEXT), "Invalid IPS recipient");
        }
    }

    private static void add(StringJoiner code, String tag, String value) {
        require(value != null && value.indexOf('|') < 0, "Invalid IPS field: " + tag);
        code.add(tag + ":" + value);
    }

    private static String field(Map<String, String> fields, String tag, String pattern) {
        String value = fields.get(tag);
        require(value != null && value.matches(pattern), "Invalid IPS field: " + tag);
        return value;
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new IllegalArgumentException(message);
        }
    }
}
