package app.hisaab;

import java.util.Locale;

/** Guesses a category from the merchant, the UPI id and the message text. */
final class Categories {

    static final String TRANSFER = "Not a spend";

    static final String[] ALL = {
            "Food", "Groceries", "Travel", "Fuel", "Shopping", "Bills & Recharge", "Subscriptions",
            "Entertainment", "Health & Fitness", "Education", "Rent", "People", "Other", TRANSFER
    };

    private static final String[][] RULES = {
            // Paying off slice or a card from the bank would count the same spend twice.
            {TRANSFER, "slice bill", "slice repay", "repayment", "credit card", "card payment", "cred club", "cred.club",
                    "@cred", "cc payment", "self transfer", "to self", "own account", "sweep", "fixed deposit", "recurring deposit",
                    "mutual fund", "groww", "zerodha", "upstox", "sip "},
            {"Food", "swiggy", "zomato", "eatsure", "domino", "pizza", "kfc", "mcdonald", "burger", "starbucks", "chai",
                    " tea ", "cafe", "coffee", "bakery", "bakers", "restaurant", "biryani", "hotel", "canteen", " mess ", "juice",
                    "sweets", "dhaba", "kitchen", "foods", "eats", "tiffin", "subway", "haldiram", "paradise", "mandi", "bawarchi"},
            {"Groceries", "zepto", "blinkit", "instamart", "bigbasket", "dmart", "d mart", "jiomart", "ratnadeep", "more retail",
                    "reliance fresh", "smart point", "kirana", "vegetable", "fruits", "supermarket", "super market", "milk",
                    "dairy", "heritage", "general store", "provision"},
            {"Travel", "uber", "ola ", "olacabs", "rapido", "metro", "hmrl", "l&t metro", "irctc", "redbus", "abhibus",
                    "makemytrip", "goibibo", "ixigo", "indigo", "air india", "akasa", "tsrtc", "tgsrtc", "apsrtc", "yulu",
                    "namma yatri", "fastag", "parking", "railway", " cab "},
            {"Fuel", "petrol", "fuel", "hpcl", "bpcl", "iocl", "indian oil", "bharat petroleum", "hindustan petroleum",
                    "filling station", "service station", "shell"},
            {"Shopping", "amazon", "flipkart", "myntra", "ajio", "meesho", "nykaa", "decathlon", "croma", "reliance digital",
                    "lenskart", "ikea", "tatacliq", "tata cliq", "snapdeal", "zudio", "westside", "trends", "max fashion",
                    "pantaloons", "h&m", "uniqlo", "boat", "electronics", "mobiles", "footwear"},
            {"Bills & Recharge", "jio", "airtel", "vodafone", "vi prepaid", "bsnl", "recharge", "electricity", "tsspdcl",
                    "tgspdcl", "water board", "hmwssb", "broadband", "act fibernet", "fibernet", " gas ", "bharatgas",
                    "indane", "dth", "tata play", "bill payment", "billdesk", "insurance", " lic "},
            {"Subscriptions", "netflix", "spotify", "prime video", "primevideo", "hotstar", "jiocinema", "youtube", "google play",
                    "googleplay", "apple", "itunes", "openai", "chatgpt", "anthropic", "claude", "github", "notion", "linkedin",
                    "medium", " aha ", "sonyliv", "zee5"},
            {"Entertainment", "bookmyshow", "pvr", "inox", "district", "cinepolis", "steam", "playstation", "gaming", "games",
                    "wonderla", "bowling"},
            {"Health & Fitness", "pharmacy", "pharma", "apollo", "medplus", "1mg", "tata 1mg", "pharmeasy", "netmeds",
                    "hospital", "clinic", "diagnostic", "labs", "medical", "chemist", "gym", "fitness", "cult.fit", "cultfit",
                    "healthify", "dental", "doctor"},
            {"Education", "college", "mgit", "university", "school", "coursera", "udemy", "unacademy", "physics wallah",
                    "book", "xerox", "stationery", "exam fee", "jntu", "gate exam", "nptel", "leetcode", "codeforces"},
            {"Rent", " rent", "pg ", "hostel", "nobroker", "society maintenance", "maintenance"},
    };

    // UPI ids that belong to shops, not people.
    private static final String[] SHOP_VPA = {"merchant", "paytmqr", "bharatpe", "razorpay", ".rzp", "rzp", "ezetap",
            "pinelabs", "store", "shop", "mart", "enterprises", "traders", "payu", "cashfree", "billdesk", "@okbiz",
            "@yesbankltd", "@hdfcbank", "@icici", "@axisbank", "@kotak", "gpay-"};

    private Categories() {
    }

    static String guess(String merchant, String vpa, String text) {
        String hay = (" " + merchant + " " + vpa + " " + text + " ").toLowerCase(Locale.ROOT);
        for (String[] rule : RULES) {
            for (int i = 1; i < rule.length; i++) {
                if (hay.contains(rule[i])) return rule[0];
            }
        }
        if (looksLikePerson(merchant, vpa)) return "People";
        return "Other";
    }

    static boolean looksLikePerson(String merchant, String vpa) {
        String v = vpa.toLowerCase(Locale.ROOT);
        String local = v.contains("@") ? v.substring(0, v.indexOf('@')) : v;
        // PhonePe merchant QR codes look like q123456789@ybl.
        if (local.matches("q[0-9]{6,}.*")) return false;
        for (String s : SHOP_VPA) if (v.contains(s)) return false;
        if (local.matches("[0-9]{10}")) return true;
        String m = merchant.toLowerCase(Locale.ROOT).trim();
        if (m.isEmpty()) return !local.isEmpty() && local.matches("[a-z.]+[0-9]{0,4}");
        return m.matches("[a-z]+( [a-z]+){0,3}") && !m.matches(".*(ltd|limited|pvt|private|services|store|centre|center|"
                + "enterprises|traders|solutions|technologies|india|retail|mart|agency|corporation).*");
    }

    static boolean counts(String category) {
        return !TRANSFER.equals(category);
    }
}
