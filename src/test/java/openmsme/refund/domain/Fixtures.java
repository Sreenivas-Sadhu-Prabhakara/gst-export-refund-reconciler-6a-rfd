package openmsme.refund.domain;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The worked example shipped in web/samples: seven export invoices for October 2026. */
final class Fixtures {

    static final String GSTIN = "29ABCDE1234F1Z5";

    private Fixtures() {
    }

    static String sample(String name) {
        try (InputStream in = Fixtures.class.getResourceAsStream("/web/samples/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<ExportDoc> docs() {
        List<ExportDoc> all = new ArrayList<>();
        int n = 1;
        for (Object[] f : new Object[][] {{Source.BOOKS, "books.csv"}, {Source.GSTR1, "gstr1-6a.csv"},
                {Source.ICEGATE, "shipping-bills.csv"}}) {
            for (ExportDoc d : DocImport.parse((Source) f[0], sample((String) f[1]))) {
                all.add(d.withId("X" + n++));
            }
        }
        return all;
    }

    static Settings settings() {
        Settings d = Settings.DEFAULTS;
        return new Settings(GSTIN, d.valueTolerance(), d.igstTolerance(), d.limitationYears(), d.ackDays(),
                d.provisionalDays(), d.ackDaysNow(), d.provisionalWorkingDays(), d.provisionalPercent(), d.finalDays(), d.interestBasisPoints());
    }

    static Reconciler.Result example() {
        return Reconciler.run(docs(), Map.of("2026-10", Money.parse("4,41,900.00")), settings());
    }

    static ExportCase find(Reconciler.Result r, String invoiceNo) {
        return r.cases().stream().filter(c -> c.invoiceNo().equals(invoiceNo)).findFirst().orElseThrow();
    }

    static List<String> codes(ExportCase c) {
        return c.findings().stream().map(Finding::code).toList();
    }
}
