package app.sthira;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

/** Runs on GitHub Actions. The ISB question stays until answered; skipped ones come back first. */
public class IsbPickTest {

    private static final String[] Q = {"a", "b", "c", "d"};

    private static Set<String> set(String... s) {
        Set<String> out = new HashSet<>();
        for (String x : s) out.add(x);
        return out;
    }

    @Test
    public void firstUnansweredInListOrder() {
        assertEquals(0, CalExtras.pickIsb(Q, set(), null));
        assertEquals(1, CalExtras.pickIsb(Q, set("a"), null));
        // "b" was shown earlier but never answered: it comes back before "d".
        assertEquals(1, CalExtras.pickIsb(Q, set("a", "c"), null));
        assertEquals(3, CalExtras.pickIsb(Q, set("a", "b", "c"), null));
    }

    @Test
    public void answeredTodayStaysUntilTomorrow() {
        // Answered "a" today: it stays up even though "b" is next.
        assertEquals(0, CalExtras.pickIsb(Q, set("a"), "a"));
        // A pinned question no longer in the list is ignored.
        assertEquals(1, CalExtras.pickIsb(Q, set("a"), "gone"));
    }

    @Test
    public void newCycleWhenAllAnswered() {
        Set<String> all = set("a", "b", "c", "d");
        assertEquals(-1, CalExtras.firstOpen(Q, all));
        assertEquals(0, CalExtras.pickIsb(Q, all, null));
        CalExtras.answer(Q, all, "a");
        assertEquals(set("a"), all);
        assertEquals(1, CalExtras.pickIsb(Q, all, null));
    }

    @Test
    public void answerAddsOnly() {
        Set<String> s = set("a");
        CalExtras.answer(Q, s, "c");
        assertTrue(s.contains("a") && s.contains("c"));
        assertEquals(1, CalExtras.pickIsb(Q, s, null));
    }
}
