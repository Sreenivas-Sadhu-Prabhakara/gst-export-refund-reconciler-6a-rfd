package openmsme.refund.domain;

/**
 * Values that change with notifications or with the exporter. Defaults are the
 * ones in force as this tool was written; every one is editable in the
 * interface, labelled "check current rules".
 *
 * @param gstin               the exporter's own GSTIN, checked against the shipping bill
 * @param valueTolerance      paise of difference in invoice / taxable value treated as rounding
 * @param igstTolerance       paise of difference in IGST treated as rounding
 * @param limitationYears     CGST Act s.54(1): years from the relevant date to file a refund claim
 * @param ackDays             CGST Rules r.90: days to acknowledge (RFD-02) or issue a deficiency memo (RFD-03)
 * @param provisionalDays     CGST Rules r.91: days after acknowledgement for the provisional order (RFD-04)
 * @param provisionalPercent  CGST Act s.54(6): share of a zero-rated claim refunded provisionally
 * @param finalDays           CGST Act s.54(7): days from a complete application to the final order
 * @param interestBasisPoints CGST Act s.56: interest on refund paid late, per year, in basis points (600 = 6%)
 */
public record Settings(String gstin, long valueTolerance, long igstTolerance, int limitationYears, int ackDays,
        int provisionalDays, int provisionalPercent, int finalDays, int interestBasisPoints) {

    public static final Settings DEFAULTS = new Settings("", 100, 100, 2, 15, 7, 90, 60, 600);

    public Settings {
        gstin = gstin == null ? "" : gstin.trim().toUpperCase(java.util.Locale.ROOT);
        if (!gstin.isEmpty() && !gstin.matches("[0-9]{2}[A-Z0-9]{13}")) {
            throw new IllegalArgumentException("a GSTIN is 15 characters: two digits of state code, then 13 letters or digits");
        }
        if (valueTolerance < 0 || igstTolerance < 0) {
            throw new IllegalArgumentException("tolerances cannot be negative");
        }
        if (limitationYears < 1 || ackDays < 1 || provisionalDays < 1 || finalDays < 1) {
            throw new IllegalArgumentException("time limits must be at least 1");
        }
        if (provisionalPercent < 0 || provisionalPercent > 100) {
            throw new IllegalArgumentException("provisional share must be 0 to 100 per cent");
        }
        if (interestBasisPoints < 0 || interestBasisPoints > 10000) {
            throw new IllegalArgumentException("interest rate must be 0 to 100 per cent");
        }
    }
}
