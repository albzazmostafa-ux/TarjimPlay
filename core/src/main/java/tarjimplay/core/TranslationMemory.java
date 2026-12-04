package tarjimplay.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Local store of known source lines and their Arabic translations.
 * Exact matches are checked first; fuzzy matches use word-set similarity to absorb small OCR errors.
 */
public final class TranslationMemory {
    private final Map<String, String> exact = new HashMap<>();
    private final Map<String, Set<String>> wordsByKey = new HashMap<>();

    public void put(String source, String target) {
        String key = key(source);
        if (key.isEmpty() || target == null || target.isBlank()) return;
        exact.put(key, target.strip());
        wordsByKey.put(key, words(key));
    }

    public int size() {
        return exact.size();
    }

    public Optional<String> lookup(String source) {
        String key = key(source);
        return Optional.ofNullable(exact.get(key));
    }

    /** Returns the best match whose word-set similarity is at least minSimilarity (0..1). */
    public Optional<String> fuzzyLookup(String source, double minSimilarity) {
        Optional<String> direct = lookup(source);
        if (direct.isPresent()) return direct;

        String key = key(source);
        Set<String> query = words(key);
        if (query.isEmpty()) return Optional.empty();

        String bestKey = null;
        double best = 0.0;
        for (Map.Entry<String, Set<String>> e : wordsByKey.entrySet()) {
            double sim = jaccard(query, e.getValue());
            if (sim > best) {
                best = sim;
                bestKey = e.getKey();
            }
        }
        if (bestKey != null && best >= minSimilarity) {
            return Optional.of(exact.get(bestKey));
        }
        return Optional.empty();
    }

    /** Lowercase, collapse whitespace, trim edge punctuation. Keeps letters and digits. */
    static String key(String s) {
        if (s == null) return "";
        String t = s.toLowerCase().replaceAll("\\s+", " ").strip();
        int start = 0, end = t.length();
        while (start < end && !Character.isLetterOrDigit(t.charAt(start))) start++;
        while (end > start && !Character.isLetterOrDigit(t.charAt(end - 1))) end--;
        return t.substring(start, end);
    }

    private static Set<String> words(String key) {
        Set<String> out = new HashSet<>();
        for (String w : key.split(" ")) {
            if (!w.isEmpty()) out.add(w);
        }
        return out;
    }

    private static double jaccard(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) return 0.0;
        Set<String> inter = new HashSet<>(a);
        inter.retainAll(b);
        Set<String> union = new HashSet<>(a);
        union.addAll(b);
        return (double) inter.size() / union.size();
    }
}
