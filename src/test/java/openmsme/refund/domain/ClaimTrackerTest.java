package openmsme.refund.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
        ClaimTracker.View filed = view(c, LocalDate.of(2026, 11, 12));
        assertEquals("Filed, awaiting acknowledgement", filed.status());
        assertEquals(LocalDate.of(2026, 11, 12), filed.ackDue());
        assertNull(filed.provisionalDue());
        assertEquals(LocalDate.of(2027, 1, 1), filed.finalDue());
        assertEquals(Money.parse("81,000"), filed.provisionalExpected());
        assertFalse(codes(filed).contains("DEEMED_ACK"), "the tenth day is still in time");

        c = c.add(ev(ClaimEvent.Kind.ACKNOWLEDGED, "2026-11-12", "0"), TODAY);
        ClaimTracker.View acked = view(c, TODAY);
        assertEquals(LocalDate.of(2026, 11, 17), acked.provisionalDue(), "three working days after Thursday the 12th");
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

    private static List<String> codes(ClaimTracker.View v) {
        return v.findings().stream().map(Finding::code).toList();
    }

    private static ClaimTracker.View filedOn(String date, LocalDate today) {
        return view(october(Money.parse("90,000")).add(ev(ClaimEvent.Kind.FILED, date, "0"), today), today);
    }

    @Test
    void theDateOfFilingPicksTheTimeLimits() {
        // last day of the old rule: 15 days, then 7 calendar days
        ClaimTracker.View old = filedOn("2026-10-31", LocalDate.of(2026, 11, 16));
        assertEquals(LocalDate.of(2026, 11, 15), old.ackDue());
        assertEquals("Filed, awaiting acknowledgement", old.status());
        assertNull(old.provisionalDue());
        assertTrue(codes(old).containsAll(List.of("ACK_OVERDUE", "OLD_LIMITS")), codes(old).toString());
        assertFalse(codes(old).contains("DEEMED_ACK"));
        // first day of the new one: 10 days, then deemed acknowledged and 3 working days
        ClaimTracker.View now = filedOn("2026-11-01", LocalDate.of(2026, 11, 12));
        assertEquals(LocalDate.of(2026, 11, 11), now.ackDue());
        assertEquals("Deemed acknowledged, look for RFD-02", now.status());
        assertEquals(LocalDate.of(2026, 11, 16), now.provisionalDue(), "Thursday, Friday, Monday");
        assertTrue(codes(now).contains("DEEMED_ACK"));
        assertFalse(codes(now).contains("ACK_OVERDUE") || codes(now).contains("OLD_LIMITS") || codes(now).contains("PROVISIONAL_OVERDUE"));
        assertTrue(codes(filedOn("2026-11-01", LocalDate.of(2026, 11, 17))).contains("PROVISIONAL_OVERDUE"));
        // the 60 days to the final order did not change
        assertEquals(LocalDate.of(2026, 12, 30), old.finalDue());
        assertEquals(LocalDate.of(2026, 12, 31), now.finalDue());
    }

    @Test
    void anOldClaimKeepsSevenCalendarDaysForTheProvisionalOrder() {
        Claim c = october(Money.parse("90,000")).add(ev(ClaimEvent.Kind.FILED, "2026-10-30", "0"), TODAY)
                .add(ev(ClaimEvent.Kind.ACKNOWLEDGED, "2026-11-05", "0"), TODAY);
        assertEquals(LocalDate.of(2026, 11, 12), view(c, TODAY).provisionalDue());
        assertFalse(codes(view(october(1).add(ev(ClaimEvent.Kind.FILED, "2026-10-30", "0"), TODAY), LocalDate.of(2026, 10, 31))).contains("OLD_LIMITS"),
                "nothing to say before the change");
    }

    @Test
    void workingDaysSkipTheWeekend() {
        LocalDate friday = LocalDate.of(2026, 11, 13);
        assertEquals(LocalDate.of(2026, 11, 18), RefundRules.plusWorkingDays(friday, 3));
        assertEquals(LocalDate.of(2026, 11, 18), RefundRules.plusWorkingDays(friday.plusDays(1), 3));
        assertEquals(LocalDate.of(2026, 11, 18), RefundRules.plusWorkingDays(friday.plusDays(2), 3));
        assertEquals(LocalDate.of(2026, 11, 19), RefundRules.plusWorkingDays(friday.plusDays(3), 3));
    }

    @Test
    void theTurnoverCapIsUnsettledBeforeNovemberAndGoneAfter() {
        // October 2026: ₹15,00,000 on the invoices; a capped ₹12,00,000 was entered, and ₹25,00,000 of domestic supplies.
        // Adjusted total turnover counts the capped figure (Circular 147/03/2021-GST): 37,00,000. Uncapped it is 40,00,000.
        Claim capped = new Claim("C1", "", Claim.Category.GOODS, "2026-10", "2026-10", null, Money.parse("12,00,000"), 0,
                Money.parse("2,40,000"), Money.parse("37,00,000"), Money.parse("77,837.83"), List.of());
        Finding both = view(capped, TODAY).findings().stream().filter(f -> f.code().equals("CAP_UNSETTLED")).findFirst().orElseThrow();
        // 12,00,000 × 2,40,000 ÷ 37,00,000 = 77,837.83; 15,00,000 × 2,40,000 ÷ 40,00,000 = 90,000.00 (not ÷ 37,00,000 = 97,297.29)
        assertTrue(both.message().contains("₹77,837.83") && both.message().contains("₹40,00,000.00: ₹90,000.00"), both.message());
        // an exporter with no domestic supplies: the uncapped ceiling is all the Net ITC, never more
        Claim allExport = new Claim("C2", "", Claim.Category.GOODS, "2026-10", "2026-10", null, Money.parse("12,00,000"), 0,
                Money.parse("2,40,000"), Money.parse("12,00,000"), Money.parse("2,40,000"), List.of());
        String m = view(allExport, TODAY).findings().stream().filter(f -> f.code().equals("CAP_UNSETTLED")).findFirst().orElseThrow().message();
        assertTrue(m.endsWith("₹15,00,000.00: ₹2,40,000.00. Both take your adjusted total turnover to count the goods turnover you entered, as Circular 147/03/2021-GST asked."), m);

        List<ExportCase> november = Reconciler.run(DocImport.parse(Source.GSTR1,
                "Invoice No,Invoice Date,Port Code,SB No,SB Date,IGST,Export Type,Taxable Value,Invoice Value\n"
                        + "A/1,2026-11-03,INNSA1,1234567,2026-11-04,0,WOPAY,15_00_000,15_00_000\n".replace("_", "")), java.util.Map.of(),
                Fixtures.settings()).cases();
        assertEquals(Money.parse("15,00,000"), november.get(0).zeroRatedTurnover());
        for (Long entered : new Long[] {null, Money.parse("12,00,000")}) {
            Claim c = new Claim("C1", "", Claim.Category.GOODS, "2026-11", "2026-11", null, entered, 0,
                    Money.parse("2,40,000"), Money.parse("40,00,000"), Money.parse("72,000"), List.of());
            List<String> codes = codes(ClaimTracker.evaluate(c, november, Fixtures.settings(), TODAY));
            assertEquals(entered != null, codes.contains("NO_CAP_NOW"));
            assertFalse(codes.contains("CAP_UNSETTLED"));
        }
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
