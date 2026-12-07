package br.com.assistant.messaging.selenium;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QrCodeTerminalTest {

    private static final String CONTENT = "2@abcDEF123,xyz456,QWE789==";

    @Test
    void rendersSquareBlockOfCharacters() {
        String[] lines = QrCodeTerminal.render(CONTENT).split(System.lineSeparator());

        int width = lines[0].length();
        assertTrue(width > 20);
        for (String line : lines) {
            assertEquals(width, line.length());
            assertTrue(line.chars().allMatch(c -> " █▀▄".indexOf(c) >= 0));
        }
        // Cada linha de texto representa duas linhas do QR Code
        assertEquals((width + 1) / 2, lines.length);
    }

    @Test
    void decodesQrCodeFromImage() throws Exception {
        byte[] png = toPng(new QRCodeWriter().encode(CONTENT, BarcodeFormat.QR_CODE, 300, 300));

        assertEquals(Optional.of(CONTENT), QrCodeTerminal.decode(png));
    }

    @Test
    void returnsEmptyForImageWithoutQrCode() throws Exception {
        BufferedImage blank = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(blank, "png", out);

        assertTrue(QrCodeTerminal.decode(out.toByteArray()).isEmpty());
    }

    private static byte[] toPng(BitMatrix matrix) throws Exception {
        BufferedImage image = new BufferedImage(matrix.getWidth(), matrix.getHeight(), BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < matrix.getWidth(); x++) {
            for (int y = 0; y < matrix.getHeight(); y++) {
                image.setRGB(x, y, matrix.get(x, y) ? 0x000000 : 0xFFFFFF);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
