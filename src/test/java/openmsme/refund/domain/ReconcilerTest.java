package openmsme.refund.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class ReconcilerTest {

    private static ExportDoc g(String inv, String sb, long igst) {
        return new ExportDoc("G", Source.GSTR1, "2026-10", inv, LocalDate.of(2026, 10, 1), "INNSA1", sb,
                LocalDate.of(2026, 10, 2), igst > 0 ? Mode.WPAY : Mode.WOPAY, 100000, 100000, igst, "", false, null);
    }

    private static ExportDoc sb(String inv, String sb, long igst, boolean egm) {
        return new ExportDoc("S", Source.ICEGATE, "", inv, LocalDate.of(2026, 10, 1), "INNSA1", sb,
                LocalDate.of(2026, 10, 2), null, 100000, 100000, igst, Fixtures.GSTIN, egm, null);
    }

    private static Reconciler.Result run(ExportDoc... docs) {
        // GSTR-3B covers everything, so only the row-level checks speak
        return Reconciler.run(List.of(docs), Map.of("2026-10", 1_000_000_000L), Fixtures.settings());
    }

    @Test
    void theWorkedExampleSortsSevenInvoices() {
        Reconciler.Result r = Fixtures.example();
        assertEquals(7, r.cases().size());
        assertEquals(ExportCase.Status.READY, Fixtures.find(r, "EXP/101/26-27").status());
        assertEquals(ExportCase.Status.READY, Fixtures.find(r, "EXP/105/26-27").status());

        ExportCase c102 = Fixtures.find(r, "EXP/102/26-27");
        assertEquals(List.of("INVOICE_NO"), Fixtures.codes(c102));
        assertTrue(c102.findings().get(0).message().contains("typed differently"));
        assertEquals("6A ↔ shipping bill by port and SB number", c102.matchedBy().split("; ")[1]);

        assertEquals(List.of("SB_DATE"), Fixtures.codes(Fixtures.find(r, "EXP/103/26-27")));
        assertEquals(List.of("EGM"), Fixtures.codes(Fixtures.find(r, "EXP/104/26-27")));

        ExportCase c106 = Fixtures.find(r, "EXP/106/26-27");
        assertEquals(List.of("NOT_IN_6A"), Fixtures.codes(c106));
        assertTrue(c106.sb() != null && c106.books() != null);

        ExportCase c107 = Fixtures.find(r, "EXP/107/26-27");
        assertEquals(ExportCase.Status.CHECK, c107.status());
        assertEquals(List.of("VALUE"), Fixtures.codes(c107));

        assertEquals(2, r.count(ExportCase.Status.READY));
        assertEquals(4, r.count(ExportCase.Status.BLOCKED));
        assertEquals(Money.parse("1,80,000"), r.igst(false));
        assertEquals(Money.parse("2,61,900"), r.igst(true));

        Reconciler.PeriodCheck oct = r.periods().get(0);
        assertEquals("2026-10", oct.period());
        assertEquals(4, oct.wpayInvoices());
        assertEquals(Money.parse("4,41,900"), oct.igst6A());
        assertEquals(0, oct.shortfall());
        assertEquals(Money.parse("11,90,000"), oct.zeroRatedTurnover());
    }

    @Test
    void gstr3bShortOfTable6aBlocksEveryWpayInvoiceOfThatMonth() {
        Reconciler.Result r = Reconciler.run(Fixtures.docs(), Map.of("2026-10", Money.parse("4,00,000")), Fixtures.settings());
        assertEquals(Money.parse("41,900"), r.periods().get(0).shortfall());
        assertTrue(Fixtures.codes(Fixtures.find(r, "EXP/101/26-27")).contains("3B_SHORT"));
        assertFalse(Fixtures.codes(Fixtures.find(r, "EXP/105/26-27")).contains("3B_SHORT"));
        Reconciler.Result unknown = Reconciler.run(Fixtures.docs(), Map.of(), Fixtures.settings());
        assertEquals(ExportCase.Status.CHECK, Fixtures.find(unknown, "EXP/101/26-27").status());
        assertTrue(Fixtures.codes(Fixtures.find(unknown, "EXP/101/26-27")).contains("3B_UNKNOWN"));
    }

    @Test
    void matchesByShippingBillWhenTheInvoiceNumberIsCompletelyDifferent() {
        Reconciler.Result r = run(g("EXP/9", "1234567", 1800), sb("PROFORMA-9", "1234567", 1800, true));
        assertEquals(1, r.cases().size());
        assertEquals(List.of("INVOICE_NO"), Fixtures.codes(r.cases().get(0)));
        assertFalse(r.cases().get(0).findings().get(0).message().contains("typed differently"));
    }

    @Test
    void matchesByInvoiceNumberWhenTheSbNumberDiffers() {
        Reconciler.Result r = run(g("EXP/9", "1234567", 1800), sb("EXP/9", "7654321", 1800, true));
        assertEquals(1, r.cases().size());
        assertEquals(List.of("SB_NO"), Fixtures.codes(r.cases().get(0)));
    }

    @Test
    void reportsShippingBillsAndReturnRowsThatHaveNoPartner() {
        Reconciler.Result r = run(g("EXP/1", "1111111", 1800), sb("EXP/2", "2222222", 1800, true));
        assertEquals(2, r.cases().size());
        assertTrue(Fixtures.codes(Fixtures.find(r, "EXP/1")).contains("NO_SB"));
        assertTrue(Fixtures.codes(Fixtures.find(r, "EXP/2")).contains("NOT_IN_6A"));
        // no invoice register loaded: nothing is flagged as missing from it
        assertFalse(Fixtures.codes(Fixtures.find(r, "EXP/1")).contains("NOT_IN_BOOKS"));
    }

    @Test
    void comparesIgstAndPaymentMode() {
        assertEquals(List.of("IGST_SB_LOWER"), Fixtures.codes(run(g("A", "1", 1800), sb("A", "1", 1000, true)).cases().get(0)));
        assertEquals(List.of("IGST_6A_LOWER"), Fixtures.codes(run(g("A", "1", 1000), sb("A", "1", 1800, true)).cases().get(0)));
        ExportCase shortSb = run(g("A", "1", 180000), sb("A", "1", 100000, true)).cases().get(0);
        assertEquals(100000, shortSb.igstRefund());
        assertEquals(List.of("SB_NO_IGST"), Fixtures.codes(run(g("A", "1", 1800), sb("A", "1", 0, true)).cases().get(0)));
        assertEquals(List.of("SB_IGST_UNDER_LUT"), Fixtures.codes(run(g("A", "1", 0), sb("A", "1", 1800, true)).cases().get(0)));
        // within the rounding tolerance of ₹1
        assertEquals(ExportCase.Status.READY, run(g("A", "1", 1800), sb("A", "1", 1750, true)).cases().get(0).status());
        ExportDoc typeWrong = new ExportDoc("G", Source.GSTR1, "2026-10", "A", LocalDate.of(2026, 10, 1), "INNSA1", "1",
                LocalDate.of(2026, 10, 2), Mode.WPAY, 100000, 100000, 0, "", false, null);
        assertTrue(Fixtures.codes(run(typeWrong, sb("A", "1", 0, true)).cases().get(0)).contains("MODE_TAX"));
    }

    @Test
    void egmIsABlockerForIgstRefundsAndAWarningUnderLut() {
        assertEquals(ExportCase.Status.BLOCKED, run(g("A", "1", 1800), sb("A", "1", 1800, false)).cases().get(0).status());
        assertEquals(ExportCase.Status.CHECK, run(g("A", "1", 0), sb("A", "1", 0, false)).cases().get(0).status());
    }

    @Test
    void flagsAForeignGstinOnTheShippingBill() {
        ExportDoc other = new ExportDoc("S", Source.ICEGATE, "", "A", LocalDate.of(2026, 10, 1), "INNSA1", "1",
                LocalDate.of(2026, 10, 2), null, 100000, 100000, 1800, "27ABCDE1234F1Z5", true, null);
        assertEquals(List.of("GSTIN"), Fixtures.codes(run(g("A", "1", 1800), other).cases().get(0)));
    }

    @Test
    void flagsMissingShippingBillDetailsAndDuplicatesInTable6a() {
        ExportDoc noSb = new ExportDoc("G", Source.GSTR1, "2026-10", "A", LocalDate.of(2026, 10, 1), "", "", null,
                Mode.WOPAY, 100, 100, 0, "", false, null);
        List<String> codes = Fixtures.codes(run(noSb).cases().get(0));
        assertTrue(codes.contains("6A_SB_DETAILS"));
        assertTrue(run(noSb).cases().get(0).findings().stream().anyMatch(f -> f.message().contains("port code, shipping-bill number")));

        List<ExportDoc> docs = new ArrayList<>(List.of(g("A", "1", 0), g("A", "2", 0), sb("A", "1", 0, true), sb("A", "2", 0, true)));
        Reconciler.Result r = Reconciler.run(docs, Map.of(), Fixtures.settings());
        assertEquals(2, r.cases().size());
        assertTrue(r.cases().stream().allMatch(c -> Fixtures.codes(c).contains("DUPLICATE_6A")));
    }

    @Test
    void comparesTheRegisterWithTheReturn() {
        ExportDoc books = new ExportDoc("B", Source.BOOKS, "", "A", LocalDate.of(2026, 10, 1), "INNSA1", "1",
                LocalDate.of(2026, 10, 2), Mode.WPAY, 200000, 100000, 1800, "", false, null);
        ExportCase c = run(books, g("A", "1", 1800), sb("A", "1", 1800, true)).cases().get(0);
        assertEquals(List.of("BOOKS_VS_6A"), Fixtures.codes(c));
        assertTrue(c.findings().get(0).message().contains("value ₹2,000.00 vs ₹1,000.00"));
        ExportCase notInBooks = run(books, g("B", "2", 1800), sb("B", "2", 1800, true)).cases().stream()
                .filter(x -> x.invoiceNo().equals("B")).findFirst().orElseThrow();
        assertEquals(List.of("NOT_IN_BOOKS"), Fixtures.codes(notInBooks));
    }

    @Test
    void warnsOnRule46NumbersLateReportingAndAShippingBillBeforeTheInvoice() {
        ExportDoc odd = new ExportDoc("G", Source.GSTR1, "2026-11", "EXPORT/2026-27/000101", LocalDate.of(2026, 10, 5),
                "INNSA1", "1", LocalDate.of(2026, 10, 2), Mode.WOPAY, 100, 100, 0, "", false, null);
        ExportDoc bill = new ExportDoc("S", Source.ICEGATE, "", "EXPORT/2026-27/000101", LocalDate.of(2026, 10, 5),
                "INNSA1", "1", LocalDate.of(2026, 10, 2), null, 100, 100, 0, "", true, null);
        List<String> codes = Fixtures.codes(run(odd, bill).cases().get(0));
        assertTrue(codes.containsAll(List.of("INVOICE_FORMAT", "PERIOD", "SB_BEFORE_INVOICE")), codes.toString());
    }
}
