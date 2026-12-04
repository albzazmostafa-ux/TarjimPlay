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

        System.out.println("\nAll " + passed + " checks passed.");
    }
}
