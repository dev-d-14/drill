package app.hisaab;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a bank SMS or a PhonePe / slice notification into a spend, or null if the text is not one.
 * Pure Java so it can be unit-tested without a phone.
 */
final class Parser {

    static final class Txn {
        long paise;
        String merchant = "";
        String vpa = "";
        String ref = "";
        String last4 = "";

        @Override
        public String toString() {
            return paise + " " + merchant + " " + vpa + " " + ref;
        }
    }

    private Parser() {
    }

    // Anything that talks about money but did not actually leave the account.
    private static final Pattern REJECT = Pattern.compile(
            "\\botp\\b|one time password|verification code|\\brequested\\b|collect request|requesting"
                    + "|\\bis due\\b|\\bdue (on|by|date)\\b|will be (debited|deducted|charged)|to be debited"
                    + "|\\bfailed\\b|\\bdeclined\\b|unsuccessful|could not be|\\breversed\\b|\\brefund"
                    + "|mandate (created|registered|set)|autopay (is )?(set|registered|created)"
                    + "|\\bminimum amount\\b|\\bstatement\\b|\\bpre-?approved\\b|\\boffer\\b|\\bwin\\b|\\bclaim\\b"
                    + "|\\breminder\\b|\\bscheduled\\b");

    private static final Pattern SPEND = Pattern.compile(
            "\\bdebited\\b|\\bdebit\\b|\\bpaid\\b|\\bsent\\b|\\bspent\\b|payment of|\\bpurchase\\b"
                    + "|\\bwithdrawn\\b|\\bwithdrawal\\b|\\btransferred\\b|\\btxn of\\b|\\bdr\\b|\\bpaying\\b");

    // A credit with no debit word anywhere is income, not a spend.
    private static final Pattern CREDIT_ONLY = Pattern.compile("\\bcredited\\b|\\breceived\\b|\\bcashback\\b");

    private static final String NUM = "([0-9][0-9,]*(?:\\.[0-9]{1,2})?)";
    private static final Pattern AMOUNT = Pattern.compile("(?:rs\\.?|inr|₹)\\s*" + NUM);
    private static final Pattern AMOUNT_BARE = Pattern.compile(
            "(?:debited|deducted|spent|paid|sent)\\s+(?:by|for|with|of)?\\s*" + NUM);

    private static final Pattern VPA = Pattern.compile("([a-z0-9][a-z0-9._\\-]{1,}@[a-z][a-z0-9]{1,})");
    private static final Pattern REF = Pattern.compile(
            "(?:utr|ref(?:erence)?(?:\\s*no)?|upi(?:\\s*ref)?(?:\\s*no)?|txn\\s*id|rrn)[:.\\s#-]*([0-9]{9,16})");
    private static final Pattern LAST4 = Pattern.compile(
            "(?:a/c|ac|acct|account|card)(?:\\s*no)?\\.?\\s*(?:x+|\\*+|ending\\s*(?:in\\s*)?)?\\s*[x*]*([0-9]{3,4})\\b");

    private static final String END = "(?=\\s+(?:on|via|from|using|ref|refno|upi|utr|at|avl|avbl|bal|for|thru|through|txn|is|was|has|dated|not)\\b|[.,;:()\\n]|\\s+-|$)";
    private static final Pattern[] MERCHANT = {
            Pattern.compile("\\bto\\s*:?\\s+(?:vpa\\s+)?([a-z0-9._\\-]+@[a-z][a-z0-9]+)"),
            Pattern.compile("upi/p2[am]/[0-9]+/(.+?)" + END),
            Pattern.compile("(?:paid|sent)\\s+(?:rs\\.?|inr|₹)?\\s*[0-9,]+(?:\\.[0-9]{1,2})?\\s+to\\s+(.+?)" + END),
            Pattern.compile("(?:paid|sent|payment)\\s+to\\s+(.+?)" + END),
            Pattern.compile("trf\\s+to\\s+(.+?)" + END),
            Pattern.compile(";\\s*([^;]+?)\\s+credited"),
            Pattern.compile("info:?\\s*upi/[^/]*/[^/]*/([^/\\s][^/]*)"),
            Pattern.compile("\\bto\\s*:?\\s+(?:vpa\\s+)?(.+?)" + END),
            Pattern.compile("\\bat\\s+(.+?)" + END),
            Pattern.compile("\\btowards\\s+(.+?)" + END),
    };

