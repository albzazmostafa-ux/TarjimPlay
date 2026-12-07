package tarjimplay.core;

/**
 * Decides where the Arabic subtitle box goes on the screen.
 * FIXED keeps it at a place chosen by the user. COVER, ABOVE and BELOW follow the original (English)
 * subtitle that was read from the picture: on top of it, just above it, or just below it.
 * Same placement idea as the original TV client. All values are fractions of the screen size.
 */
public final class SubtitleLayout {
    public enum Mode { FIXED, COVER, ABOVE, BELOW }

    public enum Anchor { TOP, MIDDLE, BOTTOM }

    public static final class Spec {
        public final Anchor anchor;
        public final double marginLeft;
        public final double marginRight;
        public final double marginTop;
        public final double marginBottom;
        /** Smallest height of the box (0 = none). */
        public final double minHeight;
        /** Fixed height of the box (0 = as tall as the text needs). */
        public final double height;
        /** True when the box must hide what is under it (cover mode). */
        public final boolean opaque;

        Spec(Anchor anchor, double marginLeft, double marginRight, double marginTop, double marginBottom,
             double minHeight, double height, boolean opaque) {
            this.anchor = anchor;
            this.marginLeft = marginLeft;
            this.marginRight = marginRight;
            this.marginTop = marginTop;
            this.marginBottom = marginBottom;
            this.minHeight = minHeight;
            this.height = height;
            this.opaque = opaque;
        }
    }

    private static final double GAP = 0.015;
    private static final double COVER_PAD_X = 0.02;
    private static final double COVER_PAD_Y = 0.015;

    private SubtitleLayout() {}

    /**
     * @param source  where the original subtitle is on the screen, or null if unknown
     * @param anchor  for FIXED: top, middle or bottom of the screen
     * @param offset  for FIXED: distance from the top or bottom edge (0..0.45)
     * @param width   box width (0.3..1.0). 1.0 with height 1.0 fills the whole screen
     * @param height  box height (0 = automatic, otherwise 0.1..1.0)
     */
    public static Spec compute(Mode mode, NormBox source, Anchor anchor, double offset, double width, double height) {
        double w = clamp(width, 0.3, 1.0);
        double h = height <= 0 ? 0 : clamp(height, 0.1, 1.0);
        double off = clamp(offset, 0.0, 0.45);
        double side = (1.0 - w) / 2.0;

        if (mode == null || mode == Mode.FIXED || source == null) {
            Anchor a = anchor == null ? Anchor.BOTTOM : anchor;
            double top = a == Anchor.TOP ? off : 0;
            double bottom = a == Anchor.BOTTOM ? off : 0;
            return new Spec(a, side, side, top, bottom, 0, h, false);
        }

        Mode m = mode;
        // No room on that side of the screen: use the other side.
        if (m == Mode.BELOW && source.bottom > 0.88) m = Mode.ABOVE;
        if (m == Mode.ABOVE && source.top < 0.12) m = Mode.BELOW;

        switch (m) {
            case ABOVE: {
                double bottom = clamp(1.0 - source.top + GAP, 0.05, 0.94);
                return new Spec(Anchor.BOTTOM, side, side, 0, bottom, 0, 0, false);
            }
            case BELOW: {
                double top = clamp(source.bottom + GAP, 0.05, 0.94);
                return new Spec(Anchor.TOP, side, side, top, 0, 0, 0, false);
            }
            default: { // COVER
                double left = Math.max(0.01, source.left - COVER_PAD_X);
                double rightEdge = Math.min(0.99, source.right + COVER_PAD_X);
                double top = Math.max(0.01, source.top - COVER_PAD_Y);
                double bottomEdge = Math.min(0.99, source.bottom + COVER_PAD_Y);
                return new Spec(Anchor.TOP, left, 1.0 - rightEdge, top, 0, bottomEdge - top, 0, true);
            }
        }
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
