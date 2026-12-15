package app.sthira;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The small things on the Calendar tab: type-to-add, deadline countdowns, upcoming Codeforces and
 * CodeChef contests and the ISB question of the day. Secondary parts stay folded until tapped.
 */
final class CalExtras {

    private CalExtras() {
    }

    // ---- quick add ----

    /** What's typed in quick add, kept across screen rebuilds (coming back to the app redraws the screen). */
    private static String draft = "";

    static View quickAdd(MainActivity a) {
        LinearLayout box = Ui.col(a);
        LinearLayout row = Ui.row(a);
        EditText field = new EditText(a);
        field.setHint("Add: gym tomorrow 7pm");
        field.setHintTextColor(Ui.MUTED);
        field.setTextColor(Ui.CREAM);
        field.setTextSize(15);
        field.setTypeface(Ui.regular);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        field.setBackground(Ui.fill(Ui.BLACK, 4));
        Ui.pad(field, 12, 10, 12, 10);
        row.addView(field, Ui.lp(0, Ui.dp(46), 1));
        TextView add = Ui.button(a, "Add", Ui.OCHRE, Ui.BLACK, null);
        row.addView(add, Ui.gap(Ui.lp(Ui.dp(64), Ui.dp(46)), 6, 0, 0, 0));
        box.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP));
        TextView preview = Ui.text(a, "", 12, Ui.MUTED, Ui.regular);
        preview.setVisibility(View.GONE);
        box.addView(preview, Ui.gap(Ui.lp(Ui.MATCH, Ui.WRAP), 2, 5, 0, 0));

        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int af) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable e) {
                draft = e.toString();
                String t = e.toString().trim();
                if (t.isEmpty()) {
                    preview.setVisibility(View.GONE);
                    return;
                }
                preview.setText(describe(QuickAdd.parse(t, LocalDate.now(), LocalTime.now())));
                preview.setVisibility(View.VISIBLE);
            }
        });
        if (!draft.isEmpty()) {
            field.setText(draft);
            field.setSelection(draft.length());
        }
        Runnable save = () -> {
            String t = field.getText().toString().trim();
            if (t.isEmpty()) return;
            QuickAdd.Parsed p = QuickAdd.parse(t, LocalDate.now(), LocalTime.now());
            if (insert(a, p.title, p.date, p.start, p.minutes, 10)) {
                draft = "";
                Toast.makeText(a, "Added: " + describe(p), Toast.LENGTH_SHORT).show();
                InputMethodManager imm = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.hideSoftInputFromWindow(field.getWindowToken(), 0);
                a.calDay = p.date;
                a.calMonth = java.time.YearMonth.from(p.date);
                a.refresh();
            } else {
                Toast.makeText(a, "Couldn't add it to the calendar.", Toast.LENGTH_SHORT).show();
            }
        };
        add.setOnClickListener(v -> save.run());
        field.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_DONE || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                save.run();
                return true;
            }
            return false;
        });
        return box;
    }

    static String describe(QuickAdd.Parsed p) {
        LocalDate today = LocalDate.now();
        String day = p.date.equals(today) ? "Today" : p.date.equals(today.plusDays(1)) ? "Tomorrow"
                : p.date.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + p.date.getDayOfMonth() + " "
                + p.date.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
        String when = p.allDay() ? "all day" : Store.hhmm(p.start) + " to " + Store.hhmm((p.start + p.minutes) % 1440);
        return p.title + " · " + day + ", " + when;
    }

    static boolean insert(Context c, String title, LocalDate date, int start, int minutes, int reminder) {
        if (start < 0) {
            long b = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
            return Cal.insert(c, title, b, b + 86_400_000L, true, -1);
        }
        long b = date.atTime(start / 60, start % 60).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        return Cal.insert(c, title, b, b + minutes * 60_000L, false, reminder);
    }

    // ---- deadline countdowns ----

    private static final Pattern DEADLINE = Pattern.compile(
            "(?i)\\b(exam|test|quiz|mid|midterm|assignment|deadline|submission|submit|due|viva|interview|presentation|project review)\\b");

    /** Up to three exams and deadlines in the next 14 days, as slim chips. Null if there are none. */
    static View countdowns(MainActivity a) {
        if (!Cal.allowed(a)) return null;
        LocalDate today = LocalDate.now();
        List<Cal.Ev> hits = new ArrayList<>();
        for (Cal.Ev e : Cal.between(a, today, today.plusDays(14))) {
            if (DEADLINE.matcher(e.title).find() && !e.first.isBefore(today)) hits.add(e);
            if (hits.size() == 3) break;
        }
        if (hits.isEmpty()) return null;
        HorizontalScrollView scroll = new HorizontalScrollView(a);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = Ui.row(a);
        for (int i = 0; i < hits.size(); i++) {
            Cal.Ev e = hits.get(i);
            long days = ChronoUnit.DAYS.between(today, e.first);
            String when = days == 0 ? "today" : days == 1 ? "tomorrow" : "in " + days + " days";
            LinearLayout chip = Ui.col(a);
            chip.setBackground(Ui.press(Ui.fill(days <= 2 ? Ui.OCHRE : Ui.BLACK, 4), 4));
            Ui.pad(chip, 12, 8, 12, 8);
            int fg = days <= 2 ? Ui.BLACK : Ui.CREAM;
            chip.addView(Ui.text(a, when.toUpperCase(Locale.ROOT), 11, fg, Ui.bold));
            TextView t = Ui.text(a, e.title, 13, fg, Ui.medium);
            t.setMaxWidth(Ui.dp(180));
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chip.addView(t, Ui.gap(Ui.lp(Ui.WRAP, Ui.WRAP), 0, 2, 0, 0));
            chip.setOnClickListener(v -> {
                a.calDay = e.first;
                a.calMonth = java.time.YearMonth.from(e.first);
                a.refresh();
            });
            row.addView(chip, Ui.gap(Ui.lp(Ui.WRAP, Ui.WRAP), i == 0 ? 0 : 6, 0, 0, 0));
        }
        scroll.addView(row);
        return scroll;
    }

    // ---- folded extras under the day: ISB question and upcoming contests ----

    private static boolean openIsb, openCf;
    private static long timerEnds;          // elapsedRealtime when the 2-minute answer ends, 0 if idle

    static View extras(MainActivity a) {
        LinearLayout box = Ui.col(a);
        box.addView(isb(a), Ui.lp(Ui.MATCH, Ui.WRAP));
        box.addView(contests(a), Ui.gap(Ui.lp(Ui.MATCH, Ui.WRAP), 0, 6, 0, 0));
        return box;
    }

    private static View isb(MainActivity a) {
        String q = ISB[isbIndex(a)];
        boolean answered = answeredToday(a);
        LinearLayout card = Ui.col(a);
        card.setBackground(Ui.press(Ui.fill(Ui.BLACK, 4), 4));
        Ui.pad(card, 14, 10, 14, 10);
        LinearLayout head = Ui.row(a);
        head.addView(Ui.label(a, "isb question of the day", Ui.OCHRE), Ui.lp(0, Ui.WRAP, 1));
        head.addView(Ui.text(a, openIsb ? "Hide" : answered ? "Answered" : "2:00", 12, Ui.MUTED, Ui.medium));
        card.addView(head, Ui.lp(Ui.MATCH, Ui.WRAP));
        TextView qt = Ui.text(a, q, 14, Ui.CREAM, Ui.medium);
        if (!openIsb) {
            qt.setSingleLine(true);
            qt.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        card.addView(qt, Ui.gap(Ui.lp(Ui.MATCH, Ui.WRAP), 0, 4, 0, 0));
        card.setOnClickListener(v -> {
            openIsb = !openIsb;
            if (!openIsb) timerEnds = 0;
            a.refresh();
        });
        if (!openIsb) return card;

        LinearLayout tr = Ui.row(a);
        tr.setGravity(Gravity.CENTER_VERTICAL);
        TextView clock = Ui.display(a, "2:00", 44, Ui.CREAM);
        clock.setFontFeatureSettings("tnum");
        tr.addView(clock, Ui.lp(0, Ui.WRAP, 1));
        TextView go = Ui.button(a, timerEnds > 0 ? "Reset" : "Start answering", Ui.OCHRE, Ui.BLACK, null);
        tr.addView(go);
        card.addView(tr, Ui.gap(Ui.lp(Ui.MATCH, Ui.WRAP), 0, 8, 0, 0));
        TextView tip = Ui.text(a, answered && timerEnds == 0
                        ? "Answered today. A new question comes tomorrow; you can practise this one again meanwhile."
                        : "Answer out loud. Aim for a clear point, one example, and a finish before the buzz.",
                12, Ui.MUTED, Ui.regular);
        card.addView(tip, Ui.gap(Ui.lp(Ui.MATCH, Ui.WRAP), 0, 6, 0, 0));
        go.setOnClickListener(v -> {
            if (timerEnds == 0) markAnswered(a, q);
            timerEnds = timerEnds > 0 ? 0 : SystemClock.elapsedRealtime() + 120_000;
            a.refresh();
        });
        if (timerEnds > 0) {
            Handler h = new Handler(Looper.getMainLooper());
            h.post(new Runnable() {
                boolean seen;
                int waits;

                @Override
                public void run() {
                    if (clock.isAttachedToWindow()) seen = true;
                    else if (seen || ++waits > 25) return;
                    if (timerEnds == 0) return;
                    long left = timerEnds - SystemClock.elapsedRealtime();
                    if (left <= 0) {
                        timerEnds = 0;
                        clock.setText("TIME");
                        go.setText("Again");
                        try {
                            Vibrator vib = (Vibrator) a.getSystemService(Context.VIBRATOR_SERVICE);
                            if (vib != null) vib.vibrate(VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE));
                        } catch (Exception ignored) {
                        }
                        return;
                    }
                    long sec = (left + 999) / 1000;
                    clock.setText(sec / 60 + ":" + String.format(Locale.ROOT, "%02d", sec % 60));
                    h.postDelayed(this, 200);
                }
            });
        }
        return card;
    }

    // ---- ISB question choice ----
    //
    // Kept in state.json as "isb": {"answered": [question texts], "day": "2026-12-15", "today": question text}.
    // A question counts as answered once "Start answering" is tapped; it then stays up for the rest of
    // that day, and the next day shows the first question in list order that hasn't been answered.
    // Texts rather than positions, so reordering or adding questions doesn't scramble the answered set.

    private static JSONObject isbState(Context c) {
        return Store.obj(Store.root(c), "isb");
    }

    private static Set<String> answeredSet(JSONObject s) {
        Set<String> out = new HashSet<>();
        JSONArray arr = s.optJSONArray("answered");
        for (int i = 0; arr != null && i < arr.length(); i++) {
            String q = arr.optString(i, "");
            if (!q.isEmpty()) out.add(q);
        }
        return out;
    }

    private static boolean answeredToday(Context c) {
        JSONObject s = isbState(c);
        return LocalDate.now().toString().equals(s.optString("day")) && indexOf(ISB, s.optString("today")) >= 0;
    }

    static int isbIndex(Context c) {
        JSONObject s = isbState(c);
        String pinned = LocalDate.now().toString().equals(s.optString("day")) ? s.optString("today") : null;
        return pickIsb(ISB, answeredSet(s), pinned);
    }

    /** Marks the question answered, once a day; the next one waits for tomorrow. */
    private static void markAnswered(Context c, String q) {
        if (answeredToday(c)) return;
        JSONObject s = isbState(c);
        Set<String> done = answeredSet(s);
        answer(ISB, done, q);
        JSONArray keep = new JSONArray();
        for (String x : ISB) if (done.contains(x)) keep.put(x);
        Store.put(s, "answered", keep);
        Store.put(s, "day", LocalDate.now().toString());
        Store.put(s, "today", q);
        Store.save(c);
    }

    static int indexOf(String[] qs, String q) {
        if (q == null) return -1;
        for (int i = 0; i < qs.length; i++) if (qs[i].equals(q)) return i;
        return -1;
    }

    /** The first question, in list order, that isn't answered yet; -1 if all of them are. */
    static int firstOpen(String[] qs, Set<String> answered) {
        for (int i = 0; i < qs.length; i++) if (!answered.contains(qs[i])) return i;
        return -1;
    }

    /**
     * Which question to show: the one answered today (pinned) if it's still in the list, else the first
     * unanswered one. With everything answered it's the first question, and answering it starts a new cycle.
     */
    static int pickIsb(String[] qs, Set<String> answered, String pinned) {
        int p = indexOf(qs, pinned);
        if (p >= 0) return p;
        int i = firstOpen(qs, answered);
        return i < 0 ? 0 : i;
    }

    /** Adds q to the answered set; if every question was already answered, the set starts over first. */
    static void answer(String[] qs, Set<String> answered, String q) {
        if (firstOpen(qs, answered) < 0) answered.clear();
        answered.add(q);
    }

    // ---- contests: Codeforces (CF) and CodeChef (CC) ----

    /** One contest from either site, normalised. key marks it as added in "cfAdded" (CF ids stay bare for old marks). */
    static final class Contest {
        final String src, key, name;
        final long start, dur;              // epoch seconds, seconds

        Contest(String src, String key, String name, long start, long dur) {
            this.src = src;
            this.key = key;
            this.name = name;
            this.start = start;
            this.dur = dur;
        }

        LocalDate day() {
            return LocalDateTime.ofInstant(Instant.ofEpochSecond(start), ZoneId.systemDefault()).toLocalDate();
        }

        String site() {
            return "CF".equals(src) ? "Codeforces" : "CodeChef";
        }
    }

    private static View contests(MainActivity a) {
        LinearLayout card = Ui.col(a);
        card.setBackground(Ui.press(Ui.fill(Ui.BLACK, 4), 4));
        Ui.pad(card, 14, 10, 14, 10);
        List<Contest> list = upcoming(a);
        LinearLayout head = Ui.row(a);
        head.addView(Ui.label(a, "contests · cf · cc", Ui.OCHRE), Ui.lp(0, Ui.WRAP, 1));
        head.addView(Ui.text(a, openCf ? "Hide" : list.isEmpty() ? "" : list.size() + " coming", 12, Ui.MUTED, Ui.medium));
        card.addView(head, Ui.lp(Ui.MATCH, Ui.WRAP));
        card.setOnClickListener(v -> {
            openCf = !openCf;
            a.refresh();
        });
        refreshContests(a);
        if (list.isEmpty()) {
            card.addView(Ui.text(a, "Checking for contests…", 13, Ui.MUTED, Ui.regular), Ui.gap(Ui.lp(Ui.MATCH, Ui.WRAP), 0, 4, 0, 0));
            return card;
        }
        Contest first = list.get(0);
        if (!openCf) {
            TextView t = Ui.text(a, "Next: " + first.src + " · " + first.name + " · " + when(first), 13, Ui.CREAM, Ui.medium);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            card.addView(t, Ui.gap(Ui.lp(Ui.MATCH, Ui.WRAP), 0, 4, 0, 0));
            return card;
        }
        for (Contest c : list) card.addView(contestRow(a, c), Ui.gap(Ui.lp(Ui.MATCH, Ui.WRAP), 0, 6, 0, 0));
        return card;
    }

    /** A contest with an Add button that puts it in the phone calendar (30-minute reminder). */
    private static View contestRow(MainActivity a, Contest c) {
        JSONObject added = Store.obj(Store.root(a), "cfAdded");
        LinearLayout r = Ui.row(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(Ui.dp(48));
        LinearLayout t = Ui.col(a);
        t.addView(Ui.text(a, c.src + " · " + c.name, 13, Ui.CREAM, Ui.bold));
        t.addView(Ui.text(a, when(c) + " · " + length(c.dur), 12, Ui.MUTED, Ui.regular),
                Ui.gap(Ui.lp(Ui.WRAP, Ui.WRAP), 0, 2, 0, 0));
        r.addView(t, Ui.lp(0, Ui.WRAP, 1));
        boolean done = added.optBoolean(c.key, false);
        TextView b = Ui.button(a, done ? "Added" : "Add", done ? Ui.CELL : Ui.OCHRE, done ? Ui.MUTED : Ui.BLACK, null);
        if (!done) {
            b.setOnClickListener(v -> {
                if (!Cal.allowed(a)) {
                    a.askCalendar();
                    return;
                }
                long begin = c.start * 1000L, end = begin + c.dur * 1000L;
                if (Cal.insert(a, c.site() + ": " + c.name, begin, end, false, 30)) {
                    Store.put(added, c.key, true);
                    Store.save(a);
                    a.refresh();
                } else {
                    Toast.makeText(a, "Couldn't add it to the calendar.", Toast.LENGTH_SHORT).show();
                }
            });
        }
        r.addView(b, Ui.gap(Ui.lp(Ui.WRAP, Ui.dp(38)), 8, 0, 0, 0));
        return r;
    }

    /** The contests on one day, for under the month grid. Null if there are none. */
    static View contestsOn(MainActivity a, LocalDate d) {
        List<Contest> hits = new ArrayList<>();
        for (Contest c : allContests(a)) if (c.day().equals(d)) hits.add(c);
        if (hits.isEmpty()) return null;
        LinearLayout card = Ui.col(a);
        card.setBackground(Ui.fill(Ui.BLACK, 4));
        Ui.pad(card, 14, 8, 14, 8);
        for (int i = 0; i < hits.size(); i++) {
            card.addView(contestRow(a, hits.get(i)), Ui.gap(Ui.lp(Ui.MATCH, Ui.WRAP), 0, i == 0 ? 0 : 4, 0, 0));
        }
        return card;
    }

    /** True when a calendar event is a contest the day's contest panel already lists ("Codeforces: …" / "CodeChef: …"). */
    static boolean isListedContest(Context c, LocalDate d, String title) {
        for (Contest x : allContests(c)) if (x.day().equals(d) && (x.site() + ": " + x.name).equals(title)) return true;
        return false;
    }

    /** Which days of the month have a contest (index = day of month). */
    static boolean[] contestDays(Context c, YearMonth m) {
        boolean[] out = new boolean[32];
        for (Contest x : allContests(c)) {
            LocalDate d = x.day();
            if (YearMonth.from(d).equals(m)) out[d.getDayOfMonth()] = true;
        }
        return out;
    }

    /** The mark for a contest day on the month grid: a small dot in the top right corner, drawn as a foreground. */
    static void markContest(TextView cell, boolean today) {
        android.graphics.drawable.LayerDrawable dot = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{Ui.fill(today ? Ui.MAROON : Ui.CREAM, 20)});
        dot.setLayerSize(0, Ui.dp(6), Ui.dp(6));
        dot.setLayerGravity(0, Gravity.TOP | Gravity.END);
        dot.setLayerInsetTop(0, Ui.dp(5));
        dot.setLayerInsetEnd(0, Ui.dp(5));
        cell.setForeground(dot);
        CharSequence cd = cell.getContentDescription();
        cell.setContentDescription((cd == null ? cell.getText() : cd) + ", contest");
    }

    private static String when(Contest c) {
        LocalDateTime t = LocalDateTime.ofInstant(Instant.ofEpochSecond(c.start), ZoneId.systemDefault());
        LocalDate d = t.toLocalDate(), today = LocalDate.now();
        String day = d.equals(today) ? "today" : d.equals(today.plusDays(1)) ? "tomorrow"
                : d.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + d.getDayOfMonth();
        return day + " " + Store.hhmm(t.getHour() * 60 + t.getMinute());
    }

    private static String length(long seconds) {
        long m = seconds / 60;
        if (m < 60) return m + " min";
        return m % 60 == 0 ? m / 60 + " h" : m / 60 + " h " + m % 60 + " min";
    }

    private static File cfFile(Context c) {
        return new File(c.getFilesDir(), "codeforces.json");
    }

    private static File ccFile(Context c) {
        return new File(c.getFilesDir(), "codechef.json");
    }

    private static JSONArray readCache(File f) {
        try {
            if (f.exists()) return new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
        return new JSONArray();
    }

    /** Every cached contest from both sites that hasn't ended yet, in start order. */
    static List<Contest> allContests(Context c) {
        List<Contest> out = new ArrayList<>();
        long now = System.currentTimeMillis() / 1000;
        JSONArray cf = readCache(cfFile(c));
        for (int i = 0; i < cf.length(); i++) {
            JSONObject o = cf.optJSONObject(i);
            if (o == null) continue;
            // Div. 1-only rounds need 1900+; skip them so the contests shown are ones you can enter.
            String name = o.optString("name");
            if (name.contains("Div. 1") && !name.contains("Div. 2")) continue;
            long start = o.optLong("startTimeSeconds"), dur = o.optLong("durationSeconds");
            if (start <= 0 || start + dur <= now) continue;
            out.add(new Contest("CF", String.valueOf(o.optLong("id")), name, start, dur));
        }
        JSONArray cc = readCache(ccFile(c));
        for (int i = 0; i < cc.length(); i++) {
            JSONObject o = cc.optJSONObject(i);
            if (o == null) continue;
            long start = o.optLong("start"), dur = o.optLong("dur");
            if (start <= 0 || start + dur <= now) continue;
            out.add(new Contest("CC", "cc:" + o.optString("code"), o.optString("name"), start, dur));
        }
        out.sort((x, y) -> Long.compare(x.start, y.start));
        return out;
    }

    /** Up to five contests from either site that haven't started, from the caches. */
    static List<Contest> upcoming(Context c) {
        List<Contest> out = new ArrayList<>();
        long now = System.currentTimeMillis() / 1000;
        for (Contest x : allContests(c)) {
            if (x.start <= now) continue;
            out.add(x);
            if (out.size() == 5) break;
        }
        return out;
    }

    private static volatile boolean fetchingCf, fetchingCc;
    private static volatile long triedCf, triedCc;   // elapsedRealtime of the last try, so offline doesn't retry every redraw

    /** Fetches each site's contest list at most every 6 hours, in the background, then redraws. Fails quietly. */
    static void refreshContests(MainActivity a) {
        long now = SystemClock.elapsedRealtime();
        File cf = cfFile(a), cc = ccFile(a);
        if (!fetchingCf && stale(cf) && (triedCf == 0 || now - triedCf > 10 * 60_000L)) {
            fetchingCf = true;
            triedCf = now;
            fetch(a, true, cf);
        }
        if (!fetchingCc && stale(cc) && (triedCc == 0 || now - triedCc > 10 * 60_000L)) {
            fetchingCc = true;
            triedCc = now;
            fetch(a, false, cc);
        }
    }

    private static boolean stale(File f) {
        return !f.exists() || System.currentTimeMillis() - f.lastModified() >= 6 * 3_600_000L;
    }

    private static void fetch(MainActivity a, boolean codeforces, File f) {
        new Thread(() -> {
            boolean changed = false;
            try {
                JSONObject res = new JSONObject(get(codeforces
                        ? "https://codeforces.com/api/contest.list?gym=false"
                        : "https://www.codechef.com/api/list/contests/all"));
                JSONArray keep = codeforces ? keepCodeforces(res) : keepCodechef(res);
                Files.write(f.toPath(), keep.toString().getBytes(StandardCharsets.UTF_8));
                changed = true;
            } catch (Exception ignored) {
            }
            if (codeforces) fetchingCf = false;
            else fetchingCc = false;
            if (changed) new Handler(Looper.getMainLooper()).post(() -> {
                if (a.current == MainActivity.CAL) a.refresh();
            });
        }, codeforces ? "codeforces" : "codechef").start();
    }

    private static String get(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(10_000);
        con.setReadTimeout(15_000);
        con.setRequestProperty("Accept", "application/json");
        try (InputStream in = con.getInputStream()) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) buf.write(b, 0, n);
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            con.disconnect();
        }
    }

    /** Codeforces contests that haven't started, kept as the API gives them. Throws if the reply isn't a list. */
    private static JSONArray keepCodeforces(JSONObject res) throws Exception {
        JSONArray list = res.optJSONArray("result"), keep = new JSONArray();
        if (list == null) throw new Exception("no result");
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o != null && "BEFORE".equals(o.optString("phase"))) keep.put(o);
        }
        return keep;
    }

    /**
     * CodeChef's present and future contests as {code, name, start, dur} (seconds). The API gives
     * contest_start_date_iso like 2026-12-16T20:00:00+05:30 and contest_duration in minutes, as a string.
     */
    private static JSONArray keepCodechef(JSONObject res) throws Exception {
        JSONArray keep = new JSONArray();
        boolean any = false;
        for (String k : new String[]{"present_contests", "future_contests"}) {
            JSONArray list = res.optJSONArray(k);
            if (list == null) continue;
            any = true;
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null) continue;
                try {
                    long start = OffsetDateTime.parse(o.optString("contest_start_date_iso")).toEpochSecond();
                    long minutes = Long.parseLong(o.optString("contest_duration", "0").trim());
                    JSONObject c = new JSONObject();
                    c.put("code", o.optString("contest_code", o.optString("contest_name")));
                    c.put("name", o.optString("contest_name"));
                    c.put("start", start);
                    c.put("dur", minutes * 60);
                    keep.put(c);
                } catch (Exception ignored) {
                }
            }
        }
        if (!any) throw new Exception("no contest lists");
        return keep;
    }

    // ---- ISB / MBA interview questions, one a day until answered ----

    static final String[] ISB = {
            "Walk me through your journey so far, in under two minutes.",
            "Why an MBA, and why now rather than in five years?",
            "Why ISB over other schools you could apply to?",
            "What do you want to be doing five years after the MBA?",
            "And ten years out: what does success look like for you?",
            "Why move from engineering towards management?",
            "Tell me about a time you led people who didn't report to you.",
            "Describe a project that failed. What was your part in it?",
            "What is the hardest feedback you've received, and what did you change?",
            "Tell me about a decision you made with incomplete information.",
            "Describe a conflict in a team and how you handled it.",
            "What will you contribute to your class that others won't?",
            "Which leader do you admire, and what would you copy from them?",
            "What is one weakness you're actively working on?",
            "Tell me about something you organised from scratch.",
            "How did you handle a deadline you were going to miss?",
            "What's a risk you took that didn't pay off?",
            "Describe a time you changed someone's mind with data.",
            "What would your teammates say is annoying about working with you?",
            "Tell me about a time you had to learn something difficult quickly.",
            "If you weren't admitted this year, what would you do?",
            "How would you explain machine learning to a CFO in one minute?",
            "Which industry would you like to work in after ISB, and why that one?",
            "What trend in Indian business excites you the most right now?",
            "Pick a company you use every day. How would you grow it?",
            "Tell me about an ethical dilemma you faced and what you did.",
            "What does good leadership look like on a bad day?",
            "Describe a time you motivated a team that had lost interest.",
            "How do you decide what not to do?",
            "What's the most useful thing you've built, and who used it?",
            "Tell me about a time you disagreed with someone senior.",
            "How do you handle working with people who are slower than you?",
            "Describe a time you went beyond what was asked of you.",
            "What did organising a college event teach you about people?",
            "How would you persuade a sponsor to fund a student event?",
            "What's a belief you held strongly and later changed?",
            "Describe your ideal first job after the MBA in detail.",
            "Which ISB club or initiative would you join, and what would you bring?",
            "How do you deal with pressure when everything is due at once?",
            "Tell me about a mistake that cost someone else time or money.",
            "What does India's tech sector need more of: builders or managers?",
            "If you could fix one thing about your college, what would it be and how?",
            "How do you make sure a team actually follows through on a plan?",
            "What's a recent news story that you think matters, and why?",
            "Describe a time you had to say no to someone important.",
            "How do you measure whether something you did was a success?",
            "Tell me about a time you helped someone else succeed.",
            "What would you do in your first 90 days as a product manager?",
            "How do you balance short-term results with long-term goals?",
            "What have you done outside academics that you're proud of?",
            "Tell me about a time you were wrong and how you found out.",
            "What do you do when two people you trust give opposite advice?",
            "Why should we pick you over someone with more work experience?",
            "What is the biggest misconception people have about you?",
            "Describe a process you made faster or simpler.",
            "How do you keep learning when no one is grading you?",
            "What will you do differently from your peers in the two years after ISB?",
            "Tell me about a time you had to adapt a plan halfway through.",
            "If you started a company tomorrow, what would it do?",
            "Is there anything you'd like to ask us, or anything we didn't cover?"
    };
}
