package openmsme.refund.domain;

import java.util.ArrayList;
import java.util.List;

/** The reconciliation as CSV: one line per invoice, with every finding, for a CA or a spreadsheet. */
public final class Report {

    private Report() {
    }

    public static String csv(Reconciler.Result r) {
        StringBuilder b = new StringBuilder();
        b.append(Csv.line(List.of("Invoice number", "Return period", "Export type", "Status", "Blockers",
                "Invoice date (6A)", "Port", "SB number", "SB date", "Value (6A)", "Value (SB)", "IGST (6A)",
                "IGST (SB)", "IGST refundable", "Zero-rated turnover", "EGM filed", "Matched by", "Findings")));
        for (ExportCase c : r.cases()) {
            ExportDoc g = c.gstr1();
            ExportDoc s = c.sb();
            List<String> findings = new ArrayList<>();
            for (Finding f : c.findings()) {
                findings.add(f.severity() + " " + f.code() + ": " + f.message());
            }
            b.append(Csv.line(List.of(c.invoiceNo(), c.period(), c.mode() == null ? "" : c.mode().name(),
                    c.status().label(), Long.toString(c.blockers()),
                    g == null || g.invoiceDate() == null ? "" : g.invoiceDate().toString(),
                    g != null ? g.port() : s != null ? s.port() : "",
                    g != null && !g.sbNo().isEmpty() ? g.sbNo() : s != null ? s.sbNo() : "",
                    g != null && g.sbDate() != null ? g.sbDate().toString() : s != null && s.sbDate() != null ? s.sbDate().toString() : "",
                    g == null ? "" : Money.plain(g.value()), s == null ? "" : Money.plain(s.value()),
                    g == null ? "" : Money.plain(g.igst()), s == null ? "" : Money.plain(s.igst()),
                    Money.plain(c.igstRefund()), Money.plain(c.zeroRatedTurnover()),
                    s == null ? "" : s.egmFiled() ? "yes" : "no", c.matchedBy(), String.join(" | ", findings))));
        }
        return b.toString();
    }
}
