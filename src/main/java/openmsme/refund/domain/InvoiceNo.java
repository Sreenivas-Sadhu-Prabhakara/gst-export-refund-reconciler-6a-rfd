package openmsme.refund.domain;

import java.util.Locale;

/**
 * Invoice-number comparison. ICEGATE matches the invoice number in GSTR-1
 * Table 6A against the one on the shipping bill as text, so "EXP/001" and
 * "EXP-001" are different invoices to it. This class gives two keys: the exact
 * key (trimmed, upper case) that the match really uses, and a loose key that
 * ignores punctuation, spaces and leading zeros — used only to say "these are
 * probably the same invoice, typed differently".
 */
public final class InvoiceNo {

    /** CGST Rules, rule 46(b): a serial number of at most sixteen characters. */
    public static final int MAX_LENGTH = 16;

    private InvoiceNo() {
    }

    public static String exact(String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
    }

    /** "EXP/0012/24-25" and "exp-12-2425" both become "EXP122425". */
    public static String loose(String raw) {
        String s = exact(raw).replaceAll("[^A-Z0-9]", "");
        StringBuilder b = new StringBuilder();
        boolean inDigits = false;
        boolean leading = true;
        for (char c : s.toCharArray()) {
            boolean digit = c >= '0' && c <= '9';
            if (digit && !inDigits) {
                leading = true;
            }
            inDigits = digit;
            if (digit && leading && c == '0') {
                continue;
            }
            if (digit) {
                leading = false;
            }
            b.append(c);
        }
        return b.toString();
    }

    /**
     * Rule 46(b) shape: at most sixteen characters of letters, digits, hyphen
     * and slash. Returns a reason, or "" when the number is acceptable.
     */
    public static String problem(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) {
            return "the invoice number is blank";
        }
        if (s.length() > MAX_LENGTH) {
            return "it is " + s.length() + " characters long; rule 46(b) allows at most " + MAX_LENGTH;
        }
        if (!s.matches("[A-Za-z0-9/-]+")) {
            return "it contains characters other than letters, digits, '-' and '/'";
        }
        return "";
    }
}
