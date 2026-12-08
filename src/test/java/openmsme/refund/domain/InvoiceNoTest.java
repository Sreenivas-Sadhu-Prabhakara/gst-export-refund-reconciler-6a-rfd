package openmsme.refund.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class InvoiceNoTest {

    @Test
    void exactKeyOnlyIgnoresCaseAndSurroundingSpace() {
        assertEquals("EXP/1", InvoiceNo.exact("  exp/1 "));
        assertNotEquals(InvoiceNo.exact("EXP/1"), InvoiceNo.exact("EXP-1"));
    }

    @Test
    void looseKeyTiesTheSameInvoiceTypedDifferently() {
        assertEquals(InvoiceNo.loose("EXP/0012/24-25"), InvoiceNo.loose("exp-12-2425"));
        assertEquals(InvoiceNo.loose("EXP/102/26-27"), InvoiceNo.loose("EXP-102-26-27"));
        assertEquals(InvoiceNo.loose("INV 007"), InvoiceNo.loose("INV7"));
        assertNotEquals(InvoiceNo.loose("EXP/102"), InvoiceNo.loose("EXP/1020"));
        assertNotEquals(InvoiceNo.loose("A1B2"), InvoiceNo.loose("A12B"));
    }

    @Test
    void checksRule46Shape() {
        assertEquals("", InvoiceNo.problem("EXP/101/26-27"));
        assertTrue(InvoiceNo.problem("EXPORT/2026-27/000101").contains("16"));
        assertTrue(InvoiceNo.problem("EXP#101").contains("characters other than"));
        assertTrue(InvoiceNo.problem(" ").contains("blank"));
    }
}
