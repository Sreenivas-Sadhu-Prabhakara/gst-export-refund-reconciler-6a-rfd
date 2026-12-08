package openmsme.refund.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void parsesRupeeSpellingsIntoPaise() {
        assertEquals(12345678L, Money.parse("1,23,456.78"));
        assertEquals(12345678L, Money.parse("₹ 123456.78"));
        assertEquals(5000L, Money.parse("50"));
        assertEquals(150L, Money.parse("1.500"));
        assertEquals(-5000L, Money.parse("-50"));
        assertEquals(0L, Money.parse(""));
        assertEquals(0L, Money.parse(null));
    }

    @Test
    void refusesFractionsOfAPaisaAndNonsense() {
        assertThrows(IllegalArgumentException.class, () -> Money.parse("1.005"));
        assertThrows(IllegalArgumentException.class, () -> Money.parse("abc"));
        assertThrows(IllegalArgumentException.class, () -> Money.parse("99999999999999999999"));
    }

    @Test
    void formatsWithIndianGrouping() {
        assertEquals("0.05", Money.format(5));
        assertEquals("999.00", Money.format(99900));
        assertEquals("1,000.00", Money.format(100000));
        assertEquals("12,34,567.89", Money.format(123456789));
        assertEquals("1,23,45,678.00", Money.format(1234567800));
        assertEquals("-4,41,900.00", Money.format(-44190000));
        assertEquals("1234567.89", Money.plain(123456789));
    }

    @Test
    void formatAndParseRoundTrip() {
        for (long p : new long[] {0, 1, 99, 100, 123456, 987654321012L}) {
            assertEquals(p, Money.parse(Money.format(p)));
        }
    }
}
