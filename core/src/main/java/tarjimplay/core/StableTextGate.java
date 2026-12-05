package tarjimplay.core;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * "Stable subtitle wait": lets a line through only after it has been read in several frames in a row.
 * Text that is still appearing letter by letter, or flickering, is ignored until it settles.
 * A line passes exactly once when it reaches the required number of sightings; if it disappears for
 * longer than maxGapMs and comes back later, it can pass again.
 */
public final class StableTextGate {
    private static final class Seen {
        int count;
        long lastMs;
    }

    private final int required;
    private final long maxGapMs;
    private final Map<String, Seen> seen = new HashMap<>();

    public StableTextGate(int requiredSightings, long maxGapMs) {
        if (requiredSightings < 1 || maxGapMs <= 0) throw new IllegalArgumentException("invalid gate settings");
        this.required = requiredSightings;
        this.maxGapMs = maxGapMs;
    }

    public boolean offer(String text, long nowMs) {
        String key = TranslationMemory.key(text);
        if (key.isEmpty()) return false;

        Iterator<Map.Entry<String, Seen>> it = seen.entrySet().iterator();
        while (it.hasNext()) {
            if (nowMs - it.next().getValue().lastMs > maxGapMs) it.remove();
        }

        Seen s = seen.get(key);
        if (s == null) {
            s = new Seen();
            seen.put(key, s);
        }
        s.count++;
        s.lastMs = nowMs;
        return s.count == required;
    }
}
