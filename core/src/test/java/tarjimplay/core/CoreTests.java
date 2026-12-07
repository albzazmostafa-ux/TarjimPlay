package tarjimplay.core;

import java.util.Optional;

public final class CoreTests {
    static int passed = 0;

    static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAILED: " + name);
        passed++;
        System.out.println("ok  " + name);
    }

    public static void main(String[] args) {
        // ArabicText
        check(ArabicText.containsArabic("مرحبا"), "detects Arabic letters");
        check(!ArabicText.containsArabic("Press X to jump"), "no false Arabic on Latin");
        check(ArabicText.isMostlyArabic("مرحبا 42 Press"), "mostly Arabic with digits");
        check(!ArabicText.isMostlyArabic("Press X to jump, مرحبا"), "mostly Latin is not mostly Arabic");
        check(ArabicText.stripTashkeel("مَرْحَبًا").equals("مرحبا"), "strips tashkeel");
        check(ArabicText.rtlSafe("مرحبا").charAt(0) == '\u200F', "adds RLM to Arabic text");
        check(ArabicText.rtlSafe("Hello").equals("Hello"), "leaves pure Latin unchanged");

        // TranslationMemory
        TranslationMemory tm = new TranslationMemory();
        tm.put("Press X to jump.", "اضغط X للقفز");
        tm.put("Save Game", "حفظ اللعبة");
        check(tm.lookup("press  x to JUMP").isPresent(), "exact lookup ignores case, spacing, edge punctuation");
        check(tm.lookup("press x to jump").orElse("").equals("اضغط X للقفز"), "exact lookup returns translation");
        check(tm.lookup("Load Game").isEmpty(), "unknown line is a miss");
        check(tm.fuzzyLookup("Press X to jump!!", 0.6).isPresent(), "fuzzy hit on near-identical line");
        check(tm.fuzzyLookup("Save Game Now Please", 0.8).isEmpty(), "fuzzy miss below threshold");
        check(tm.size() == 2, "size counts unique keys");
        tm.put("   ", "x");
        check(tm.size() == 2, "empty source is ignored");

        // SubtitleScheduler
        SubtitleScheduler s = new SubtitleScheduler(1000, 4000, 60, 300);
        check(s.offer("Press X to jump", 0), "first line accepted");
        check(!s.offer("Press X to jump", 100), "identical line within repeat window dropped");
        check(!s.offer("press x to jump", 200), "case and spacing variant treated as repeat");
        check(s.visibleAt(500).isPresent(), "line visible while duration runs");
        check(s.visibleAt(5000).isEmpty(), "line expires after duration");
        check(s.offer("Press X to jump", 1000), "same line after window reappears as new subtitle");
        check(!s.offer("", 1100), "blank OCR output ignored");
        check(s.durationFor("ab") == 1000, "short text uses minimum duration");
        check(s.durationFor("x".repeat(200)) == 4000, "long text capped at maximum duration");

        // RegistrationInput
        check(RegistrationInput.parsePin("12345678").orElse(-1) == 12345678, "pin: 8 digits accepted");
        check(RegistrationInput.parsePin(" 12345678 ").isPresent(), "pin: surrounding spaces ignored");
        check(RegistrationInput.parsePin("\u0661\u0662\u0663\u0664\u0665\u0666\u0667\u0668").orElse(-1) == 12345678, "pin: Arabic-Indic digits accepted");
        check(RegistrationInput.parsePin("1234567").isEmpty(), "pin: 7 digits rejected");
        check(RegistrationInput.parsePin("123456789").isEmpty(), "pin: 9 digits rejected");
        check(RegistrationInput.parsePin("1234abcd").isEmpty(), "pin: letters rejected");
        check(RegistrationInput.parsePin(null).isEmpty(), "pin: null rejected");
        check(RegistrationInput.parsePin("00000012").orElse(-1) == 12, "pin: leading zeros kept as number");
        check("AbCdEfGh1234".equals(RegistrationInput.cleanAccountId(" AbCd\nEfGh1234 ")), "account id: whitespace removed");
        check(RegistrationInput.cleanAccountId("abc+/9==") != null, "account id: base64 symbols accepted");
        check(RegistrationInput.cleanAccountId("abc$def") == null, "account id: invalid character rejected");
        check(RegistrationInput.cleanAccountId("   ") == null, "account id: blank rejected");
        check(RegistrationInput.isIpv4("192.168.1.20"), "ip: valid address");
        check(!RegistrationInput.isIpv4("192.168.1"), "ip: 3 parts rejected");
        check(!RegistrationInput.isIpv4("192.168.1.256"), "ip: 256 rejected");
        check(!RegistrationInput.isIpv4("192.168.1.x"), "ip: letters rejected");
        check(!RegistrationInput.isIpv4("192.168..1"), "ip: empty part rejected");

        // Roi
        int[] px = Roi.SUBTITLE_DEFAULT.toPixels(1280, 720);
        check(px[0] == 128 && px[1] == 518 && px[2] == 1024 && px[3] == 166, "roi: default area on 1280x720");
        check(Roi.ofOrDefault(0.9, 0.5, 0.1, 0.6) == Roi.SUBTITLE_DEFAULT, "roi: inverted area falls back to default");
        check(Roi.ofOrDefault(-0.1, 0.5, 0.5, 0.6) == Roi.SUBTITLE_DEFAULT, "roi: out-of-range area falls back to default");
        Roi custom = Roi.ofOrDefault(0.0, 0.0, 1.0, 1.0);
        int[] full = custom.toPixels(640, 360);
        check(full[0] == 0 && full[1] == 0 && full[2] == 640 && full[3] == 360, "roi: full frame");
        int[] tiny = Roi.ofOrDefault(0.5, 0.5, 0.6, 0.6).toPixels(1, 1);
        check(tiny[2] >= 1 && tiny[3] >= 1, "roi: never returns an empty rectangle");

        // StableTextGate
        StableTextGate gate = new StableTextGate(2, 1500);
        check(!gate.offer("Hello there", 0), "gate: first sighting waits");
        check(gate.offer("hello  THERE", 500), "gate: second sighting (case/space variant) passes");
        check(!gate.offer("Hello there", 1000), "gate: third sighting does not pass again");
        check(!gate.offer("Hello there", 4000), "gate: after a long gap it starts counting again");
        check(gate.offer("Hello there", 4500), "gate: passes again after reappearing");
        check(!gate.offer("A partial li", 5000) && !gate.offer("A partial line", 5500), "gate: changing text never settles");
        check(!gate.offer("   ", 6000), "gate: blank ignored");
        StableTextGate once = new StableTextGate(1, 1000);
        check(once.offer("Instant", 0) && !once.offer("Instant", 100), "gate: required=1 passes once");

        // SubtitleArea and Roi presets
        SubtitleArea a1 = SubtitleArea.of(95, 50, 30, 10);
        check(a1.width == 30 && a1.left == 70, "area: right edge pulled back inside the screen");
        SubtitleArea a2 = SubtitleArea.of(0, 0, 5, 2);
        check(a2.width == SubtitleArea.MIN_WIDTH && a2.height == SubtitleArea.MIN_HEIGHT, "area: never smaller than the minimum");
        SubtitleArea a3 = SubtitleArea.of(-5, 120, 200, 200);
        check(a3.left == 0 && a3.top == 0 && a3.width == 100 && a3.height == 100, "area: oversized values become full screen");
        SubtitleArea a4 = SubtitleArea.of(10, 98, 80, 30);
        check(a4.top + a4.height <= 100, "area: bottom edge pulled back inside the screen");
        int[] bar = SubtitleArea.BAR_BOTTOM.toPixels(1920, 1080);
        check(bar[0] == 192 && bar[1] == 864 && bar[2] == 1536 && bar[3] == 151, "area: bottom bar pixels on 1920x1080");
        int[] whole = SubtitleArea.FULL_SCREEN.toPixels(1920, 1080);
        check(whole[0] == 0 && whole[1] == 0 && whole[2] == 1920 && whole[3] == 1080, "area: full screen pixels");
        int[] cover = SubtitleArea.COVER_ENGLISH.toPixels(1280, 720);
        int[] reading = Roi.SUBTITLE_DEFAULT.toPixels(1280, 720);
        check(java.util.Arrays.equals(cover, reading), "area: cover preset sits exactly on the default reading area");
        check(SubtitleArea.coverFor(2) == SubtitleArea.FULL_SCREEN, "area: cover for a full-screen reading area is the full screen");
        SubtitleArea top = SubtitleArea.coverFor(1);
        int[] topPx = top.toPixels(1000, 1000);
        int[] roiTop = Roi.TOP.toPixels(1000, 1000);
        check(topPx[1] == roiTop[1] && topPx[3] == roiTop[3], "area: cover for the top reading area matches it vertically");
        check(Roi.preset(0) == Roi.SUBTITLE_DEFAULT && Roi.preset(1) == Roi.TOP && Roi.preset(2) == Roi.FULL, "roi: preset numbers");
        check(Roi.preset(99) == Roi.SUBTITLE_DEFAULT, "roi: unknown preset falls back to the default");

        System.out.println("\nAll " + passed + " checks passed.");
    }
}
