package openmsme.refund.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Rupee amounts as whole paise in a {@code long}. Nothing here touches a binary
 * float: text is parsed with {@link BigDecimal}, and any amount with more than
 * two decimal places is refused rather than silently rounded.
 */
public final class Money {

    private Money() {
    }

    /**
     * Parses "1,23,456.78", "123456.78", "₹ 1,23,456" or "-50" into paise.
     * Blank text is zero. More than two decimal places is an error.
     */
    public static long parse(String text) {
        if (text == null) {
            return 0;
        }
        String t = text.replace("₹", "").replace("Rs.", "").replace("INR", "").replace(",", "").replace(" ", "").trim();
        if (t.isEmpty()) {
            return 0;
        }
        BigDecimal d;
        try {
            d = new BigDecimal(t);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + text.trim() + "' is not an amount in rupees");
        }
        if (d.scale() > 2 && d.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("'" + text.trim() + "' has more than two decimal places");
        }
        try {
            return d.movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("'" + text.trim() + "' is too large");
        }
    }

    /** Formats paise as rupees with Indian digit grouping: 123456789 → "12,34,567.89". */
    public static String format(long paise) {
        boolean neg = paise < 0;
        long abs = Math.abs(paise);
        String rupees = Long.toString(abs / 100);
        String frac = String.format("%02d", abs % 100);
        StringBuilder b = new StringBuilder();
        int n = rupees.length();
        if (n <= 3) {
            b.append(rupees);
        } else {
            String head = rupees.substring(0, n - 3);
            int first = head.length() % 2;
            if (first == 1) {
                b.append(head, 0, 1);
            }
            for (int i = first; i < head.length(); i += 2) {
                if (b.length() > 0) {
                    b.append(',');
                }
                b.append(head, i, i + 2);
            }
            b.append(',').append(rupees, n - 3, n);
        }
        return (neg ? "-" : "") + b + "." + frac;
    }

    /** Plain decimal rupees for CSV and JSON round-trips: 12345 → "123.45". */
    public static String plain(long paise) {
        return BigDecimal.valueOf(paise, 2).toPlainString();
    }
}
