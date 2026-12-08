package openmsme.refund.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

class ClaimTrackerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 8);

    private static Claim october(long claimed) {
        return new Claim("C1", "Oct LUT", Claim.Category.GOODS, "2026-10", "2026-10", null, null, 0,
                Money.parse("2,40,000"), Money.parse("40,00,000"), claimed, List.of());
    }

    private static ClaimEvent ev(ClaimEvent.Kind k, String date, String amount) {
        return new ClaimEvent(k, LocalDate.parse(date), Money.parse(amount), k == ClaimEvent.Kind.FILED ? "AA2911260012345" : "", "");
    }

    private static ClaimTracker.View view(Claim c, LocalDate today) {
        return ClaimTracker.evaluate(c, Fixtures.example().cases(), Fixtures.settings(), today);
    }

    @Test
    void rule89CeilingIsTheFormulaRoundedDown() {
        assertEquals(Money.parse("90,000"), ClaimTracker.rule89Ceiling(Money.parse("15,00,000"), 0,
                Money.parse("2,40,000"), Money.parse("40,00,000")));
        assertEquals(33, ClaimTracker.rule89Ceiling(1, 0, 100, 3));
        assertThrows(IllegalArgumentException.class, () -> ClaimTracker.rule89Ceiling(1, 0, 1, 0));
    }

    @Test
    void interestIsSimpleDailyInterestRoundedToThePaisa() {
        // ₹90,000 at 6% for 73 days = ₹1,080.00
        assertEquals(Money.parse("1,080"), ClaimTracker.interest(Money.parse("90,000"), 600, 73));
        assertEquals(0, ClaimTracker.interest(Money.parse("90,000"), 600, 0));
    }

    @Test
    void anUnfiledClaimPicksUpItsInvoicesAndRelevantDate() {
        ClaimTracker.View v = view(october(Money.parse("90,000")), TODAY);
        assertEquals("Not filed", v.status());
        assertEquals(3, v.invoices().size());
        assertEquals(1, v.blockedInvoices());
        assertEquals(Money.parse("15,00,000"), v.goodsTurnover());
        assertEquals(Money.parse("90,000"), v.maxRefund());
        // earliest EGM date among EXP/105, 106, 107
        assertEquals(LocalDate.of(2026, 10, 20), v.relevantDate());
        assertEquals(LocalDate.of(2028, 10, 20), v.lastDateToFile());
        assertNull(v.filedOn());
        assertTrue(v.findings().stream().anyMatch(f -> f.code().equals("INVOICES_BLOCKED")));
    }

    @Test
    void overclaimingIsABlocker() {
        ClaimTracker.View v = view(october(Money.parse("95,000")), TODAY);
        assertEquals(Finding.Severity.BLOCKER, v.findings().get(0).severity());
        assertEquals("OVER_CEILING", v.findings().get(0).code());
    }

    @Test
    void timeLimitWarnsThenBars() {
        Claim c = october(Money.parse("90,000"));
        assertTrue(view(c, LocalDate.of(2028, 8, 1)).findings().stream().anyMatch(f -> f.code().equals("FILE_SOON")));
        assertTrue(view(c, LocalDate.of(2028, 10, 21)).findings().stream().anyMatch(f -> f.code().equals("TIME_BARRED")));
    }

    @Test
    void tracksDueDatesThroughToLatePaymentAndInterest() {
        Claim c = october(Money.parse("90,000"))
                .add(ev(ClaimEvent.Kind.FILED, "2026-11-02", "0"), TODAY);
        ClaimTracker.View filed = view(c, TODAY);
        assertEquals("Filed, awaiting acknowledgement", filed.status());
        assertEquals(LocalDate.of(2026, 11, 17), filed.ackDue());
        assertEquals(LocalDate.of(2027, 1, 1), filed.finalDue());
        assertEquals(Money.parse("81,000"), filed.provisionalExpected());
        assertTrue(filed.findings().stream().anyMatch(f -> f.code().equals("ACK_OVERDUE")));

        c = c.add(ev(ClaimEvent.Kind.ACKNOWLEDGED, "2026-11-12", "0"), TODAY);
        ClaimTracker.View acked = view(c, TODAY);
        assertEquals(LocalDate.of(2026, 11, 19), acked.provisionalDue());
        assertTrue(acked.findings().stream().anyMatch(f -> f.code().equals("PROVISIONAL_OVERDUE")));

        LocalDate later = LocalDate.of(2027, 6, 1);
        c = c.add(ev(ClaimEvent.Kind.PROVISIONAL, "2026-11-20", "81,000"), later)
                .add(ev(ClaimEvent.Kind.PAID, "2026-11-25", "81,000"), later);
        ClaimTracker.View prov = view(c, LocalDate.of(2026, 12, 1));
        assertEquals("Provisional refund received", prov.status());
        assertEquals(Money.parse("9,000"), prov.outstanding());
        assertEquals(0, prov.interestAccruing());

        // final order 2027-02-10 sanctions ₹88,000; the balance ₹7,000 is paid on 2027-03-15, 73 days late
        c = c.add(ev(ClaimEvent.Kind.SANCTIONED, "2027-02-10", "88,000"), later);
        ClaimTracker.View sanctioned = view(c, LocalDate.of(2027, 2, 20));
        assertEquals("Sanctioned, part paid", sanctioned.status());
        assertEquals(Money.parse("7,000"), sanctioned.outstanding());
        assertEquals(ClaimTracker.interest(Money.parse("7,000"), 600, 50), sanctioned.interestAccruing());

        c = c.add(ev(ClaimEvent.Kind.PAID, "2027-03-15", "7,000"), later);
        ClaimTracker.View done = view(c, later);
        assertEquals("Sanctioned and paid", done.status());
        assertEquals(0, done.outstanding());
        assertEquals(Money.parse("84"), done.interestOnLatePayments());
        assertEquals(0, done.interestAccruing());
    }

    @Test
    void aDeficiencyMemoRestartsTheClockOnRefiling() {
        Claim c = october(Money.parse("90,000"))
                .add(ev(ClaimEvent.Kind.FILED, "2026-11-02", "0"), TODAY)
                .add(ev(ClaimEvent.Kind.DEFICIENCY, "2026-11-10", "0"), TODAY);
        assertEquals("Deficiency memo: rectify and refile", view(c, TODAY).status());
        assertTrue(view(c, TODAY).findings().stream().anyMatch(f -> f.code().equals("REFILE")));
        c = c.add(new ClaimEvent(ClaimEvent.Kind.FILED, LocalDate.of(2026, 11, 20), 0, "AA2911260054321", ""), TODAY);
        ClaimTracker.View v = view(c, TODAY);
        assertEquals(LocalDate.of(2026, 11, 20), v.filedOn());
        assertEquals("AA2911260054321", v.arn());
        assertEquals(LocalDate.of(2027, 1, 19), v.finalDue());
    }

    @Test
    void stepsAreValidated() {
        Claim c = october(Money.parse("90,000"));
        assertThrows(IllegalStateException.class, () -> c.add(ev(ClaimEvent.Kind.ACKNOWLEDGED, "2026-11-02", "0"), TODAY));
        assertThrows(IllegalArgumentException.class, () -> c.add(ev(ClaimEvent.Kind.FILED, "2026-12-09", "0"), TODAY));
        assertThrows(IllegalArgumentException.class, () -> new ClaimEvent(ClaimEvent.Kind.FILED, TODAY, 0, "", ""));
        assertThrows(IllegalArgumentException.class, () -> new ClaimEvent(ClaimEvent.Kind.PAID, TODAY, 0, "", ""));
        Claim filed = c.add(ev(ClaimEvent.Kind.FILED, "2026-11-02", "0"), TODAY);
        assertThrows(IllegalArgumentException.class, () -> filed.add(ev(ClaimEvent.Kind.ACKNOWLEDGED, "2026-11-01", "0"), TODAY));
        assertThrows(IllegalStateException.class, () -> filed.add(ev(ClaimEvent.Kind.FILED, "2026-11-03", "0"), TODAY));
        assertThrows(IllegalArgumentException.class, () -> filed.add(ev(ClaimEvent.Kind.PAID, "2026-11-03", "90,000.01"), TODAY));
        assertThrows(IllegalArgumentException.class, () -> filed.add(ev(ClaimEvent.Kind.SANCTIONED, "2026-11-03", "1,00,000"), TODAY));
        Claim rejected = filed.add(ev(ClaimEvent.Kind.REJECTED, "2026-11-30", "0"), TODAY);
        assertEquals("Rejected", view(rejected, TODAY).status());
        assertThrows(IllegalStateException.class, () -> rejected.add(ev(ClaimEvent.Kind.PAID, "2026-12-01", "10"), TODAY));
        assertThrows(IllegalArgumentException.class, () -> new Claim("", "", null, "2026-10", "2026-09", null, null, 0, 0, 0, 0, List.of()));
    }

    @Test
    void servicesClaimsUseTheEnteredTurnover() {
        Claim s = new Claim("C2", "", Claim.Category.SERVICES, "2026-10", "2026-12", LocalDate.of(2026, 12, 31), null,
                Money.parse("10,00,000"), Money.parse("1,00,000"), Money.parse("20,00,000"), Money.parse("50,000"), List.of());
        ClaimTracker.View v = view(s, TODAY);
        assertEquals(0, v.invoices().size());
        assertEquals(Money.parse("50,000"), v.maxRefund());
        assertEquals(LocalDate.of(2028, 12, 31), v.lastDateToFile());
    }
}
