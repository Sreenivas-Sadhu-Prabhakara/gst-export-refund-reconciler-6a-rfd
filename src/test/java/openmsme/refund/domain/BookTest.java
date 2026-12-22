package openmsme.refund.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

class BookTest {

    @Test
    void loadsReplacesAndDeletesRowsPerSource() {
        Book b = new Book();
        List<ExportDoc> books = DocImport.parse(Source.BOOKS, Fixtures.sample("books.csv"));
        assertEquals(7, b.load(Source.BOOKS, books, false));
        assertEquals("B1", b.docs().get(0).id());
        b.load(Source.BOOKS, books, false);
        assertEquals(14, b.docs().size());
        b.load(Source.BOOKS, books, true);
        assertEquals(7, b.docs().size());
        assertEquals("B15", b.docs().get(0).id());
        b.deleteDoc("B15");
        assertEquals(6, b.docs().size());
        assertThrows(IllegalArgumentException.class, () -> b.deleteDoc("B15"));
        assertThrows(IllegalArgumentException.class, () -> b.load(Source.GSTR1, books, false));
        assertEquals(6, b.clear(Source.BOOKS));
    }

    @Test
    void keepsGstr3bPerMonth() {
        Book b = new Book();
        b.setThreeB("2026-10", 100L);
        assertEquals(100L, b.threeB().get("2026-10"));
        b.setThreeB("2026-10", null);
        assertEquals(0, b.threeB().size());
        assertThrows(IllegalArgumentException.class, () -> b.setThreeB("Oct", 1L));
        assertThrows(IllegalArgumentException.class, () -> b.setThreeB("2026-10", -1L));
    }

    @Test
    void claimsKeepTheirStepsAndLockTheAmountOnceFiled() {
        Book b = new Book();
        Claim c = b.addClaim(new Claim("", "Oct", Claim.Category.GOODS, "2026-10", "", null, null, 0, 0, 0, 1000, List.of()));
        assertEquals("C1", c.id());
        assertEquals("2026-10", c.to());
        LocalDate today = LocalDate.of(2026, 12, 8);
        b.addEvent("C1", new ClaimEvent(ClaimEvent.Kind.FILED, today, 0, "ARN1", ""), today);
        b.updateClaim("C1", new Claim("", "October", Claim.Category.GOODS, "2026-10", "", null, null, 0, 0, 0, 1000, List.of()));
        assertEquals("October", b.claim("C1").label());
        assertEquals(1, b.claim("C1").events().size());
        assertThrows(IllegalStateException.class, () -> b.updateClaim("C1",
                new Claim("", "October", Claim.Category.GOODS, "2026-10", "", null, null, 0, 0, 0, 2000, List.of())));
        b.undoEvent("C1");
        assertThrows(IllegalStateException.class, () -> b.undoEvent("C1"));
        b.deleteClaim("C1");
        assertThrows(IllegalArgumentException.class, () -> b.claim("C1"));
    }

    @Test
    void settingsAreValidated() {
        assertThrows(IllegalArgumentException.class, () -> new Settings("29ABC", 0, 0, 2, 15, 7, 10, 3, 90, 60, 600));
        assertThrows(IllegalArgumentException.class, () -> new Settings("", -1, 0, 2, 15, 7, 10, 3, 90, 60, 600));
        assertThrows(IllegalArgumentException.class, () -> new Settings("", 0, 0, 2, 15, 7, 10, 3, 101, 60, 600));
        assertEquals("29ABCDE1234F1Z5", new Settings("29abcde1234f1z5", 0, 0, 2, 15, 7, 10, 3, 90, 60, 600).gstin());
    }
}
