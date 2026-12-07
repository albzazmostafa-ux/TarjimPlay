package tarjimplay.core;

/** A rectangle in fractions (0..1) of a frame or screen. */
public final class NormBox {
    public final double left;
    public final double top;
    public final double right;
    public final double bottom;

    public NormBox(double left, double top, double right, double bottom) {
        double l = clamp01(Math.min(left, right));
        double r = clamp01(Math.max(left, right));
        double t = clamp01(Math.min(top, bottom));
        double b = clamp01(Math.max(top, bottom));
        this.left = l;
        this.right = r;
        this.top = t;
        this.bottom = b;
    }

    public NormBox union(NormBox other) {
        return new NormBox(
                Math.min(left, other.left), Math.min(top, other.top),
                Math.max(right, other.right), Math.max(bottom, other.bottom));
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }
}
