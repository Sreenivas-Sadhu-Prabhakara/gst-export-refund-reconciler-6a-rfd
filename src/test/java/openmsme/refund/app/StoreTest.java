package openmsme.refund.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import openmsme.refund.domain.Claim;
import openmsme.refund.domain.ClaimEvent;
import openmsme.refund.domain.DocImport;
import openmsme.refund.domain.Settings;
import openmsme.refund.domain.Source;

class StoreTest {

    @TempDir
    Path dir;

    @Test
    void savesAndReloadsEverything() throws IOException {
        Path file = dir.resolve("sub/data.json");
        Store s = Store.open(file);
        s.update(b -> {
            b.setSettings(new Settings("29ABCDE1234F1Z5", 50, 100, 2, 15, 7, 90, 60, 600));
            b.load(Source.GSTR1, DocImport.parse(Source.GSTR1,
                    "Invoice No,Invoice Date,Port Code,SB No,SB Date,IGST,Export Type\nA/1,2026-10-01,INNSA1,1234567,2026-10-02,180.50,WPAY\n"), false);
            b.setThreeB("2026-10", 18050L);
            b.addClaim(new Claim("", "Oct", Claim.Category.GOODS, "2026-10", "2026-10", LocalDate.of(2026, 10, 20),
                    1000L, 0, 10, 20, 5, List.of()));
            b.addEvent("C1", new ClaimEvent(ClaimEvent.Kind.FILED, LocalDate.of(2026, 11, 1), 0, "ARN", ""), LocalDate.of(2026, 12, 8));
        });
        assertTrue(Files.exists(file));
        Store again = Store.open(file);
        again.read(b -> {
            assertEquals(50, b.settings().valueTolerance());
            assertEquals(18050L, b.docs().get(0).igst());
            assertEquals("G1", b.docs().get(0).id());
            assertEquals(18050L, b.threeB().get("2026-10"));
            assertEquals(1000L, b.claim("C1").goodsTurnover());
            assertEquals(1, b.claim("C1").events().size());
            assertEquals(2, b.nextDoc());
            return null;
        });
    }

    @Test
    void aRefusedChangeIsRolledBack() throws IOException {
        Store s = Store.open(dir.resolve("data.json"));
        s.update(b -> b.setThreeB("2026-10", 1L));
        assertThrows(IllegalArgumentException.class, () -> s.update(b -> {
            b.setThreeB("2026-11", 2L);
            b.deleteDoc("nope");
        }));
        int months = s.read(b -> b.threeB().size());
        assertEquals(1, months);
    }

    @Test
    void anUnreadableFileIsReportedNotOverwritten() throws IOException {
        Path file = dir.resolve("data.json");
        Files.writeString(file, "{broken");
        assertThrows(IOException.class, () -> Store.open(file));
        assertEquals("{broken", Files.readString(file));
    }
}
