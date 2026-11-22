package com.arka.assistant;

/**
 * Heed wake-word preprocessing + gate + trigger logic. Pure Java (no Android classes) so it can be
 * tested on a desktop JVM against the reference JS implementation (Apache-2.0, Heed wake word).
 * Port of examples/inference_browser/preprocessing.js and wakeword.js.
 */
public final class HeedDetector {
    private static final int N_FFT = HeedConsts.N_FFT;
    private static final int WIN = HeedConsts.WIN_LENGTH;
    private static final int HOP = HeedConsts.HOP;
    private static final int N_MELS = HeedConsts.N_MELS;
    private static final int N_FRAMES = HeedConsts.N_FRAMES;
    private static final int N_BINS = HeedConsts.N_BINS;
    private static final int WINDOW_SAMPLES = HeedConsts.SAMPLE_RATE; // 1 second

    // ---- biquad cascade state (Direct Form II Transposed) ----
    private final double[][] s1 = new double[3][];
    private final double[][] s2 = new double[3][];
    private final boolean[] inited = new boolean[3];

    private final float[] filteredBuffer = new float[WINDOW_SAMPLES];
    private final float[] melBuffer = new float[N_MELS * N_FRAMES];
    private final float[] output = new float[N_MELS * N_FRAMES];
    private int pendingSamples = 0;
    private boolean initialized = false;

    private final double[] window = new double[N_FFT];
    private final double[] re = new double[N_FFT];
    private final double[] im = new double[N_FFT];
    private final double[] spec = new double[N_BINS];
    private double[] tmp = new double[WINDOW_SAMPLES];

    private static final int[] REV = new int[N_FFT];
    private static final double[] COS = new double[N_FFT >> 1];
    private static final double[] SIN = new double[N_FFT >> 1];

    static {
        int log2 = Integer.numberOfTrailingZeros(N_FFT);
        for (int i = 0; i < N_FFT; i++) {
            int x = i, y = 0;
            for (int j = 0; j < log2; j++) { y = (y << 1) | (x & 1); x >>= 1; }
            REV[i] = y;
        }
        for (int k = 0; k < (N_FFT >> 1); k++) {
            double a = (-2 * Math.PI * k) / N_FFT;
            COS[k] = Math.cos(a);
            SIN[k] = Math.sin(a);
        }
    }

    // ---- trigger state ----
    private final float threshold;
    private final int consecutiveFrames;
    private final double refractorySeconds;
    private final double rmsThresholdDbfs;
    private final double voiceBandMinFraction;
    private int aboveCount = 0;
    private long lastTriggerNanos = Long.MIN_VALUE;

    // last gate diagnostics
    public double lastRmsDbfs = Double.NEGATIVE_INFINITY;
    public double lastBandFrac = 0;

    public HeedDetector(float threshold, int consecutiveFrames, double refractorySeconds,
                        double rmsThresholdDbfs, double voiceBandMinFraction) {
        this.threshold = threshold;
        this.consecutiveFrames = consecutiveFrames;
        this.refractorySeconds = refractorySeconds;
        this.rmsThresholdDbfs = rmsThresholdDbfs;
        this.voiceBandMinFraction = voiceBandMinFraction;
        int off = (N_FFT - WIN) >> 1; // torch centres win_length inside n_fft
        for (int n = 0; n < WIN; n++) window[off + n] = HeedConsts.HANN[n];
        for (int st = 0; st < 3; st++) {
            s1[st] = new double[HeedConsts.SOS[st].length];
            s2[st] = new double[HeedConsts.SOS[st].length];
        }
    }

    public void reset() {
        for (int st = 0; st < 3; st++) {
            java.util.Arrays.fill(s1[st], 0);
            java.util.Arrays.fill(s2[st], 0);
            inited[st] = false;
        }
        java.util.Arrays.fill(filteredBuffer, 0f);
        java.util.Arrays.fill(melBuffer, 0f);
        pendingSamples = 0;
        initialized = false;
        aboveCount = 0;
        lastTriggerNanos = Long.MIN_VALUE;
    }

    /** Filter a chunk of audio in [-1, 1] and append it to the 1-second ring buffer. */
    public void ingest(float[] chunk, int n) {
        if (n <= 0) return;
        if (tmp.length < n) tmp = new double[n];
        for (int i = 0; i < n; i++) tmp[i] = chunk[i];
        process(tmp, n);
        if (n >= WINDOW_SAMPLES) {
            int start = n - WINDOW_SAMPLES;
            for (int i = 0; i < WINDOW_SAMPLES; i++) filteredBuffer[i] = (float) tmp[start + i];
            pendingSamples = WINDOW_SAMPLES;
        } else {
            System.arraycopy(filteredBuffer, n, filteredBuffer, 0, WINDOW_SAMPLES - n);
            for (int i = 0; i < n; i++) filteredBuffer[WINDOW_SAMPLES - n + i] = (float) tmp[i];
            pendingSamples = Math.min(WINDOW_SAMPLES, pendingSamples + n);
        }
    }

    /** Same as ingest, from 16-bit PCM samples. */
    public void ingestPcm16(short[] pcm, int n, float[] scratch) {
        for (int i = 0; i < n; i++) scratch[i] = pcm[i] / 32768f;
        ingest(scratch, n);
    }

