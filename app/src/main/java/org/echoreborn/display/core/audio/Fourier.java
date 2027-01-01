package org.echoreborn.display.core.audio;

/** An in-place Fourier transform of a power-of-two length. Not for two threads at once. */
final class Fourier {
    final int size;
    private final float[] cos, sin;
    private final int[] swap;

    Fourier(int size) {
        if (Integer.bitCount(size) != 1 || size < 2) throw new IllegalArgumentException();
        this.size = size; cos = new float[size / 2]; sin = new float[size / 2]; swap = new int[size];
        for (int i = 0; i < size / 2; i++) { cos[i] = (float) Math.cos(2 * Math.PI * i / size); sin[i] = (float) Math.sin(2 * Math.PI * i / size); }
        int shift = 32 - Integer.numberOfTrailingZeros(size);
        for (int i = 0; i < size; i++) swap[i] = Integer.reverse(i) >>> shift;
    }
    void forward(float[] re, float[] im) { run(re, im, -1); }
    void inverse(float[] re, float[] im) {
        run(re, im, 1);
        float scale = 1f / size;
        for (int i = 0; i < size; i++) { re[i] *= scale; im[i] *= scale; }
    }
    private void run(float[] re, float[] im, int sign) {
        for (int i = 0; i < size; i++) {
            int j = swap[i];
            if (j > i) { float t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
        }
        for (int half = 1, step = size / 2; half < size; half *= 2, step /= 2) {
            for (int k = 0; k < half; k++) {
                float c = cos[k * step], s = sign * sin[k * step];
                for (int i = k; i < size; i += 2 * half) {
                    int j = i + half;
                    float a = re[j] * c - im[j] * s, b = re[j] * s + im[j] * c;
                    re[j] = re[i] - a; im[j] = im[i] - b; re[i] += a; im[i] += b;
                }
            }
        }
    }
}
