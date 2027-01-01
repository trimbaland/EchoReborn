package org.echoreborn.display.core.wake;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * The small trained part of the wake detector: reads the last {@link #frames}
 * speech embeddings (80 ms each) and returns how sure it is that "Oye Pepe",
 * "Hey Pepe" or "Hola Pepe" has just finished. A shared layer summarises each
 * frame, then two layers judge them in order. Plain Java, well under a
 * millisecond per frame; trained by tools/wake/train.
 */
public final class WakeHead {
    public static final int SIZE = 96;
    private static final int MAGIC = 0x32504550; // "PEP2", little endian

    public final int frames;
    /** Thresholds for low, balanced and high sensitivity, measured on held-out audio. */
    private final float[] thresholds = new float[3];
    private final int inner, hidden;
    private final float[] mean, scale, frameW, frameB, hiddenW, hiddenB, outW;
    private final float outB;
    /** Which summaries each hidden value reads. In a head joined from several, each reads only its own part. */
    private final int[] from, to;
    /** Per-frame summaries kept in a ring, so each new frame is only computed once. */
    private final float[] ring;
    private int newest;

    public WakeHead(byte[] file) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        if (file.length < 28 || b.getInt() != MAGIC) throw new IOException("Invalid wake model");
        frames = b.getInt(); inner = b.getInt(); hidden = b.getInt();
        if (frames < 4 || frames > 40 || inner < 1 || inner > 128 || hidden < 1 || hidden > 256) throw new IOException("Invalid wake model shape");
        for (int i = 0; i < 3; i++) thresholds[i] = b.getFloat();
        int floats = 2 * SIZE + SIZE * inner + inner + frames * inner * hidden + hidden + hidden + 1;
        if (b.remaining() != floats * 4) throw new IOException("Invalid wake model length");
        mean = take(b, SIZE); scale = take(b, SIZE);
        frameW = take(b, SIZE * inner); frameB = take(b, inner);
        float[] w = take(b, frames * inner * hidden); hiddenB = take(b, hidden);
        outW = take(b, hidden); outB = b.getFloat();
        // Turned round, so that the weights of one hidden value lie together: the Echo's memory is slow.
        int reads = frames * inner; hiddenW = new float[w.length]; from = new int[hidden]; to = new int[hidden];
        for (int k = 0; k < hidden; k++) {
            from[k] = inner;
            for (int i = 0; i < reads; i++) if ((hiddenW[k * reads + i] = w[i * hidden + k]) != 0) { from[k] = Math.min(from[k], i % inner); to[k] = Math.max(to[k], i % inner + 1); }
        }
        ring = new float[frames * inner];
    }
    private static float[] take(ByteBuffer b, int n) { float[] a = new float[n]; b.asFloatBuffer().get(a); b.position(b.position() + 4 * n); return a; }

    /** 0 low, 1 balanced, 2 high. */
    public float threshold(int sensitivity) { return thresholds[Math.max(0, Math.min(2, sensitivity))]; }

    /** Adds one 96-value embedding and returns the current confidence, 0-1. */
    public float accept(float[] embedding) {
        newest = (newest + 1) % frames;
        for (int j = 0; j < inner; j++) {
            float sum = frameB[j];
            for (int i = 0; i < SIZE; i++) sum += (embedding[i] - mean[i]) * scale[i] * frameW[i * inner + j];
            ring[newest * inner + j] = Math.max(0, sum);
        }
        float z = outB;
        for (int k = 0; k < hidden; k++) {
            float sum = hiddenB[k];
            for (int f = 0; f < frames; f++) { // oldest first
                int at = ((newest + 1 + f) % frames) * inner, w = (k * frames + f) * inner;
                for (int j = from[k]; j < to[k]; j++) sum += ring[at + j] * hiddenW[w + j];
            }
            if (sum > 0) z += sum * outW[k];
        }
        return (float) (1 / (1 + Math.exp(-z)));
    }

    /** A copy of the current history, to return to a known quiet state later. */
    public float[] snapshot() { float[] s = new float[ring.length]; for (int f = 0; f < frames; f++) System.arraycopy(ring, ((newest + 1 + f) % frames) * inner, s, f * inner, inner); return s; }
    public void restore(float[] snapshot) { System.arraycopy(snapshot, 0, ring, 0, ring.length); newest = frames - 1; }
}
