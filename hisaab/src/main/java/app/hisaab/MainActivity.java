package app.hisaab;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {

    // Ledger-book palette: bottle-green ground, cream paper ink, brass for money.
    static final int GROUND = 0xFF0E231B, PANEL = 0xFF16352A, LINE = 0x33EFE6D2, INK = 0xFFEFE6D2,
            MUTED = 0x99EFE6D2, BRASS = 0xFFD4AE55, WARN = 0xFFE07A5F;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private float d;
    private final Calendar month = Calendar.getInstance();
    private String filter;
    private LinearLayout body;
    private ScrollView scroll;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final BroadcastReceiver changed = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            render();
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        month.set(Calendar.DAY_OF_MONTH, 1);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(GROUND);
        scroll.setFillViewport(true);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        pad(body, 20, 28, 20, 40);
        scroll.addView(body, new ViewGroup.LayoutParams(MATCH, WRAP));
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter(Db.CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(changed, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(changed, f);
        if (smsGranted()) importInbox();
        render();
    }

    @Override
    protected void onPause() {
        super.onPause();
        unregisterReceiver(changed);
    }

    // ---------- permissions ----------

    private boolean smsGranted() {
        return checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean listenerOn() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(new ComponentName(this, PayListener.class).flattenToString());
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (smsGranted()) importInbox();
        render();
    }

    private void importInbox() {
        SharedPreferences sp = getSharedPreferences("hisaab", MODE_PRIVATE);
        if (sp.getBoolean("backfilled", false)) return;
        toastLine("Reading your past bank SMS…");
        new Thread(() -> {
            int n = Ingest.backfill(this, 180);
            sp.edit().putBoolean("backfilled", true).apply();
            main.post(() -> {
                toastLine("Found " + n + " past payments");
                render();
            });
        }).start();
    }

    private void toastLine(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show();
    }

    // ---------- screen ----------

    private void render() {
        body.removeAllViews();
        long from = month.getTimeInMillis();
        Calendar end = (Calendar) month.clone();
        end.add(Calendar.MONTH, 1);
        List<Db.Row> rows = Db.get(this).between(from, end.getTimeInMillis());

        // Header: month and arrows.
        LinearLayout head = row();
        LinearLayout left = col();
        left.addView(label("HISAAB · " + month.get(Calendar.YEAR)));
        TextView m = text(new SimpleDateFormat("MMMM", Locale.ENGLISH).format(month.getTime()).toUpperCase(Locale.ROOT),
                40, INK, Typeface.create("sans-serif-black", Typeface.NORMAL));
        left.addView(m, gap(lp(WRAP, WRAP), 0, 4, 0, 0));
        head.addView(left, lp(0, WRAP, 1));
        head.addView(arrow("‹", -1));
        head.addView(arrow("›", 1));
        body.addView(head);

        long total = 0;
        int count = 0;
        Map<String, Long> byCat = new LinkedHashMap<>();
        for (Db.Row r : rows) {
            if (!Categories.counts(r.category)) continue;
            total += r.paise;
            count++;
            byCat.merge(r.category, r.paise, Long::sum);
        }

        TextView big = text(rupees(total), 52, BRASS, Typeface.create("sans-serif-black", Typeface.NORMAL));
        body.addView(big, gap(lp(WRAP, WRAP), 0, 18, 0, 0));
        String sub = count + (count == 1 ? " payment" : " payments");
        Calendar now = Calendar.getInstance();
        if (sameMonth(now, month) && count > 0) {
            int day = now.get(Calendar.DAY_OF_MONTH);
            sub += " · " + rupees(total / day) + " a day";
        }
        body.addView(text(sub, 14, MUTED, Typeface.DEFAULT), gap(lp(WRAP, WRAP), 0, 6, 0, 0));

        setupCard();
        rule(22);

        if (byCat.isEmpty()) {
            TextView empty = text(Db.get(this).count() == 0
                    ? "Nothing yet. Once SMS and notification access are on, every payment from PhonePe, slice and your bank lands here by itself."
                    : "No spends this month.", 15, MUTED, Typeface.DEFAULT);
            empty.setLineSpacing(0, 1.3f);
            body.addView(empty, gap(lp(MATCH, WRAP), 0, 18, 0, 0));
            return;
        }

        // Categories, biggest first.
        body.addView(label("WHERE IT WENT"), gap(lp(WRAP, WRAP), 0, 18, 0, 10));
        List<Map.Entry<String, Long>> cats = new ArrayList<>(byCat.entrySet());
        Collections.sort(cats, (a, b) -> Long.compare(b.getValue(), a.getValue()));
        long top = cats.get(0).getValue();
        for (Map.Entry<String, Long> e : cats) body.addView(categoryRow(e.getKey(), e.getValue(), top, total));

        // Payments by day.
        rule(18);
        LinearLayout listHead = row();
        listHead.addView(label(filter == null ? "EVERY PAYMENT" : filter.toUpperCase(Locale.ROOT)), lp(0, WRAP, 1));
        if (filter != null) {
            TextView clear = text("Show all ✕", 13, BRASS, Typeface.DEFAULT_BOLD);
            pad(clear, 8, 8, 0, 8);
            clear.setOnClickListener(v -> {
                filter = null;
                render();
            });
            listHead.addView(clear);
        }
        body.addView(listHead, gap(lp(MATCH, WRAP), 0, 16, 0, 4));

        SimpleDateFormat dayFmt = new SimpleDateFormat("EEE d MMM", Locale.ENGLISH);
        SimpleDateFormat timeFmt = new SimpleDateFormat("h:mm a", Locale.ENGLISH);
        String lastDay = null;
        for (Db.Row r : rows) {
            if (filter != null && !filter.equals(r.category)) continue;
            String dayName = dayFmt.format(r.ts);
            if (!dayName.equals(lastDay)) {
                lastDay = dayName;
                body.addView(text(dayName.toUpperCase(Locale.ROOT), 11, MUTED, Typeface.DEFAULT_BOLD),
                        gap(lp(WRAP, WRAP), 0, 16, 0, 6));
            }
            body.addView(paymentRow(r, timeFmt.format(r.ts)));
        }
    }

    private void setupCard() {
        boolean sms = smsGranted(), notif = listenerOn();
        if (sms && notif) return;
        LinearLayout card = col();
        card.setBackground(box(PANEL, 6));
        pad(card, 16, 16, 16, 16);
        card.addView(text("Turn on automatic tracking", 17, INK, Typeface.DEFAULT_BOLD));
        TextView why = text("Hisaab reads only payment messages: bank SMS (that covers every PhonePe UPI payment) and "
                + "notifications from PhonePe and slice. Nothing leaves your phone.", 13, MUTED, Typeface.DEFAULT);
        why.setLineSpacing(0, 1.25f);
        card.addView(why, gap(lp(MATCH, WRAP), 0, 6, 0, 12));
        if (!sms) card.addView(button("1 · Allow SMS", v -> requestPermissions(
                new String[]{Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS}, 1)), gap(lp(MATCH, WRAP), 0, 0, 0, 8));
        if (!notif) {
            card.addView(button((sms ? "" : "2 · ") + "Allow notification access", v -> {
                try {
                    startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                } catch (RuntimeException e) {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                }
            }));
            TextView hint = text("If Android says it's a restricted setting: open App info for Hisaab → ⋮ (top right) → "
                    + "Allow restricted settings, then come back and tap again.", 12, MUTED, Typeface.DEFAULT);
            hint.setLineSpacing(0, 1.25f);
            hint.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()))));
            card.addView(hint, gap(lp(MATCH, WRAP), 0, 8, 0, 0));
        }
        body.addView(card, gap(lp(MATCH, WRAP), 0, 20, 0, 0));
    }

    private View categoryRow(String cat, long paise, long top, long total) {
        LinearLayout r = col();
        pad(r, 0, 8, 0, 8);
        r.setOnClickListener(v -> {
            filter = cat.equals(filter) ? null : cat;
            render();
        });
        LinearLayout line = row();
        TextView name = text(cat, 15, cat.equals(filter) ? BRASS : INK, Typeface.DEFAULT);
        line.addView(name, lp(0, WRAP, 1));
        int pct = total == 0 ? 0 : Math.round(paise * 100f / total);
        line.addView(text(pct + "%", 12, MUTED, Typeface.DEFAULT), gap(lp(WRAP, WRAP), 0, 0, 12, 0));
        line.addView(text(rupees(paise), 15, INK, Typeface.DEFAULT_BOLD));
        r.addView(line);
        LinearLayout track = row();
        View bar = new View(this);
        bar.setBackground(box(BRASS, 2));
        View rest = new View(this);
        float w = Math.max(0.01f, paise / (float) top);
        track.addView(bar, lp(0, dp(5), w));
        track.addView(rest, lp(0, dp(5), 1 - w + 0.0001f));
        r.addView(track, gap(lp(MATCH, WRAP), 0, 6, 0, 0));
        return r;
    }

    private View paymentRow(Db.Row r, String time) {
        LinearLayout card = row();
        card.setBackground(box(PANEL, 6));
        pad(card, 14, 12, 14, 12);
        card.setMinimumHeight(dp(60));
        LinearLayout left = col();
        TextView name = text(r.name(), 15, INK, Typeface.DEFAULT_BOLD);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(name);
        boolean counted = Categories.counts(r.category);
        TextView meta = text(r.category + " · " + (r.account == null ? "" : r.account) + " · " + time, 12,
                counted ? MUTED : WARN, Typeface.DEFAULT);
        meta.setMaxLines(1);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(meta, gap(lp(WRAP, WRAP), 0, 4, 0, 0));
        card.addView(left, lp(0, WRAP, 1));
        TextView amt = text(rupees(r.paise), 16, counted ? BRASS : MUTED, Typeface.DEFAULT_BOLD);
        if (!counted) amt.setPaintFlags(amt.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        card.addView(amt, gap(lp(WRAP, WRAP), 12, 0, 0, 0));
        card.setOnClickListener(v -> edit(r));
        LinearLayout.LayoutParams p = gap(lp(MATCH, WRAP), 0, 0, 0, 6);
        card.setLayoutParams(p);
        return card;
    }

    private void edit(Db.Row r) {
        LinearLayout box = col();
        pad(box, 22, 8, 22, 0);
        TextView raw = text(r.raw == null ? "" : r.raw, 12, 0xFF555555, Typeface.DEFAULT);
        raw.setMaxLines(6);
        raw.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(raw);
        CheckBox all = new CheckBox(this);
        all.setText("Use for every payment to " + r.name());
        all.setChecked(true);
        box.addView(all, gap(lp(MATCH, WRAP), 0, 10, 0, 0));
        String[] cats = Categories.ALL;
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(rupees(r.paise) + " · " + r.name())
                .setView(box)
                .setSingleChoiceItems(cats, indexOf(cats, r.category), null)
                .setPositiveButton("Save", null)
                .setNeutralButton("Delete", (x, y) -> Db.get(this).delete(this, r.id))
                .setNegativeButton("Cancel", null)
                .create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int i = dlg.getListView().getCheckedItemPosition();
            if (i >= 0) Db.get(this).setCategory(this, r, cats[i], all.isChecked());
            dlg.dismiss();
        }));
        dlg.show();
    }

    private static int indexOf(String[] a, String s) {
        for (int i = 0; i < a.length; i++) if (a[i].equals(s)) return i;
        return -1;
    }

    private TextView arrow(String s, int step) {
        TextView t = text(s, 34, INK, Typeface.DEFAULT);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(48));
        t.setMinHeight(dp(48));
        t.setOnClickListener(v -> {
            Calendar next = (Calendar) month.clone();
            next.add(Calendar.MONTH, step);
            if (next.after(Calendar.getInstance())) return;
            month.add(Calendar.MONTH, step);
            filter = null;
            render();
            scroll.scrollTo(0, 0);
        });
        return t;
    }

    private static boolean sameMonth(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.MONTH) == b.get(Calendar.MONTH);
    }

    /** ₹12,430 in the Indian grouping (₹1,25,000). */
    static String rupees(long paise) {
        long r = Math.round(paise / 100.0);
        String s = String.valueOf(Math.abs(r));
        if (s.length() > 3) {
            String last = s.substring(s.length() - 3);
            String rest = s.substring(0, s.length() - 3);
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < rest.length(); i++) {
                if (i > 0 && (rest.length() - i) % 2 == 0) b.append(',');
                b.append(rest.charAt(i));
            }
            s = b + "," + last;
        }
        return "₹" + s;
    }

    // ---------- small view helpers ----------

    private int dp(float v) {
        return Math.round(v * d);
    }

    private void pad(View v, float l, float t, float r, float b) {
        v.setPadding(dp(l), dp(t), dp(r), dp(b));
    }

    private LinearLayout col() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    private static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    private LinearLayout.LayoutParams gap(LinearLayout.LayoutParams p, float l, float t, float r, float b) {
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private TextView text(CharSequence s, float sp, int color, Typeface tf) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(tf);
        t.setIncludeFontPadding(false);
        return t;
    }

    private TextView label(String s) {
        TextView t = text(s, 12, MUTED, Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.14f);
        return t;
    }

    private GradientDrawable box(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    private TextView button(String s, View.OnClickListener l) {
        TextView t = text(s, 15, GROUND, Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));
        t.setBackground(box(BRASS, 6));
        t.setOnClickListener(l);
        return t;
    }

    private void rule(float top) {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        body.addView(v, gap(lp(MATCH, Math.max(1, dp(1))), 0, top, 0, 0));
    }
}
