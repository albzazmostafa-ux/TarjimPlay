package tarjimplay.core;

/**
 * The rectangle where the Arabic translation is drawn, in percent of the screen.
 * It is always kept inside the screen and never smaller than a readable minimum,
 * whatever the user types in the settings.
 */
public final class SubtitleArea {
    public static final int MIN_WIDTH = 10;
    public static final int MIN_HEIGHT = 5;

    /** Narrow bar near the bottom edge (default). */
    public static final SubtitleArea BAR_BOTTOM = new SubtitleArea(10, 80, 80, 14);
    /** Narrow bar near the top edge. */
    public static final SubtitleArea BAR_TOP = new SubtitleArea(10, 4, 80, 14);
    /** Same place as the default reading area, so the Arabic text covers the English subtitle. */
    public static final SubtitleArea COVER_ENGLISH = new SubtitleArea(10, 72, 80, 23);
    /** The whole screen. */
    public static final SubtitleArea FULL_SCREEN = new SubtitleArea(0, 0, 100, 100);

    public final int left;
    public final int top;
    public final int width;
    public final int height;

    private SubtitleArea(int left, int top, int width, int height) {
        this.left = left;
        this.top = top;
        this.width = width;
        this.height = height;
    }

    /** Builds an area from any numbers, adjusting them so the rectangle fits the screen. */
    public static SubtitleArea of(int left, int top, int width, int height) {
        int w = clamp(width, MIN_WIDTH, 100);
        int l = clamp(left, 0, 100 - w);
        int h = clamp(height, MIN_HEIGHT, 100);
        int t = clamp(top, 0, 100 - h);
        return new SubtitleArea(l, t, w, h);
    }

    /** The area that covers the reading area chosen in Roi.preset(index). */
    public static SubtitleArea coverFor(int roiPreset) {
        if (roiPreset == 1) return of(10, 4, 80, 23);
        if (roiPreset == 2) return FULL_SCREEN;
        return COVER_ENGLISH;
    }

    /** Returns {x, y, width, height} in pixels for a screen of the given size. */
    public int[] toPixels(int screenWidth, int screenHeight) {
        if (screenWidth <= 0 || screenHeight <= 0) throw new IllegalArgumentException("empty screen");
        int x = (int) Math.round(left * screenWidth / 100.0);
        int y = (int) Math.round(top * screenHeight / 100.0);
        int w = Math.max(1, Math.min(screenWidth - x, (int) Math.round(width * screenWidth / 100.0)));
        int h = Math.max(1, Math.min(screenHeight - y, (int) Math.round(height * screenHeight / 100.0)));
        return new int[] {x, y, w, h};
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
