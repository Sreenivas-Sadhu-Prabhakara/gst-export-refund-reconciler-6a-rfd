package openmsme.refund.domain;

import java.time.LocalDate;

/**
 * One export invoice as one source records it. The same shape serves all three
 * sources; a field a source does not carry is null or zero (an invoice
 * register may not know the shipping bill yet; a shipping bill has no return
 * period). Money is whole paise.
 *
 * @param id         stable row id inside the book (B1, G1, S1 …)
 * @param source     which record this row came from
 * @param period     GSTR-1 return period YYYY-MM (Table 6A rows only)
 * @param invoiceNo  invoice number as typed in that source
 * @param invoiceDate invoice date
 * @param port       six-character port code
 * @param sbNo       shipping bill number
 * @param sbDate     shipping bill date
 * @param mode       WPAY / WOPAY; null when the source does not say
 * @param value      invoice value
 * @param taxable    taxable value
 * @param igst       IGST amount
 * @param gstin      exporter GSTIN as recorded on the shipping bill (ICEGATE rows)
 * @param egmFiled   export general manifest filed (ICEGATE rows)
 * @param egmDate    EGM date, if known — usually the date the vessel or aircraft left India
 */
public record ExportDoc(String id, Source source, String period, String invoiceNo, LocalDate invoiceDate,
        String port, String sbNo, LocalDate sbDate, Mode mode, long value, long taxable, long igst,
        String gstin, boolean egmFiled, LocalDate egmDate) {

    public ExportDoc {
        period = period == null ? "" : period.trim();
        invoiceNo = invoiceNo == null ? "" : invoiceNo.trim();
        port = port == null ? "" : port.trim().toUpperCase(java.util.Locale.ROOT);
        sbNo = sbNo == null ? "" : sbNo.trim();
        gstin = gstin == null ? "" : gstin.trim().toUpperCase(java.util.Locale.ROOT);
        if (source == null) {
            throw new IllegalArgumentException("a row needs a source");
        }
        if (invoiceNo.isEmpty() && source != Source.ICEGATE) {
            throw new IllegalArgumentException("a row needs an invoice number");
        }
        if (source == Source.ICEGATE && sbNo.isEmpty()) {
            throw new IllegalArgumentException("a shipping-bill row needs the shipping bill number");
        }
        if (!period.isEmpty() && !period.matches("\\d{4}-(0[1-9]|1[0-2])")) {
            throw new IllegalArgumentException("return period '" + period + "' must be YYYY-MM");
        }
        if (value < 0 || taxable < 0 || igst < 0) {
            throw new IllegalArgumentException("invoice " + invoiceNo + ": amounts cannot be negative");
        }
    }

    public ExportDoc withId(String newId) {
        return new ExportDoc(newId, source, period, invoiceNo, invoiceDate, port, sbNo, sbDate, mode, value, taxable,
                igst, gstin, egmFiled, egmDate);
    }

    /** Shipping-bill identity: port code + SB number. Blank when either is missing. */
    public String sbKey() {
        return sbNo.isEmpty() ? "" : port + "/" + sbNo;
    }
}
