package bank.acquirer;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

record CardForm(String pan, String expiry, String securityCode, String holderName) {

    private static final Pattern PAN_LENGTH = Pattern.compile("\\d{13,19}");
    private static final Pattern VISA_OR_MASTERCARD = Pattern.compile(
            "4(\\d{12}|\\d{15}|\\d{18})|(5[1-5]\\d\\d|222[1-9]|22[3-9]\\d|2[3-6]\\d\\d|27[01]\\d|2720)\\d{12}");
    private static final Pattern EXPIRY = Pattern.compile("(0[1-9]|1[0-2])/\\d{2}");
    private static final Pattern SECURITY_CODE = Pattern.compile("\\d{3}");
    private static final Pattern HOLDER_NAME = Pattern.compile("\\p{L}[\\p{L} .'-]{1,25}");
    private static final ZoneId BANK_ZONE = ZoneId.of("Europe/Belgrade");

    CardForm {
        pan = trimmed(pan).replace(" ", "");
        expiry = trimmed(expiry);
        securityCode = trimmed(securityCode);
        holderName = trimmed(holderName);
    }

    // Field name to message, never repeating what was typed; empty when the form is well formed.
    Map<String, String> errors(Instant now) {
        var errors = new LinkedHashMap<String, String>();
        if (!PAN_LENGTH.matcher(pan).matches() || !passesLuhn(pan)) {
            errors.put("pan", "Broj kartice nije ispravan.");
        } else if (!VISA_OR_MASTERCARD.matcher(pan).matches()) {
            errors.put("pan", "Prihvatamo samo Visa i Mastercard kartice.");
        }
        if (!EXPIRY.matcher(expiry).matches()) {
            errors.put("expiry", "Unesi datum u formatu MM/YY.");
        } else if (expiryMonth().isBefore(YearMonth.from(now.atZone(BANK_ZONE)))) {
            errors.put("expiry", "Kartica je istekla.");
        }
        if (!SECURITY_CODE.matcher(securityCode).matches()) {
            errors.put("securityCode", "Sigurnosni kod ima tačno 3 cifre.");
        }
        if (!HOLDER_NAME.matcher(holderName).matches()) {
            errors.put("holderName", "Unesi ime i prezime kao na kartici (2 do 26 znakova).");
        }
        return errors;
    }

    // The default record text would put the card number and CVV into any log that prints this object.
    @Override
    public String toString() {
        return "CardForm[hidden]";
    }

    private YearMonth expiryMonth() {
        return YearMonth.of(2000 + Integer.parseInt(expiry.substring(3)), Integer.parseInt(expiry.substring(0, 2)));
    }

    private static boolean passesLuhn(String digits) {
        int sum = 0;
        for (int fromRight = 0; fromRight < digits.length(); fromRight++) {
            int digit = digits.charAt(digits.length() - 1 - fromRight) - '0';
            if (fromRight % 2 == 1) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
        }
        return sum % 10 == 0;
    }

    private static String trimmed(String value) {
        return value == null ? "" : value.strip();
    }
}
