package br.com.assistant.messaging.selenium;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.EncodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.util.Map;
import java.util.Optional;

/** Lê QR Codes de imagens e desenha QR Codes no terminal, usando a biblioteca ZXing. */
final class QrCodeTerminal {

    private static final int QUIET_ZONE = 2;

    private QrCodeTerminal() {
    }

    /**
     * Desenha o QR Code com caracteres de bloco. Cada caractere representa duas linhas,
     * para o QR ficar quadrado. Os módulos claros são impressos como bloco cheio,
     * o que funciona em terminais de fundo escuro (o padrão no Windows e no macOS).
     */
    static String render(String content) {
        BitMatrix matrix = encode(content);
        int size = matrix.getWidth();
        StringBuilder out = new StringBuilder();

        for (int y = -QUIET_ZONE; y < size + QUIET_ZONE; y += 2) {
            for (int x = -QUIET_ZONE; x < size + QUIET_ZONE; x++) {
                boolean topLight = isLight(matrix, x, y);
                boolean bottomLight = isLight(matrix, x, y + 1);
                out.append(topLight && bottomLight ? '█' : topLight ? '▀' : bottomLight ? '▄' : ' ');
            }
            out.append(System.lineSeparator());
        }
        return out.toString();
    }

    static void print(String content, PrintStream out) {
        out.println();
        out.print(render(content));
        out.println();
    }

    /** Tenta ler o conteúdo de um QR Code a partir de uma imagem (ex.: print do canvas). */
    static Optional<String> decode(byte[] image) {
        try {
            BufferedImage buffered = ImageIO.read(new ByteArrayInputStream(image));
            if (buffered == null) {
                return Optional.empty();
            }
            int width = buffered.getWidth();
            int height = buffered.getHeight();
            int[] pixels = buffered.getRGB(0, 0, width, height, null, 0, width);
            LuminanceSource source = new RGBLuminanceSource(width, height, pixels);
            return Optional.of(new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source))).getText());
        } catch (IOException | ReaderException e) {
            return Optional.empty();
        }
    }

    private static BitMatrix encode(String content) {
        try {
            // margin 0: a borda é desenhada à parte (QUIET_ZONE)
            return new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0,
                    Map.of(EncodeHintType.MARGIN, 0));
        } catch (WriterException e) {
            throw new IllegalArgumentException("Não foi possível gerar o QR Code", e);
        }
    }

    private static boolean isLight(BitMatrix matrix, int x, int y) {
        boolean inside = x >= 0 && y >= 0 && x < matrix.getWidth() && y < matrix.getHeight();
        return !inside || !matrix.get(x, y);
    }
}
