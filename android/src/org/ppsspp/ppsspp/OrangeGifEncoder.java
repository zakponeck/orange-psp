package org.ppsspp.ppsspp;

// Orange PSP (zakponeck, GPL-2.0+): codificador GIF89a propio y ligero
// para convertir clips/capturas en un GIF compartible sin librerias.
// Paleta uniforme 3-3-2 (256 colores) + LZW.
import android.graphics.Bitmap;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class OrangeGifEncoder {
    private OrangeGifEncoder() {}

    static void encode(List<Bitmap> frames, int delayCs, File dest) throws IOException {
        if (frames == null || frames.isEmpty()) throw new IOException("Sin fotogramas para el GIF.");
        int w = frames.get(0).getWidth();
        int h = frames.get(0).getHeight();
        File tmp = new File(dest.getParentFile(), dest.getName() + ".tmp");
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(tmp))) {
            writeAscii(out, "GIF89a");
            writeShort(out, w);
            writeShort(out, h);
            out.write(0xF7); // tabla global de 256 colores
            out.write(0);    // fondo
            out.write(0);    // aspecto
            for (int i = 0; i < 256; i++) {
                int r = ((i >> 5) & 7) * 255 / 7;
                int g = ((i >> 2) & 7) * 255 / 7;
                int b = (i & 3) * 255 / 3;
                out.write(r); out.write(g); out.write(b);
            }
            // Extension de repeticion infinita (NETSCAPE2.0)
            out.write(0x21); out.write(0xFF); out.write(11);
            writeAscii(out, "NETSCAPE2.0");
            out.write(3); out.write(1); writeShort(out, 0); out.write(0);

            int[] pixels = new int[w * h];
            byte[] indexed = new byte[w * h];
            for (Bitmap frame : frames) {
                Bitmap scaled = frame;
                if (frame.getWidth() != w || frame.getHeight() != h) {
                    scaled = Bitmap.createScaledBitmap(frame, w, h, true);
                }
                // Control grafico: retardo entre fotogramas.
                out.write(0x21); out.write(0xF9); out.write(4);
                out.write(0);
                writeShort(out, Math.max(2, delayCs));
                out.write(0); out.write(0);
                // Descriptor de imagen
                out.write(0x2C);
                writeShort(out, 0); writeShort(out, 0);
                writeShort(out, w); writeShort(out, h);
                out.write(0);
                scaled.getPixels(pixels, 0, w, 0, 0, w, h);
                for (int i = 0; i < pixels.length; i++) {
                    int p = pixels[i];
                    int r = ((p >> 16) & 0xFF) >> 5;
                    int g = ((p >> 8) & 0xFF) >> 5;
                    int b = (p & 0xFF) >> 6;
                    indexed[i] = (byte) ((r << 5) | (g << 2) | b);
                }
                out.write(8); // tamano minimo de codigo LZW
                writeLzw(out, indexed);
                out.write(0); // fin de bloques
                if (scaled != frame) scaled.recycle();
            }
            out.write(0x3B); // trailer
        } catch (IOException | RuntimeException e) {
            tmp.delete();
            throw e;
        }
        // Reemplazo atomico simple sobre el destino final.
        if (dest.exists()) dest.delete();
        if (!tmp.renameTo(dest)) {
            tmp.delete();
            throw new IOException("No se pudo guardar el GIF.");
        }
    }

    private static void writeAscii(OutputStream out, String s) throws IOException {
        for (int i = 0; i < s.length(); i++) out.write(s.charAt(i));
    }

    private static void writeShort(OutputStream out, int v) throws IOException {
        out.write(v & 0xFF);
        out.write((v >> 8) & 0xFF);
    }

    // LZW GIF con diccionario por clave (prefijo<<8 | siguiente).
    private static void writeLzw(OutputStream out, byte[] data) throws IOException {
        final int clear = 256;
        final int eoi = 257;
        Map<Integer, Integer> dict = new HashMap<>();
        int nextCode = 258;
        int codeSize = 9;
        BitWriter bw = new BitWriter(out);
        bw.write(clear, codeSize);
        int prefix = data[0] & 0xFF;
        for (int i = 1; i < data.length; i++) {
            int k = data[i] & 0xFF;
            int key = (prefix << 8) | k;
            Integer existing = dict.get(key);
            if (existing != null) {
                prefix = existing;
            } else {
                bw.write(prefix, codeSize);
                if (nextCode < 4096) {
                    dict.put(key, nextCode++);
                    if (nextCode > (1 << codeSize) && codeSize < 12) codeSize++;
                } else {
                    bw.write(clear, codeSize);
                    dict.clear();
                    nextCode = 258;
                    codeSize = 9;
                }
                prefix = k;
            }
        }
        bw.write(prefix, codeSize);
        bw.write(eoi, codeSize);
        bw.flush();
    }

    private static final class BitWriter {
        private final OutputStream out;
        private final byte[] block = new byte[255];
        private int blockLen = 0;
        private int buffer = 0;
        private int bits = 0;

        BitWriter(OutputStream out) { this.out = out; }

        void write(int code, int size) throws IOException {
            buffer |= code << bits;
            bits += size;
            while (bits >= 8) {
                block[blockLen++] = (byte) (buffer & 0xFF);
                buffer >>= 8;
                bits -= 8;
                if (blockLen == 255) flushBlock();
            }
        }

        void flush() throws IOException {
            if (bits > 0) {
                block[blockLen++] = (byte) (buffer & 0xFF);
                buffer = 0;
                bits = 0;
            }
            flushBlock();
        }

        private void flushBlock() throws IOException {
            if (blockLen == 0) return;
            out.write(blockLen);
            out.write(block, 0, blockLen);
            blockLen = 0;
        }
    }
}
