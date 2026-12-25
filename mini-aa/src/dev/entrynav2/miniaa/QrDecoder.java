package dev.entrynav2.miniaa;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.util.Collections;
import java.util.Map;

/** Decode a QR code from the luminance plane of a camera preview frame. */
final class QrDecoder {
    private static final Map<DecodeHintType, Object> HINTS =
            Collections.<DecodeHintType, Object>singletonMap(DecodeHintType.TRY_HARDER, Boolean.TRUE);

    private QrDecoder() {}

    static String decode(byte[] luminance, int width, int height) {
        if (luminance == null || width <= 0 || height <= 0 || luminance.length < width * height) {
            return null;
        }
        try {
            final PlanarYUVLuminanceSource source =
                    new PlanarYUVLuminanceSource(luminance, width, height, 0, 0, width, height, false);
            final BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(source));
            final Result result = new QRCodeReader().decode(bitmap, HINTS);
            return result.getText();
        } catch (ReaderException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