    static Txn parse(String raw) {
        if (raw == null) return null;
        String s = raw.toLowerCase(Locale.ROOT).replace(' ', ' ').replaceAll("\\s+", " ").trim();
        if (s.length() < 8) return null;
        if (REJECT.matcher(s).find()) return null;
        if (!SPEND.matcher(s).find()) return null;
        // "credited" alone is income; "debited ... credited to X" is still a spend.
        if (CREDIT_ONLY.matcher(s).find() && !Pattern.compile("\\bdebited\\b|\\bpaid\\b|\\bsent\\b|\\bspent\\b").matcher(s).find())
            return null;

        long paise = amount(s);
        if (paise <= 0) return null;

        Txn t = new Txn();
        t.paise = paise;
        Matcher r = REF.matcher(s);
        if (r.find()) t.ref = r.group(1);
        else {
            Matcher r2 = Pattern.compile("upi/p2[am]/([0-9]{9,16})").matcher(s);
            if (r2.find()) t.ref = r2.group(1);
        }
        Matcher l = LAST4.matcher(s);
        if (l.find()) t.last4 = l.group(1);
        Matcher v = VPA.matcher(s);
        while (v.find()) {
            String cand = v.group(1);
            if (!cand.contains(".com") && !cand.endsWith("@gmail")) {
                t.vpa = cand;
                break;
            }
        }
        t.merchant = merchant(s, t.vpa);
        return t;
    }

    private static long amount(String s) {
        Matcher m = AMOUNT.matcher(s);
        while (m.find()) {
            int start = m.start();
            String before = s.substring(Math.max(0, start - 18), start);
            if (before.matches(".*(bal|balance|limit|avl|avbl|available)[ :.a-z]*$")) continue;
            long p = toPaise(m.group(1));
            if (p > 0) return p;
        }
        Matcher b = AMOUNT_BARE.matcher(s);
        if (b.find()) return toPaise(b.group(1));
        return 0;
    }

    static long toPaise(String num) {
        try {
            String n = num.replace(",", "");
            if (n.endsWith(".")) n = n.substring(0, n.length() - 1);
            return Math.round(Double.parseDouble(n) * 100);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String merchant(String s, String vpa) {
        for (Pattern p : MERCHANT) {
            Matcher m = p.matcher(s);
            while (m.find()) {
                String name = clean(m.group(1));
                if (name.isEmpty()) continue;
                // "to your a/c", "to 9876543210" and the like are not names.
                if (name.matches("(your|you|a/c|ac|acct|account|the|bank|upi|mobile|beneficiary).*")) continue;
                if (name.matches("[x*0-9 ]+")) continue;
                if (name.contains("@")) {
                    String local = name.substring(0, name.indexOf('@'));
                    return local.matches("[0-9]{10}.*") ? "" : pretty(local.replaceAll("[._-]+", " "));
                }
                return pretty(name);
            }
        }
        if (!vpa.isEmpty()) {
            String local = vpa.substring(0, vpa.indexOf('@'));
            if (!local.matches("[0-9]{10}.*")) return pretty(local.replaceAll("[._-]+", " "));
        }
        return "";
    }

    private static String clean(String n) {
        n = n.replaceAll("^(mr|mrs|ms|m/s|shri|sri)\\.?\\s+", "")
                .replaceAll("\\s+(successfully|is|was)$", "")
                .replaceAll("[\"'*]+", "")
                .trim();
        if (n.length() > 40) n = n.substring(0, 40).trim();
        return n;
    }

    static String pretty(String n) {
        n = n.trim();
        if (n.isEmpty()) return n;
        StringBuilder b = new StringBuilder();
        for (String w : n.split(" ")) {
            if (w.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return b.toString();
    }

    /** A stable key for a merchant, so a category you pick once applies to every later payment there. */
    static String key(String merchant, String vpa) {
        String base = !merchant.isEmpty() ? merchant : vpa;
        return base.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }
}
