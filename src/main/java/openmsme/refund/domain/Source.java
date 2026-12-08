package openmsme.refund.domain;

/** The three places one export invoice is recorded. */
public enum Source {
    BOOKS("Your invoice register"),
    GSTR1("GSTR-1 Table 6A"),
    ICEGATE("Shipping bill (ICEGATE)");

    private final String label;

    Source(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static Source parse(String s) {
        try {
            return valueOf(s == null ? "" : s.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("source must be BOOKS, GSTR1 or ICEGATE");
        }
    }
}
