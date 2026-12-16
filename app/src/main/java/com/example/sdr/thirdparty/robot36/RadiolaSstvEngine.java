package com.example.sdr.thirdparty.robot36;

import java.util.Arrays;

/** Radiola adapter. Owns all mutable DSP state on the caller's decoding thread. */
public final class RadiolaSstvEngine {
    private final PixelBuffer image = new PixelBuffer(800, 616);
    private final Decoder decoder;
    private final float[] block;
    private int used;
    private long frameSequence;

    public RadiolaSstvEngine(int rate, String mode) {
        if (rate < 6000 || rate > 96000) throw new IllegalArgumentException("Unsupported SSTV audio rate");
        decoder = new Decoder(new PixelBuffer(800, 32), image, "Raw", rate);
        decoder.setMode(mode);
        block = new float[rate / 50];
    }

    public void process(short[] samples, int offset, int count, int channels) {
        if ((channels != 1 && channels != 2) || offset < 0 || count < 0 ||
                count > samples.length - offset || count % channels != 0 || offset % channels != 0)
            throw new IllegalArgumentException("Invalid SSTV PCM range");
        for (int i = offset; i < offset + count; i += channels) {
            block[used++] = channels == 1 ? samples[i] / 32768f :
                    (samples[i] + (int) samples[i + 1]) / 65536f;
            if (used == block.length) {
                int previousLine = image.line;
                decoder.process(block, 0); // The upstream core overwrites its float input.
                if (image.line == 0 && previousLine != 0) {
                    ++frameSequence;
                    Arrays.fill(image.pixels, 0xff000000);
                }
                used = 0;
            }
        }
    }

    public int getWidth() { return image.width; }
    public int getHeight() { return image.height; }
    public int getLines() { return image.line; }
    public long getFrameSequence() { return frameSequence; }
    public String getMode() { return decoder.currentMode.getName(); }
    /** The reader must consume the active rectangle synchronously and never retain the buffer. */
    public <T> T readPixels(java.util.function.Function<int[], T> reader) {
        return reader.apply(image.pixels);
    }

    public int[] copyPixels() { return Arrays.copyOf(image.pixels, image.width * image.height); }
}
