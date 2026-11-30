package bank.qr;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IpsQrCodecTest {

    private static final String NBS_VALIDATED =
            "K:EK|V:01|C:1|R:845000000040484987|N:Parking System|I:RSD235,32"
                    + "|SF:221|M:7523|RP:TERMINAL26334000003|S:Parking";
    private static final IpsQrPayload PAYMENT = new IpsQrPayload(
            "845000000040484987", "Parking System", new BigDecimal("235.32"),
            "221", "7523", "TERMINAL26334000003", "Parking");
    private final IpsQrCodec codec = new IpsQrCodec();

    @Test
    void matchesNbsValidatorSample() {
        assertEquals(NBS_VALIDATED, codec.encode(PAYMENT));
        assertEquals(PAYMENT, codec.decode(NBS_VALIDATED));
    }

    @Test
    void rejectsMutuallyExclusiveReferences() {
        String previousFormat = NBS_VALIDATED.replace("|RP:", "|RO:TERMINAL26334000003|RP:");
        assertThrows(IllegalArgumentException.class, () -> codec.decode(previousFormat));
    }

    @Test
    void qrImageDecodesToValidatedText() throws Exception {
        var png = new IpsQrImageGenerator().png(PAYMENT);
        var image = ImageIO.read(new ByteArrayInputStream(png));
        var bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image)));
        assertEquals(NBS_VALIDATED, new MultiFormatReader().decode(bitmap).getText());
    }
}
