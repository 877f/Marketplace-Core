package com.marketplace.economy;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Money is always a {@code long} count of copper. 1 gold = 10 silver = 100 copper.
 */
public final class Money {
    public static final long COPPER = 1;
    public static final long SILVER = 10;
    public static final long GOLD = 100;

    private static final Pattern PART = Pattern.compile("(\\d+)([gsc]?)");

    private Money() {}

    /** Formats an amount as tiers, e.g. {@code 1234 -> "12g 3s 4c"}. Zero prints as {@code "0c"}. */
    public static String format(long copper) {
        if (copper == 0) return "0c";
        StringBuilder sb = new StringBuilder();
        if (copper < 0) {
            sb.append('-');
            copper = -copper;
        }
        long g = copper / GOLD;
        long s = (copper % GOLD) / SILVER;
        long c = copper % SILVER;
        if (g > 0) sb.append(String.format(Locale.ROOT, "%,d", g)).append("g ");
        if (s > 0) sb.append(s).append("s ");
        if (c > 0) sb.append(c).append("c ");
        return sb.toString().trim();
    }

    /**
     * Parses {@code "150"}, {@code "1g5s"}, {@code "2s"}, {@code "30c"}, {@code "1g 2s 3c"}.
     * A bare number is copper. Returns -1 if the text is not a valid amount.
     */
    public static long parse(String text) {
        if (text == null) return -1;
        String t = text.toLowerCase(Locale.ROOT).replace(" ", "").replace(",", "");
        if (t.isEmpty()) return -1;
        Matcher m = PART.matcher(t);
        long total = 0;
        int pos = 0;
        while (m.find()) {
            if (m.start() != pos) return -1;
            pos = m.end();
            long n;
            try {
                n = Long.parseLong(m.group(1));
            } catch (NumberFormatException e) {
                return -1;
            }
            long unit = switch (m.group(2)) {
                case "g" -> GOLD;
                case "s" -> SILVER;
                default -> COPPER;
            };
            try {
                total = Math.addExact(total, Math.multiplyExact(n, unit));
            } catch (ArithmeticException e) {
                return -1;
            }
        }
        return pos == t.length() ? total : -1;
    }
}
