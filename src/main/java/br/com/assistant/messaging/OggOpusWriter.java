package br.com.assistant.messaging;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Embala pacotes Opus num arquivo OGG, o formato das mensagens de voz do WhatsApp.
 *
 * O WhatsApp descarta WAV escolhido como áudio. A voz do sistema só gera WAV, então o
 * navegador codifica o som em Opus (API WebCodecs) e devolve os pacotes soltos, sem
 * contêiner. Este contêiner é simples o bastante para ser escrito aqui, sem biblioteca:
 * páginas com cabeçalho "OggS" e CRC (RFC 3533), mais os cabeçalhos {@code OpusHead} e
 * {@code OpusTags} que identificam o conteúdo como Opus (RFC 7845).
 *
 * <p>Só embala: o áudio já chega comprimido e não é decodificado nem recodificado.
 */
public final class OggOpusWriter {

    /** O Opus trabalha sempre a 48 kHz, qualquer que seja a taxa do áudio original. */
    private static final int OPUS_RATE = 48_000;

    /**
     * Amostras que o decodificador descarta no começo (atraso padrão do codificador Opus,
     * 6,5 ms a 48 kHz). Sem isso o áudio começa com um estalo quase imperceptível.
     */
    private static final int PRE_SKIP = 312;

    /** Uma página OGG comporta no máximo 255 segmentos de até 255 bytes. */
    private static final int MAX_SEGMENTS = 255;

    private static final int[] CRC_TABLE = crcTable();

    private OggOpusWriter() {
    }

    /**
     * Monta o arquivo OGG com os pacotes recebidos, na ordem.
     *
     * @param packets  pacotes Opus, cada um com o byte TOC no começo
     * @param channels 1 para mono, 2 para estéreo
     */
    public static byte[] write(List<byte[]> packets, int channels) {
        if (packets == null || packets.isEmpty()) {
            throw new IllegalArgumentException("Não há pacotes Opus para embalar");
        }
        int serial = (int) System.nanoTime();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int sequence = 0;

        writePage(out, serial, sequence++, 0, 0x02, List.of(opusHead(channels)));
        writePage(out, serial, sequence++, 0, 0x00, List.of(opusTags()));

        long granule = 0;
        List<byte[]> page = new ArrayList<>();
        int segments = 0;
        for (int i = 0; i < packets.size(); i++) {
            byte[] packet = packets.get(i);
            int needed = packet.length / 255 + 1;
            if (needed > MAX_SEGMENTS) {
                throw new IllegalArgumentException("Pacote Opus grande demais: " + packet.length + " bytes");
            }
            if (segments + needed > MAX_SEGMENTS) {
                writePage(out, serial, sequence++, granule, 0x00, page);
                page = new ArrayList<>();
                segments = 0;
            }
            page.add(packet);
            segments += needed;
            granule += samplesOf(packet);
        }
        // A última página leva a marca de fim de fluxo (EOS).
        writePage(out, serial, sequence, granule, 0x04, page);
        return out.toByteArray();
    }

    /**
     * Quantas amostras (a 48 kHz) o pacote produz, lidas do byte TOC (RFC 6716, seção 3.1).
     *
     * O OGG precisa disso para marcar em cada página a posição no tempo, que é o que o
     * player usa para mostrar a duração do áudio.
     */
    static long samplesOf(byte[] packet) {
        if (packet.length == 0) {
            throw new IllegalArgumentException("Pacote Opus vazio");
        }
        int toc = packet[0] & 0xFF;
        int config = toc >> 3;
        int frameSamples;
        if (config < 12) {
            // SILK: 10, 20, 40 ou 60 ms
            frameSamples = new int[] {480, 960, 1920, 2880}[config % 4];
        } else if (config < 16) {
            // Híbrido: 10 ou 20 ms
            frameSamples = new int[] {480, 960}[config % 2];
        } else {
            // CELT: 2,5, 5, 10 ou 20 ms
            frameSamples = new int[] {120, 240, 480, 960}[config % 4];
        }
        int frames = switch (toc & 0x03) {
            case 0 -> 1;
            case 1, 2 -> 2;
            default -> {
                if (packet.length < 2) {
                    throw new IllegalArgumentException("Pacote Opus incompleto");
                }
                yield packet[1] & 0x3F;
            }
        };
        return (long) frameSamples * frames;
    }

