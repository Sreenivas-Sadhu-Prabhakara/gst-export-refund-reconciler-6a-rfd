package openmsme.refund.domain;

import java.util.List;

/**
 * One export invoice seen from all three sources, with everything that stops
 * or threatens its refund.
 *
 * @param invoiceNo   the invoice number (from Table 6A if present, else the register, else the shipping bill)
 * @param books       the invoice-register row, or null
 * @param gstr1       the Table 6A row, or null
 * @param sb          the shipping-bill row, or null
 * @param mode        WPAY / WOPAY as best known, or null
 * @param matchedBy   how the rows were tied together, in words
 * @param findings    blockers first
 * @param igstRefund  WPAY: IGST refundable through the shipping bill — the lower of Table 6A and shipping bill
 * @param zeroRatedTurnover WOPAY: the taxable value that counts as zero-rated turnover in an RFD-01 claim
 */
public record ExportCase(String invoiceNo, ExportDoc books, ExportDoc gstr1, ExportDoc sb, Mode mode,
        String matchedBy, List<Finding> findings, long igstRefund, long zeroRatedTurnover) {

    public enum Status {
        READY("Ready"), CHECK("Ready, with warnings"), BLOCKED("Blocked");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public Status status() {
        boolean warn = false;
        for (Finding f : findings) {
            if (f.severity() == Finding.Severity.BLOCKER) {
                return Status.BLOCKED;
            }
            warn = true;
        }
        return warn ? Status.CHECK : Status.READY;
    }

    public long blockers() {
        return findings.stream().filter(f -> f.severity() == Finding.Severity.BLOCKER).count();
    }

    /** The GSTR-1 return period this invoice belongs to: Table 6A's, else the invoice month. */
    public String period() {
        if (gstr1 != null && !gstr1.period().isEmpty()) {
            return gstr1.period();
        }
        ExportDoc d = books != null ? books : sb;
        return d == null ? "" : Dates.period(d.invoiceDate());
    }

    /** Relevant date for a refund on goods: the EGM date if known, else the shipping-bill date. */
    public java.time.LocalDate departure() {
        if (sb != null && sb.egmDate() != null) {
            return sb.egmDate();
        }
        if (sb != null && sb.sbDate() != null) {
            return sb.sbDate();
        }
        return gstr1 != null ? gstr1.sbDate() : null;
    }
}
