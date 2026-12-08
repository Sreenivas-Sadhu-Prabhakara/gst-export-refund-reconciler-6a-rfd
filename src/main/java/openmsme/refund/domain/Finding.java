package openmsme.refund.domain;

/**
 * One problem found on an invoice or a claim.
 *
 * @param severity BLOCKER stops the refund; WARNING may delay or reduce it
 * @param code     short stable code, e.g. INVOICE_NO
 * @param message  what is wrong, with the values from each side
 * @param fix      what to do about it and where
 */
public record Finding(Severity severity, String code, String message, String fix) {

    public enum Severity {
        BLOCKER, WARNING
    }

    static Finding blocker(String code, String message, String fix) {
        return new Finding(Severity.BLOCKER, code, message, fix);
    }

    static Finding warning(String code, String message, String fix) {
        return new Finding(Severity.WARNING, code, message, fix);
    }
}
