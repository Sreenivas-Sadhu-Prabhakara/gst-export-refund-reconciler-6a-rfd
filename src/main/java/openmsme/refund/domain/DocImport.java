package openmsme.refund.domain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns a CSV export (or a paste from a spreadsheet) of one source into rows.
 * Column headers are matched loosely, so the column names of the GSTR-1
 * offline tool, an ICEGATE download and a home-made register all work:
 * "Invoice Number", "Invoice No.", "INV_NO" are the same column. The import
 * is all-or-nothing: one bad line refuses the file, naming every bad line.
 */
public final class DocImport {

    /** Field → accepted header spellings, compared with everything but letters and digits removed. */
    static final Map<String, List<String>> COLUMNS = new LinkedHashMap<>();

    static {
        COLUMNS.put("invoiceNo", List.of("invoicenumber", "invoiceno", "invno", "invoice", "invnumber"));
        COLUMNS.put("invoiceDate", List.of("invoicedate", "invdate", "dateofinvoice"));
        COLUMNS.put("period", List.of("period", "returnperiod", "taxperiod", "gstr1period", "fp"));
        COLUMNS.put("port", List.of("portcode", "port", "portofloading", "pod"));
        COLUMNS.put("sbNo", List.of("shippingbillnumber", "shippingbillno", "sbno", "sbnumber", "shippingbill",
                "billofexportnumber", "billofexportno"));
        COLUMNS.put("sbDate", List.of("shippingbilldate", "sbdate", "billofexportdate"));
        COLUMNS.put("mode", List.of("exporttype", "type", "mode", "wpaywopay", "supplytype"));
        COLUMNS.put("value", List.of("invoicevalue", "value", "totalinvoicevalue", "invvalue"));
        COLUMNS.put("taxable", List.of("taxablevalue", "taxable", "fobvalue", "fob", "fobinr"));
        COLUMNS.put("igst", List.of("igst", "igstamount", "integratedtax", "integratedtaxamount", "igstpaid", "igstvalue"));
        COLUMNS.put("gstin", List.of("gstin", "exportergstin", "gstinofexporter"));
        COLUMNS.put("egmFiled", List.of("egmfiled", "egm", "egmstatus"));
        COLUMNS.put("egmDate", List.of("egmdate", "dateofegm", "sailingdate", "dateofdeparture"));
    }

    private DocImport() {
    }

    /** Parses CSV text for one source. Row ids are left blank; the book assigns them. */
    public static List<ExportDoc> parse(Source source, String csv) {
        List<List<String>> rows = Csv.read(csv);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("the CSV is empty");
        }
        Map<String, Integer> at = headers(rows.get(0));
        if (!at.containsKey("invoiceNo") && source != Source.ICEGATE) {
            throw new IllegalArgumentException("no invoice-number column found in the header line: "
                    + String.join(", ", rows.get(0)));
        }
        if (source == Source.ICEGATE && !at.containsKey("sbNo")) {
            throw new IllegalArgumentException("no shipping-bill-number column found in the header line: "
                    + String.join(", ", rows.get(0)));
        }
        List<ExportDoc> out = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            try {
                out.add(row(source, row, at));
            } catch (IllegalArgumentException e) {
                errors.add("line " + (r + 1) + ": " + e.getMessage());
            }
        }
        if (!errors.isEmpty()) {
            int shown = Math.min(errors.size(), 8);
            throw new IllegalArgumentException("nothing imported — " + errors.size() + " bad line(s): "
                    + String.join("; ", errors.subList(0, shown)) + (errors.size() > shown ? "; …" : ""));
        }
        if (out.isEmpty()) {
            throw new IllegalArgumentException("the CSV has a header line but no rows");
        }
        return out;
    }

    static Map<String, Integer> headers(List<String> header) {
        Map<String, String> byAlias = new HashMap<>();
        for (Map.Entry<String, List<String>> e : COLUMNS.entrySet()) {
            for (String alias : e.getValue()) {
                byAlias.put(alias, e.getKey());
            }
        }
        Map<String, Integer> at = new HashMap<>();
        for (int i = 0; i < header.size(); i++) {
            String key = header.get(i).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
            String field = byAlias.get(key);
            if (field != null && !at.containsKey(field)) {
                at.put(field, i);
            }
        }
        return at;
    }

    private static ExportDoc row(Source source, List<String> row, Map<String, Integer> at) {
        String invoiceNo = get(row, at, "invoiceNo");
        String period = get(row, at, "period");
        if (period.matches("\\d{6}")) {
            // the GST portal writes the return period as MMYYYY
            period = period.substring(2) + "-" + period.substring(0, 2);
        }
        String egm = get(row, at, "egmFiled").toUpperCase(Locale.ROOT);
        var egmDate = Dates.parse(get(row, at, "egmDate"));
        boolean egmFiled = egmDate != null || egm.equals("Y") || egm.equals("YES") || egm.equals("TRUE")
                || egm.equals("1") || egm.equals("FILED");
        if (source != Source.ICEGATE) {
            egmFiled = false;
            egmDate = null;
        }
        var invoiceDate = Dates.parse(get(row, at, "invoiceDate"));
        if (source == Source.GSTR1 && period.isEmpty() && invoiceDate != null) {
            period = Dates.period(invoiceDate);
        }
        return new ExportDoc("", source, source == Source.GSTR1 ? period : "", invoiceNo, invoiceDate,
                get(row, at, "port"), get(row, at, "sbNo"), Dates.parse(get(row, at, "sbDate")),
                Mode.parse(get(row, at, "mode")), Money.parse(get(row, at, "value")),
                Money.parse(get(row, at, "taxable")), Money.parse(get(row, at, "igst")),
                source == Source.ICEGATE ? get(row, at, "gstin") : "", egmFiled, egmDate);
    }

    private static String get(List<String> row, Map<String, Integer> at, String field) {
        Integer i = at.get(field);
        return i == null || i >= row.size() ? "" : row.get(i).trim();
    }
}
