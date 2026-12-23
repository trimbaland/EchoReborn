package org.echoreborn.display.core.setup;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Makes a QR code (ISO/IEC 18004, byte mode) from text, so that a phone's
 * camera can take an address or the shopping list from the screen. Written out
 * here because the smallest library would be larger than the rest of the feature.
 */
public final class Qr {
    /** Most text a code can hold and still be read easily from a five-inch screen. */
    public static final int MAX_BYTES = 850;

    // Error correction words per block, and number of blocks, for versions 1 to 20 at levels L and M.
    private static final int[][] WORDS = {{7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28}, {10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26}};
    private static final int[][] BLOCKS = {{1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8}, {1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16}};
    private static final int[] LEVEL_BITS = {1, 0};

    public final int size;
    private final boolean[][] dark, fixed;
    private final int version, level;

    /** Null when the text is too long. Prefers sturdier error correction while the squares stay large. */
    public static Qr of(String text) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        for (int v = 1; v <= 20; v++) for (int level = v <= 8 ? 1 : 0; level >= 0; level--)
            if (data.length <= capacity(v, level)) return new Qr(data, v, level);
        return null;
    }
    static int capacity(int v, int level) { return (dataWords(v, level) * 8 - 4 - (v < 10 ? 8 : 16)) / 8; }
    private static int dataWords(int v, int level) { return rawModules(v) / 8 - WORDS[level][v - 1] * BLOCKS[level][v - 1]; }
    private static int rawModules(int v) {
        int n = (16 * v + 128) * v + 64;
        if (v >= 2) { int a = v / 7 + 2; n -= (25 * a - 10) * a - 55; if (v >= 7) n -= 36; }
        return n;
    }

    public boolean dark(int x, int y) { return dark[y][x]; }

    private Qr(byte[] data, int version, int level) {
        this.version = version; this.level = level;
        size = version * 4 + 17;
        dark = new boolean[size][size]; fixed = new boolean[size][size];
        patterns();
        place(interleave(encode(data)));
        int best = -1, least = Integer.MAX_VALUE;
        for (int m = 0; m < 8; m++) { mask(m); format(m); int p = penalty(); if (p < least) { least = p; best = m; } mask(m); }
        mask(best); format(best);
    }

    private byte[] encode(byte[] data) {
        byte[] out = new byte[dataWords(version, level)];
        int at = 0;
        at = bits(out, at, 4, 4);
        at = bits(out, at, data.length, version < 10 ? 8 : 16);
        for (byte b : data) at = bits(out, at, b & 255, 8);
        at = Math.min(at + 4, out.length * 8);
        for (int i = (at + 7) / 8, pad = 0xEC; i < out.length; i++, pad ^= 0xEC ^ 0x11) out[i] = (byte) pad;
        return out;
    }
    private static int bits(byte[] out, int at, int value, int n) {
        for (int i = n - 1; i >= 0; i--, at++) if ((value >> i & 1) != 0) out[at / 8] |= (byte) (128 >> at % 8);
        return at;
    }

    private byte[] interleave(byte[] data) {
        int blocks = BLOCKS[level][version - 1], ecc = WORDS[level][version - 1], raw = rawModules(version) / 8, shortBlocks = blocks - raw % blocks, shortLen = raw / blocks;
        byte[][] all = new byte[blocks][];
        int[] generator = generator(ecc);
        for (int i = 0, k = 0; i < blocks; i++) {
            int len = shortLen - ecc + (i < shortBlocks ? 0 : 1);
            byte[] part = Arrays.copyOfRange(data, k, k + len); k += len;
            byte[] block = Arrays.copyOf(part, shortLen + 1);
            System.arraycopy(remainder(part, generator), 0, block, shortLen + 1 - ecc, ecc);
            all[i] = block;
        }
        byte[] out = new byte[raw];
        for (int i = 0, k = 0; i <= shortLen; i++) for (int j = 0; j < blocks; j++) if (i != shortLen - ecc || j >= shortBlocks) out[k++] = all[j][i];
        return out;
    }
    private static int multiply(int a, int b) { int z = 0; for (int i = 7; i >= 0; i--) { z = z << 1 ^ (z >>> 7) * 0x11D; z ^= (b >>> i & 1) * a; } return z; }
    private static int[] generator(int degree) {
        int[] g = new int[degree]; g[degree - 1] = 1; int root = 1;
        for (int i = 0; i < degree; i++) { for (int j = 0; j < degree; j++) { g[j] = multiply(g[j], root); if (j + 1 < degree) g[j] ^= g[j + 1]; } root = multiply(root, 2); }
        return g;
    }
    private static byte[] remainder(byte[] data, int[] g) {
        byte[] r = new byte[g.length];
        for (byte b : data) { int f = (b ^ r[0]) & 255; System.arraycopy(r, 1, r, 0, r.length - 1); r[r.length - 1] = 0; for (int i = 0; i < r.length; i++) r[i] ^= (byte) multiply(g[i], f); }
        return r;
    }

    private void set(int x, int y, boolean on) { dark[y][x] = on; fixed[y][x] = true; }
    private void patterns() {
        for (int i = 0; i < size; i++) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0); }
        finder(3, 3); finder(size - 4, 3); finder(3, size - 4);
        int[] at = alignment();
        for (int i = 0; i < at.length; i++) for (int j = 0; j < at.length; j++) {
            if (i == 0 && j == 0 || i == 0 && j == at.length - 1 || i == at.length - 1 && j == 0) continue;
            for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++) set(at[i] + dx, at[j] + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
        }
        format(0);
        if (version >= 7) {
            int r = version;
            for (int i = 0; i < 12; i++) r = r << 1 ^ (r >>> 11) * 0x1F25;
            int all = version << 12 | r;
            for (int i = 0; i < 18; i++) { boolean on = (all >> i & 1) != 0; int a = size - 11 + i % 3, b = i / 3; set(a, b, on); set(b, a, on); }
        }
    }
    private void finder(int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) for (int dx = -4; dx <= 4; dx++) {
            int d = Math.max(Math.abs(dx), Math.abs(dy)), x = cx + dx, y = cy + dy;
            if (x >= 0 && x < size && y >= 0 && y < size) set(x, y, d != 2 && d != 4);
        }
    }
    private int[] alignment() {
        if (version == 1) return new int[0];
        int n = version / 7 + 2, step = (version * 8 + n * 3 + 5) / (n * 4 - 4) * 2;
        int[] out = new int[n]; out[0] = 6;
        for (int i = n - 1, pos = size - 7; i >= 1; i--, pos -= step) out[i] = pos;
        return out;
    }
    private void format(int mask) {
        int data = LEVEL_BITS[level] << 3 | mask, r = data;
        for (int i = 0; i < 10; i++) r = r << 1 ^ (r >>> 9) * 0x537;
        int all = (data << 10 | r) ^ 0x5412;
        for (int i = 0; i <= 5; i++) set(8, i, bit(all, i));
        set(8, 7, bit(all, 6)); set(8, 8, bit(all, 7)); set(7, 8, bit(all, 8));
        for (int i = 9; i < 15; i++) set(14 - i, 8, bit(all, i));
        for (int i = 0; i < 8; i++) set(size - 1 - i, 8, bit(all, i));
        for (int i = 8; i < 15; i++) set(8, size - 15 + i, bit(all, i));
        set(8, size - 8, true);
    }
    private static boolean bit(int v, int i) { return (v >> i & 1) != 0; }

    private void place(byte[] words) {
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int v = 0; v < size; v++) for (int j = 0; j < 2; j++) {
                int x = right - j, y = (right + 1 & 2) == 0 ? size - 1 - v : v;
                if (!fixed[y][x] && i < words.length * 8) { dark[y][x] = (words[i / 8] >> 7 - i % 8 & 1) != 0; i++; }
            }
        }
    }
    private void mask(int m) {
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            if (fixed[y][x]) continue;
            boolean flip;
            switch (m) {
                case 0: flip = (x + y) % 2 == 0; break;
                case 1: flip = y % 2 == 0; break;
                case 2: flip = x % 3 == 0; break;
                case 3: flip = (x + y) % 3 == 0; break;
                case 4: flip = (x / 3 + y / 2) % 2 == 0; break;
                case 5: flip = x * y % 2 + x * y % 3 == 0; break;
                case 6: flip = (x * y % 2 + x * y % 3) % 2 == 0; break;
                default: flip = ((x + y) % 2 + x * y % 3) % 2 == 0;
            }
            dark[y][x] ^= flip;
        }
    }
    private int penalty() {
        int p = 0, total = 0;
        for (int turn = 0; turn < 2; turn++) for (int a = 0; a < size; a++) {
            int run = 0, history = 0; boolean last = false;
            for (int b = 0; b < size; b++) {
                boolean on = turn == 0 ? dark[a][b] : dark[b][a];
                run = b > 0 && on == last ? run + 1 : 1; last = on;
                if (run == 5) p += 3; else if (run > 5) p++;
                history = (history << 1 | (on ? 1 : 0)) & 0x7FF;
                if (b >= 10 && (history == 0x5D0 || history == 0x05D)) p += 40;
                if (turn == 0) { if (on) total++; if (a > 0 && b > 0 && on == dark[a - 1][b] && on == dark[a][b - 1] && on == dark[a - 1][b - 1]) p += 3; }
            }
        }
        return p + Math.abs(total * 20 - size * size * 10) / (size * size) * 10;
    }
}
