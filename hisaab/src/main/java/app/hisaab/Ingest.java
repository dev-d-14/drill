package app.hisaab;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import java.util.Locale;

/** The one door every SMS and notification goes through on its way into the ledger. */
final class Ingest {

    static final String PHONEPE = "com.phonepe.app";

    private Ingest() {
    }

    static boolean isWatchedApp(String pkg) {
        if (pkg == null) return false;
        String p = pkg.toLowerCase(Locale.ROOT);
        // slice ships as indwin.c3.shareapp; match on the name too in case it changes.
        return p.equals(PHONEPE) || p.equals("indwin.c3.shareapp") || p.contains("slice");
    }

    /** Bank and app senders have letters ("VM-HDFCBK"); messages from people have phone numbers. */
    static boolean isBankSender(String address) {
        if (address == null) return false;
        return address.matches(".*[A-Za-z].*") && !address.contains("@");
    }

    static synchronized boolean add(Context c, String source, String sender, String text, long ts, boolean notify) {
        Parser.Txn t = Parser.parse(text);
        if (t == null) return false;
        Db db = Db.get(c);
        String account = account(source, sender, text, t.last4);
        Db.Row dup = db.duplicateOf(ts, t.paise, t.ref, source, text.hashCode());
        if (dup != null) {
            // Keep the better details from whichever report has them.
            ContentValues v = new ContentValues();
            if ((dup.merchant == null || dup.merchant.isEmpty()) && !t.merchant.isEmpty()) v.put("merchant", t.merchant);
            if ((dup.vpa == null || dup.vpa.isEmpty()) && !t.vpa.isEmpty()) v.put("vpa", t.vpa);
            if ((dup.ref == null || dup.ref.isEmpty()) && !t.ref.isEmpty()) v.put("ref", t.ref);
            if (v.size() > 0) {
                String merchant = v.containsKey("merchant") ? t.merchant : nz(dup.merchant);
                String vpa = v.containsKey("vpa") ? t.vpa : nz(dup.vpa);
                String mkey = Parser.key(merchant, vpa);
                v.put("mkey", mkey);
                if (!dup.manual) {
                    String rule = db.rule(mkey);
                    v.put("category", rule != null ? rule : Categories.guess(merchant, vpa, text + " " + nz(dup.raw)));
                }
                db.fillIn(dup.id, v);
                if (notify) Db.changed(c);
            }
            return false;
        }
        String mkey = Parser.key(t.merchant, t.vpa);
        String rule = db.rule(mkey);
        ContentValues v = new ContentValues();
        v.put("ts", ts);
        v.put("paise", t.paise);
        v.put("merchant", t.merchant);
        v.put("vpa", t.vpa);
        v.put("mkey", mkey);
        v.put("category", rule != null ? rule : Categories.guess(t.merchant, t.vpa, text));
        v.put("account", account);
        v.put("source", source);
        v.put("ref", t.ref);
        v.put("raw", text);
        v.put("hash", source + ":" + text.hashCode() + ":" + (ts / 60_000L));
        boolean added = db.insert(v) != -1;
        if (added && notify) Db.changed(c);
        return added;
    }

    private static String account(String source, String sender, String text, String last4) {
        String low = (text + " " + nz(sender)).toLowerCase(Locale.ROOT);
        if (low.contains("slice")) return "slice";
        if (source.equals("app:" + PHONEPE)) return "PhonePe";
        if (source.startsWith("app:")) return "slice";
        String bank = nz(sender).toUpperCase(Locale.ROOT).replaceAll("^[A-Z]{2}-", "").replaceAll("-[A-Z]$", "");
        bank = bank.replaceAll("(BK|BNK|BANK|TXN|ALRT|ALERT|UPI)$", "");
        if (bank.length() > 8) bank = bank.substring(0, 8);
        if (bank.isEmpty()) bank = "Bank";
        return last4.isEmpty() ? bank : bank + " ··" + last4;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /** Reads past bank SMS from the inbox so the ledger starts full instead of empty. */
    static int backfill(Context c, int days) {
        long since = System.currentTimeMillis() - days * 86_400_000L;
        int added = 0;
        try (Cursor cur = c.getContentResolver().query(Uri.parse("content://sms/inbox"),
                new String[]{"address", "body", "date"}, "date>?", new String[]{String.valueOf(since)}, "date ASC")) {
            if (cur == null) return 0;
            while (cur.moveToNext()) {
                String address = cur.getString(0);
                if (!isBankSender(address)) continue;
                if (add(c, "sms", address, cur.getString(1), cur.getLong(2), false)) added++;
            }
        } catch (SecurityException ignored) {
            return 0;
        }
        Db.changed(c);
        return added;
    }
}
