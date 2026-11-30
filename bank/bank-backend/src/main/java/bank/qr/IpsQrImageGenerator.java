package bank.qr;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.google.zxing.qrcode.encoder.Encoder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;

public final class IpsQrImageGenerator {

    private static final Map<EncodeHintType, Object> HINTS = Map.of(
            EncodeHintType.CHARACTER_SET, "UTF-8",
            EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.L);

    private final IpsQrCodec codec = new IpsQrCodec();

    public byte[] png(IpsQrPayload payment) {
        String content = codec.encode(payment);
        try {
            if (Encoder.encode(content, ErrorCorrectionLevel.L, HINTS).getVersion().getVersionNumber() > 13) {
                throw new IllegalArgumentException("IPS QR image exceeds version 13");
            }
            var matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 360, 360, HINTS);
            var output = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", output);
            return output.toByteArray();
        } catch (WriterException | IOException exception) {
            throw new IllegalStateException("Could not render IPS QR image", exception);
        }
    }
}
