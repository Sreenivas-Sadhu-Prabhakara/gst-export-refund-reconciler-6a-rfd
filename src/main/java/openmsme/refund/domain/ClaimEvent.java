package openmsme.refund.domain;

import java.time.LocalDate;
import java.util.Locale;

/**
 * One step in the life of an RFD-01 refund claim, as recorded by the exporter
 * from the GST portal.
 *
 * @param kind      what happened
 * @param date      when
 * @param amount    paise: the amount ordered or paid, where the step has one
 * @param reference ARN, order number or payment reference
 * @param note      free text
 */
public record ClaimEvent(Kind kind, LocalDate date, long amount, String reference, String note) {

    public enum Kind {
        FILED("RFD-01", "Application filed", false),
        ACKNOWLEDGED("RFD-02", "Acknowledged", false),
        DEFICIENCY("RFD-03", "Deficiency memo", false),
        PROVISIONAL("RFD-04", "Provisional refund order", true),
        SHOW_CAUSE("RFD-08", "Notice proposing rejection", false),
        REPLY("RFD-09", "Reply to notice", false),
        SANCTIONED("RFD-06", "Final order: sanctioned", true),
        REJECTED("RFD-06", "Final order: rejected", false),
        PAID("RFD-05", "Payment advice / money received", true);

        private final String form;
        private final String label;
        private final boolean hasAmount;

        Kind(String form, String label, boolean hasAmount) {
            this.form = form;
            this.label = label;
            this.hasAmount = hasAmount;
        }

        public String form() {
            return form;
        }

        public String label() {
            return label;
        }

        public boolean hasAmount() {
            return hasAmount;
        }

        public static Kind parse(String s) {
            try {
                return valueOf(s == null ? "" : s.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("unknown claim step '" + s + "'");
            }
        }
    }

    public ClaimEvent {
        if (kind == null) {
            throw new IllegalArgumentException("a claim step needs a kind");
        }
        if (date == null) {
            throw new IllegalArgumentException("a claim step needs a date");
        }
        if (amount < 0) {
            throw new IllegalArgumentException("an amount cannot be negative");
        }
        if (!kind.hasAmount()) {
            amount = 0;
        } else if (amount == 0) {
            throw new IllegalArgumentException(kind.label() + " needs an amount");
        }
        reference = reference == null ? "" : reference.trim();
        note = note == null ? "" : note.trim();
        if (kind == Kind.FILED && reference.isEmpty()) {
            throw new IllegalArgumentException("enter the ARN the portal gave for the RFD-01");
        }
    }
}
