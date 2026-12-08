package openmsme.refund.domain;

import java.util.Locale;

/**
 * How the export was made zero-rated (IGST Act 2017, section 16): on payment of
 * IGST, refunded through the shipping bill (CGST Rules, rule 96); or without
 * payment under bond / LUT, with the accumulated ITC claimed in RFD-01 (rule 89).
 * GSTR-1 Table 6A carries this as the export type WPAY / WOPAY.
 */
public enum Mode {
    WPAY("With payment of IGST", "IGST refund through the shipping bill (rule 96)"),
    WOPAY("Without payment, under LUT/bond", "ITC refund claimed in RFD-01 (rule 89)");

    private final String label;
    private final String route;

    Mode(String label, String route) {
        this.label = label;
        this.route = route;
    }

    public String label() {
        return label;
    }

    public String route() {
        return route;
    }

    /** Accepts WPAY / WOPAY and the common spellings used in spreadsheets. Blank is null. */
    public static Mode parse(String s) {
        String t = s == null ? "" : s.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z]", "");
        return switch (t) {
            case "" -> null;
            case "WPAY", "WITHPAYMENT", "PAYMENT", "IGST", "Y", "YES" -> WPAY;
            case "WOPAY", "WITHOUTPAYMENT", "LUT", "BOND", "N", "NO" -> WOPAY;
            default -> throw new IllegalArgumentException("export type '" + s.trim() + "' must be WPAY or WOPAY");
        };
    }
}