    private void process(double[] x, int len) {
        for (int st = 0; st < 3; st++) {
            double[][] secs = HeedConsts.SOS[st];
            if (!inited[st]) {
                double x0 = x[0];
                for (int s = 0; s < secs.length; s++) {
                    s1[st][s] = HeedConsts.ZI[st][s][0] * x0;
                    s2[st][s] = HeedConsts.ZI[st][s][1] * x0;
                }
                inited[st] = true;
            }
            for (int s = 0; s < secs.length; s++) {
                double b0 = secs[s][0], b1 = secs[s][1], b2 = secs[s][2], a1 = secs[s][3], a2 = secs[s][4];
                double z1 = s1[st][s], z2 = s2[st][s];
                for (int i = 0; i < len; i++) {
                    double xi = x[i];
                    double y = b0 * xi + z1;
                    z1 = b1 * xi + z2 - a1 * y;
                    z2 = b2 * xi - a2 * y;
                    x[i] = y;
                }
                s1[st][s] = z1;
                s2[st][s] = z2;
            }
        }
    }

    /** RMS + voice-band energy gate on the filtered 1 s window. True means: run the model. */
    public boolean gatePass() {
        double sumSq = 0;
        for (int i = 0; i < WINDOW_SAMPLES; i++) { double v = filteredBuffer[i]; sumSq += v * v; }
        double rms = Math.sqrt(sumSq / WINDOW_SAMPLES);
        lastRmsDbfs = rms < 1e-9 ? Double.NEGATIVE_INFINITY : 20 * Math.log10(rms);
        if (lastRmsDbfs < rmsThresholdDbfs) { lastBandFrac = 0; return false; }
        double aLp = 0.936; // one-pole low-pass at about 7 kHz
        double y = 0, bandSumSq = 0;
        for (int i = 0; i < WINDOW_SAMPLES; i++) {
            y = y + aLp * (filteredBuffer[i] - y);
            bandSumSq += y * y;
        }
        lastBandFrac = bandSumSq / (sumSq + 1e-12);
        return lastBandFrac >= voiceBandMinFraction;
    }

    /** Called when the gate blocks a frame (silence): resets the consecutive counter. */
    public void onGated() { aboveCount = 0; }

    /** Log-mel + CMN features, shape [1, 40, 101] flattened bin-major (4040 floats). */
    public float[] computeMel() {
        int nAdvance = Math.min(N_FRAMES, pendingSamples / HOP);
        pendingSamples -= nAdvance * HOP;
        if (!initialized || nAdvance >= N_FRAMES - 3) {
            for (int i = 0; i < N_FRAMES; i++) computeFrame(i);
            initialized = true;
        } else if (nAdvance > 0) {
            for (int mi = 0; mi < N_MELS; mi++) {
                int base = mi * N_FRAMES;
                System.arraycopy(melBuffer, base + nAdvance, melBuffer, base, N_FRAMES - nAdvance);
            }
            computeFrame(0);
            computeFrame(1);
            int rStart = N_FRAMES - nAdvance - 2;
            if (rStart < 2) rStart = 2;
            for (int i = rStart; i < N_FRAMES; i++) computeFrame(i);
        }
        for (int mi = 0; mi < N_MELS; mi++) {
            int base = mi * N_FRAMES;
            float sum = 0f;
            for (int f = 0; f < N_FRAMES; f++) sum += melBuffer[base + f];
            float mean = sum / N_FRAMES;
            for (int f = 0; f < N_FRAMES; f++) output[base + f] = melBuffer[base + f] - mean;
        }
        return output;
    }

    private void computeFrame(int i) {
        int lo = i * HOP - (N_FFT >> 1);
        for (int n = 0; n < N_FFT; n++) {
            int s = lo + n;
            if (s < 0) s = -s;
            else if (s >= WINDOW_SAMPLES) s = 2 * (WINDOW_SAMPLES - 1) - s;
            if (s < 0) s = 0; else if (s >= WINDOW_SAMPLES) s = WINDOW_SAMPLES - 1;
            re[n] = filteredBuffer[s] * window[n];
            im[n] = 0;
        }
        fft();
        for (int k = 0; k < N_BINS; k++) spec[k] = re[k] * re[k] + im[k] * im[k];
        for (int mi = 0; mi < N_MELS; mi++) {
            double acc = 0;
            int[] bins = HeedConsts.MEL_BIN[mi];
            double[] w = HeedConsts.MEL_W[mi];
            for (int p = 0; p < bins.length; p++) acc += w[p] * spec[bins[p]];
            melBuffer[mi * N_FRAMES + i] = (float) Math.log(acc > 1e-9 ? acc : 1e-9);
        }
    }

    private void fft() {
        final int n = N_FFT;
        for (int i = 0; i < n; i++) {
            int j = REV[i];
            if (j > i) {
                double tr = re[i]; re[i] = re[j]; re[j] = tr;
                double ti = im[i]; im[i] = im[j]; im[j] = ti;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            int half = len >> 1;
            int step = n / len;
            for (int i = 0; i < n; i += len) {
                int tw = 0;
                for (int k = 0; k < half; k++) {
                    double wr = COS[tw], wi = SIN[tw];
                    int a = i + k, b = a + half;
                    double xr = re[b] * wr - im[b] * wi;
                    double xi = re[b] * wi + im[b] * wr;
                    re[b] = re[a] - xr; im[b] = im[a] - xi;
                    re[a] += xr;        im[a] += xi;
                    tw += step;
                }
            }
        }
    }

    public static float sigmoid(float logit) { return (float) (1.0 / (1.0 + Math.exp(-logit))); }

    /** Feed the model probability. Returns true when the wake word triggers. */
    public boolean onProbability(float prob, long nowNanos) {
        if (prob > threshold) aboveCount++; else aboveCount = 0;
        boolean ready = lastTriggerNanos == Long.MIN_VALUE
                || (nowNanos - lastTriggerNanos) / 1e9 > refractorySeconds;
        if (aboveCount >= consecutiveFrames && ready) {
            lastTriggerNanos = nowNanos;
            aboveCount = 0;
            return true;
        }
        return false;
    }
}
