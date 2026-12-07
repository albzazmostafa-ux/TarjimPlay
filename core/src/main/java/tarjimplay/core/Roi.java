package tarjimplay.core;

/**
 * A rectangle given as fractions of the frame (0..1). Used to read only the area where subtitles
 * appear, which is faster and gives cleaner text than reading the whole picture.
 */
public final class Roi {
    /** Same default area the original app uses: bottom part of the screen. */
    public static final Roi SUBTITLE_DEFAULT = new Roi(0.10, 0.72, 0.90, 0.95);

    /** Reading-area presets: 0 = bottom (default), 1 = top, 2 = whole screen. */
    public static final Roi TOP = new Roi(0.10, 0.04, 0.90, 0.27);
    public static final Roi FULL = new Roi(0.0, 0.0, 1.0, 1.0);

    public final double left;
    public final double top;
    public final double right;
    public final double bottom;

    private Roi(double left, double top, double right, double bottom) {
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
    }

    public static Roi preset(int index) {
        if (index == 1) return TOP;
        if (index == 2) return FULL;
        return SUBTITLE_DEFAULT;
    }

    /** Returns the given area, or the default area if it is empty, inverted, or outside 0..1. */
    public static Roi ofOrDefault(double left, double top, double right, double bottom) {
        boolean inRange = left >= 0 && top >= 0 && right <= 1 && bottom <= 1;
        boolean valid = inRange && right - left >= 0.05 && bottom - top >= 0.02;
        return valid ? new Roi(left, top, right, bottom) : SUBTITLE_DEFAULT;
    }

    /** Returns {x, y, width, height} in pixels for a frame of the given size, always inside the frame. */
    public int[] toPixels(int frameWidth, int frameHeight) {
        if (frameWidth <= 0 || frameHeight <= 0) throw new IllegalArgumentException("empty frame");
        int x = clamp((int) Math.round(left * frameWidth), 0, frameWidth - 1);
        int y = clamp((int) Math.round(top * frameHeight), 0, frameHeight - 1);
        int x2 = clamp((int) Math.round(right * frameWidth), x + 1, frameWidth);
        int y2 = clamp((int) Math.round(bottom * frameHeight), y + 1, frameHeight);
        return new int[] {x, y, x2 - x, y2 - y};
    }

    /** Converts a box measured inside this area (0..1 of the cropped picture) to the whole frame (0..1). */
    public NormBox toFrame(NormBox inside) {
        double w = right - left;
        double h = bottom - top;
        return new NormBox(left + inside.left * w, top + inside.top * h,
                left + inside.right * w, top + inside.bottom * h);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
