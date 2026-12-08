package br.com.assistant.messaging;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OggOpusWriterTest {

    /** TOC 0x7B: modo híbrido de 20 ms, código 3 (vários quadros, contados no 2º byte). */
    private static byte[] packet(int frames, int size) {
        byte[] packet = new byte[size];
        packet[0] = 0x7B;
        packet[1] = (byte) frames;
        return packet;
    }

    /** Página OGG lida de volta, só com o que os testes conferem. */
    private record Page(int flags, long granule, int sequence, int storedCrc, int computedCrc,
                        byte[] body, int length) { }

    /** Lê a página que começa em {@code offset}, recalculando o CRC de forma independente. */
    private static Page readPage(byte[] ogg, int offset) {
        assertEquals("OggS", new String(ogg, offset, 4, StandardCharsets.US_ASCII));
        ByteBuffer header = ByteBuffer.wrap(ogg, offset, 27).order(ByteOrder.LITTLE_ENDIAN);
        header.position(offset + 5);
        int flags = header.get() & 0xFF;
        long granule = header.getLong();
        header.getInt(); // número de série
        int sequence = header.getInt();
        int storedCrc = header.getInt();
        int segments = ogg[offset + 26] & 0xFF;
        int bodySize = 0;
        for (int i = 0; i < segments; i++) {
            bodySize += ogg[offset + 27 + i] & 0xFF;
        }
        int length = 27 + segments + bodySize;
        byte[] page = Arrays.copyOfRange(ogg, offset, offset + length);
        Arrays.fill(page, 22, 26, (byte) 0);
        byte[] body = Arrays.copyOfRange(ogg, offset + 27 + segments, offset + length);
        return new Page(flags, granule, sequence, storedCrc, bitwiseCrc(page), body, length);
    }

    /**
     * CRC do OGG calculado bit a bit, sem tabela: um caminho diferente do da classe testada,
     * para o teste não aprovar um erro só porque repete a mesma conta.
     */
    private static int bitwiseCrc(byte[] bytes) {
        int crc = 0;
        for (byte b : bytes) {
            crc ^= (b & 0xFF) << 24;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 0x80000000) != 0 ? (crc << 1) ^ 0x04C11DB7 : crc << 1;
            }
        }
        return crc;
    }

    private static List<Page> pagesOf(byte[] ogg) {
        List<Page> pages = new ArrayList<>();
        int offset = 0;
        while (offset < ogg.length) {
            Page page = readPage(ogg, offset);
            pages.add(page);
            offset += page.length();
        }
        assertEquals(ogg.length, offset, "o arquivo tem que terminar exatamente no fim da última página");
        return pages;
    }

    @Test
    void writesTheOpusHeadersBeforeTheAudio() {
        List<Page> pages = pagesOf(OggOpusWriter.write(List.of(packet(3, 300)), 1));

        Page head = pages.get(0);
        assertEquals(0x02, head.flags(), "a primeira página marca o começo do fluxo");
        assertEquals("OpusHead", new String(head.body(), 0, 8, StandardCharsets.US_ASCII));
        assertEquals(1, head.body()[9], "mono");
        assertEquals("OpusTags", new String(pages.get(1).body(), 0, 8, StandardCharsets.US_ASCII));
    }

    @Test
    void everyPageCarriesAValidChecksum() {
        List<byte[]> packets = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            packets.add(packet(3, 400 + i));
        }

        for (Page page : pagesOf(OggOpusWriter.write(packets, 1))) {
            assertEquals(page.computedCrc(), page.storedCrc(), "CRC errado na página " + page.sequence());
        }
    }

    @Test
    void marksTheTimeOfTheLastPageAndTheEndOfTheStream() {
        // 10 pacotes de 3 quadros de 20 ms = 600 ms = 28.800 amostras a 48 kHz.
        List<byte[]> packets = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            packets.add(packet(3, 200));
        }

        List<Page> pages = pagesOf(OggOpusWriter.write(packets, 1));
        Page last = pages.get(pages.size() - 1);

        assertEquals(28_800, last.granule());
        assertEquals(0x04, last.flags(), "a última página marca o fim do fluxo");
    }

    @Test
    void splitsIntoSeveralPagesWhenOneIsNotEnough() {
        // Pacotes de 600 bytes ocupam 3 segmentos: 100 deles não cabem em 255 segmentos.
        List<byte[]> packets = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            packets.add(packet(3, 600));
        }

        List<Page> pages = pagesOf(OggOpusWriter.write(packets, 1));

        assertTrue(pages.size() > 3, "esperava várias páginas de áudio, vieram " + (pages.size() - 2));
        for (int i = 0; i < pages.size(); i++) {
            assertEquals(i, pages.get(i).sequence(), "páginas fora de ordem");
        }
        // Todo o conteúdo dos pacotes tem que estar nas páginas de áudio, sem perda.
        int audioBytes = pages.subList(2, pages.size()).stream().mapToInt(p -> p.body().length).sum();
        assertEquals(100 * 600, audioBytes);
    }

    @Test
    void readsTheDurationFromThePacketHeader() {
        assertEquals(960, OggOpusWriter.samplesOf(new byte[] {(byte) (15 << 3)}), "híbrido 20 ms, 1 quadro");
        assertEquals(2 * 960, OggOpusWriter.samplesOf(new byte[] {(byte) ((15 << 3) | 1)}), "código 1: 2 quadros");
        assertEquals(3 * 960, OggOpusWriter.samplesOf(new byte[] {0x7B, 3}), "código 3: quadros no 2º byte");
        assertEquals(2880, OggOpusWriter.samplesOf(new byte[] {(byte) (3 << 3)}), "SILK 60 ms");
        assertEquals(120, OggOpusWriter.samplesOf(new byte[] {(byte) (28 << 3)}), "CELT 2,5 ms");
        assertEquals(960, OggOpusWriter.samplesOf(new byte[] {(byte) (31 << 3)}), "CELT 20 ms");
    }

    @Test
    void refusesToWriteNothing() {
        assertThrows(IllegalArgumentException.class, () -> OggOpusWriter.write(List.of(), 1));
        assertThrows(IllegalArgumentException.class, () -> OggOpusWriter.samplesOf(new byte[0]));
    }
}
