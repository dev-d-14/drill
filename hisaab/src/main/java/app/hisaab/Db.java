package app.hisaab;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/** Every spend, and the merchant → category choices you have made. */
final class Db extends SQLiteOpenHelper {

    static final String CHANGED = "app.hisaab.CHANGED";

    static final class Row {
        long id, ts, paise;
        String merchant, vpa, category, account, source, ref, raw;
        boolean manual;

        String name() {
            if (merchant != null && !merchant.isEmpty()) return merchant;
            if (vpa != null && !vpa.isEmpty()) return vpa;
            return "Unknown";
        }
    }

    private static Db instance;

    static synchronized Db get(Context c) {
        if (instance == null) instance = new Db(c.getApplicationContext());
        return instance;
    }

    private Db(Context c) {
        super(c, "hisaab.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE txn (id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, paise INTEGER NOT NULL,"
                + " merchant TEXT, vpa TEXT, mkey TEXT, category TEXT, account TEXT, source TEXT, ref TEXT, raw TEXT,"
                + " hash TEXT UNIQUE, manual INTEGER DEFAULT 0)");
        db.execSQL("CREATE INDEX txn_ts ON txn(ts)");
        db.execSQL("CREATE INDEX txn_mkey ON txn(mkey)");
        db.execSQL("CREATE TABLE rules (mkey TEXT PRIMARY KEY, category TEXT NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int o, int n) {
    }

    String rule(String mkey) {
        if (mkey == null || mkey.isEmpty()) return null;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT category FROM rules WHERE mkey=?", new String[]{mkey})) {
            return c.moveToFirst() ? c.getString(0) : null;
        }
    }

    /** Remembers the category for this merchant and re-files every payment there that you have not set by hand. */
    void setCategory(Context ctx, Row r, String category, boolean forMerchant) {
        SQLiteDatabase db = getWritableDatabase();
        String mkey = Parser.key(r.merchant == null ? "" : r.merchant, r.vpa == null ? "" : r.vpa);
        db.beginTransaction();
        try {
            ContentValues one = new ContentValues();
            one.put("category", category);
            one.put("manual", 1);
            db.update("txn", one, "id=?", new String[]{String.valueOf(r.id)});
            if (forMerchant && !mkey.isEmpty()) {
                ContentValues rule = new ContentValues();
                rule.put("mkey", mkey);
                rule.put("category", category);
                db.insertWithOnConflict("rules", null, rule, SQLiteDatabase.CONFLICT_REPLACE);
                ContentValues all = new ContentValues();
                all.put("category", category);
                db.update("txn", all, "mkey=? AND manual=0", new String[]{mkey});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        changed(ctx);
    }

    void delete(Context ctx, long id) {
        getWritableDatabase().delete("txn", "id=?", new String[]{String.valueOf(id)});
        changed(ctx);
    }

    List<Row> between(long from, long to) {
        List<Row> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, ts, paise, merchant, vpa, category, account, source, ref, raw, manual FROM txn"
                        + " WHERE ts>=? AND ts<? ORDER BY ts DESC",
                new String[]{String.valueOf(from), String.valueOf(to)})) {
            while (c.moveToNext()) out.add(row(c));
        }
        return out;
    }

    int count() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM txn", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    /** A payment already logged that this one is a second report of (the SMS and the app notification for one payment). */
    Row duplicateOf(long ts, long paise, String ref, String source, int rawHash) {
        SQLiteDatabase db = getReadableDatabase();
        String cols = "SELECT id, ts, paise, merchant, vpa, category, account, source, ref, raw, manual FROM txn ";
        if (ref != null && !ref.isEmpty()) {
            try (Cursor c = db.rawQuery(cols + "WHERE ref=? LIMIT 1", new String[]{ref})) {
                if (c.moveToFirst()) return row(c);
            }
        }
        long w = 20 * 60_000L;
        try (Cursor c = db.rawQuery(cols + "WHERE paise=? AND ts>? AND ts<? ORDER BY ABS(ts-?) LIMIT 5",
                new String[]{String.valueOf(paise), String.valueOf(ts - w), String.valueOf(ts + w), String.valueOf(ts)})) {
            while (c.moveToNext()) {
                Row r = row(c);
                boolean otherChannel = !kind(r.source).equals(kind(source));
                boolean sameText = r.raw != null && r.raw.hashCode() == rawHash;
                boolean refsDiffer = r.ref != null && !r.ref.isEmpty() && ref != null && !ref.isEmpty() && !r.ref.equals(ref);
                if ((otherChannel || sameText) && !refsDiffer) return r;
            }
        }
        return null;
    }

    private static String kind(String source) {
        return source != null && source.startsWith("sms") ? "sms" : "app";
    }

    long insert(ContentValues v) {
        return getWritableDatabase().insertWithOnConflict("txn", null, v, SQLiteDatabase.CONFLICT_IGNORE);
    }

    void fillIn(long id, ContentValues v) {
        getWritableDatabase().update("txn", v, "id=?", new String[]{String.valueOf(id)});
    }

    private static Row row(Cursor c) {
        Row r = new Row();
        r.id = c.getLong(0);
        r.ts = c.getLong(1);
        r.paise = c.getLong(2);
        r.merchant = c.getString(3);
        r.vpa = c.getString(4);
        r.category = c.getString(5);
        r.account = c.getString(6);
        r.source = c.getString(7);
        r.ref = c.getString(8);
        r.raw = c.getString(9);
        r.manual = c.getInt(10) == 1;
        return r;
    }

    static void changed(Context c) {
        c.sendBroadcast(new Intent(CHANGED).setPackage(c.getPackageName()));
    }
}
