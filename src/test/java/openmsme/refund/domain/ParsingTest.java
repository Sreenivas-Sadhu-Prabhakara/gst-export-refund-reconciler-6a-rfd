package openmsme.refund.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

class ParsingTest {

    @Test
    void readsDatesDayFirst() {
        LocalDate d = LocalDate.of(2026, 10, 5);
        for (String s : new String[] {"2026-10-05", "05-10-2026", "5/10/2026", "05.10.2026", "05-Oct-2026", "05-OCT-26", "5 October 2026"}) {
            assertEquals(d, Dates.parse(s), s);
        }
        assertNull(Dates.parse(" "));
        assertThrows(IllegalArgumentException.class, () -> Dates.parse("31-02-2026"));
        assertThrows(IllegalArgumentException.class, () -> Dates.parse("10/05"));
        assertEquals("2026-10", Dates.period(d));
    }

    @Test
    void readsQuotedCsvAndTabPastes() {
        List<List<String>> rows = Csv.read("a,b\r\n\"1,5\",\"say \"\"hi\"\"\"\n\n");
        assertEquals(2, rows.size());
        assertEquals(List.of("1,5", "say \"hi\""), rows.get(1));
        assertEquals(List.of("x", "y"), Csv.read("x\ty\n").get(0));
        assertThrows(IllegalArgumentException.class, () -> Csv.read("a\n\"open"));
    }

    @Test
    void writesCsvSafely() {
        assertEquals("\"a,b\"", Csv.field("a,b"));
        assertEquals("'=SUM(A1)", Csv.field("=SUM(A1)"));
        assertEquals("-50.00", Csv.field("-50.00"));
    }

    @Test
    void readsModes() {
        assertEquals(Mode.WPAY, Mode.parse("wpay"));
        assertEquals(Mode.WOPAY, Mode.parse("LUT"));
        assertEquals(Mode.WOPAY, Mode.parse("Without Payment"));
        assertNull(Mode.parse(""));
        assertThrows(IllegalArgumentException.class, () -> Mode.parse("SEZ"));
    }

    @Test
    void importsTheGstr1OfflineToolLayout() {
        List<ExportDoc> rows = DocImport.parse(Source.GSTR1, Fixtures.sample("gstr1-6a.csv"));
        assertEquals(6, rows.size());
        ExportDoc first = rows.get(0);
        assertEquals("2026-10", first.period());
        assertEquals("EXP/101/26-27", first.invoiceNo());
        assertEquals(LocalDate.of(2026, 10, 3), first.invoiceDate());
        assertEquals(Mode.WPAY, first.mode());
        assertEquals(18000000L, first.igst());
        assertEquals("INNSA1/4511201", first.sbKey());
    }

    @Test
    void importsShippingBillsWithEgm() {
        List<ExportDoc> rows = DocImport.parse(Source.ICEGATE, Fixtures.sample("shipping-bills.csv"));
        assertEquals(7, rows.size());
        assertTrue(rows.get(0).egmFiled());
        assertEquals(LocalDate.of(2026, 10, 7), rows.get(0).egmDate());
        assertFalse(rows.get(3).egmFiled());
        assertEquals(Fixtures.GSTIN, rows.get(0).gstin());
    }

    @Test
    void refusesTheWholeFileOnABadLineAndNamesIt() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> DocImport.parse(Source.BOOKS,
                "Invoice No,Invoice Date,IGST\nA1,2026-10-01,10\nA2,not a date,10\nA3,2026-10-02,1.234\n"));
        assertTrue(e.getMessage().contains("line 3"), e.getMessage());
        assertTrue(e.getMessage().contains("line 4"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> DocImport.parse(Source.BOOKS, "Date,Value\n2026-10-01,5\n"));
        assertThrows(IllegalArgumentException.class, () -> DocImport.parse(Source.ICEGATE, "Invoice No\nA1\n"));
        assertThrows(IllegalArgumentException.class, () -> DocImport.parse(Source.GSTR1, "Invoice No,Return Period\nA1,2026-13\n"));
        assertThrows(IllegalArgumentException.class, () -> DocImport.parse(Source.BOOKS, "Invoice No\n"));
    }
}