    /** Cabeçalho de identificação: diz que o fluxo é Opus, quantos canais e o descarte inicial. */
    private static byte[] opusHead(int channels) {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        head.writeBytes("OpusHead".getBytes(StandardCharsets.US_ASCII));
        head.write(1);                      // versão
        head.write(channels);
        writeLittleEndian(head, PRE_SKIP, 2);
        writeLittleEndian(head, OPUS_RATE, 4);
        writeLittleEndian(head, 0, 2);      // ganho de saída
        head.write(0);                      // mapeamento de canais: mono ou estéreo simples
        return head.toByteArray();
    }

    /** Cabeçalho de comentários: obrigatório, mesmo sem comentário nenhum. */
    private static byte[] opusTags() {
        byte[] vendor = "assistant-bot".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream tags = new ByteArrayOutputStream();
        tags.writeBytes("OpusTags".getBytes(StandardCharsets.US_ASCII));
        writeLittleEndian(tags, vendor.length, 4);
        tags.writeBytes(vendor);
        writeLittleEndian(tags, 0, 4);      // nenhum comentário
        return tags.toByteArray();
    }

    private static void writePage(ByteArrayOutputStream out, int serial, int sequence,
                                  long granule, int flags, List<byte[]> packets) {
        ByteArrayOutputStream lacing = new ByteArrayOutputStream();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (byte[] packet : packets) {
            // Cada pacote vira segmentos de 255 bytes; um segmento menor que 255 fecha o pacote.
            int remaining = packet.length;
            while (remaining >= 255) {
                lacing.write(255);
                remaining -= 255;
            }
            lacing.write(remaining);
            body.writeBytes(packet);
        }

        ByteArrayOutputStream page = new ByteArrayOutputStream();
        page.writeBytes("OggS".getBytes(StandardCharsets.US_ASCII));
        page.write(0);                      // versão
        page.write(flags);
        writeLittleEndian(page, granule, 8);
        writeLittleEndian(page, serial, 4);
        writeLittleEndian(page, sequence, 4);
        writeLittleEndian(page, 0, 4);      // CRC, preenchido abaixo
        page.write(lacing.size());
        page.writeBytes(lacing.toByteArray());
        page.writeBytes(body.toByteArray());

        byte[] bytes = page.toByteArray();
        int crc = crc(bytes);
        bytes[22] = (byte) crc;
        bytes[23] = (byte) (crc >>> 8);
        bytes[24] = (byte) (crc >>> 16);
        bytes[25] = (byte) (crc >>> 24);
        out.writeBytes(bytes);
    }

    /** CRC do OGG: polinômio 0x04C11DB7, sem reflexão, começando em zero (RFC 3533). */
    static int crc(byte[] bytes) {
        int crc = 0;
        for (byte b : bytes) {
            crc = (crc << 8) ^ CRC_TABLE[((crc >>> 24) ^ b) & 0xFF];
        }
        return crc;
    }

    private static int[] crcTable() {
        int[] table = new int[256];
        for (int i = 0; i < 256; i++) {
            int r = i << 24;
            for (int bit = 0; bit < 8; bit++) {
                r = (r & 0x80000000) != 0 ? (r << 1) ^ 0x04C11DB7 : r << 1;
            }
            table[i] = r;
        }
        return table;
    }

    private static void writeLittleEndian(ByteArrayOutputStream out, long value, int bytes) {
        for (int i = 0; i < bytes; i++) {
            out.write((int) (value >>> (8 * i)) & 0xFF);
        }
    }
}
