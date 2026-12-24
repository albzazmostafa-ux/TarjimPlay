package tarjimplay.app.capture.shizuku;

/** Minimal Shizuku UserService interface for a one-shot screen-capture diagnostic. */
interface IShizukuShellService {
    String captureScreen(String absolutePngPath);
}
