package openmsme.refund.domain;

import java.math.BigInteger;
import java.math.RoundingMode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Works out where an RFD-01 claim stands: the rule 89(4) ceiling, the time
 * limit for filing, the dates each next step is due by, what has been paid,
 * and the interest running on a refund paid late. Pure: everything comes in
 * as arguments, including today.
 */
public final class ClaimTracker {

    /**
     * @param claim           the claim as recorded
     * @param status          where it stands, in words
     * @param invoices        WOPAY export invoices whose return period falls inside the claim
     * @param blockedInvoices how many of those have a blocker
     * @param goodsTurnover   zero-rated goods turnover used (entered, or summed from the invoices)
     * @param maxRefund       rule 89(4) ceiling; null until Net ITC and adjusted total turnover are entered
     * @param relevantDate    the relevant date used for the time limit; null if unknown
     * @param lastDateToFile  relevant date + the limitation period
     * @param filedOn         the latest RFD-01 filing (a deficiency memo restarts it); null if not filed
     * @param arn             its ARN
     * @param ackDue          acknowledgement or deficiency memo due by; from 1 November 2026 the claim is deemed acknowledged after it
     * @param provisionalDue  provisional order due by (after acknowledgement, or after the deemed one)
     * @param finalDue        final order due by; interest runs after this date
     * @param provisionalExpected the provisional share of the amount claimed
     * @param sanctioned      amount in the final order (0 until then)
     * @param paid            total received
     * @param outstanding     still to come
     * @param interestOnLatePayments interest earned on amounts already paid after the due date
     * @param interestAccruing interest to today on the amount still outstanding after the due date
     * @param findings        blockers first
     */
    public record View(Claim claim, String status, List<ExportCase> invoices, int blockedInvoices, long goodsTurnover,
            Long maxRefund, LocalDate relevantDate, LocalDate lastDateToFile, LocalDate filedOn, String arn,
            LocalDate ackDue, LocalDate provisionalDue, LocalDate finalDue, long provisionalExpected, long sanctioned,
            long paid, long outstanding, long interestOnLatePayments, long interestAccruing, List<Finding> findings) {
    }

    private ClaimTracker() {
    }

    /** Rule 89(4): (zero-rated goods + services turnover) × Net ITC ÷ adjusted total turnover, rounded down to the paisa. */
    public static long rule89Ceiling(long goods, long services, long netItc, long adjustedTurnover) {
        if (adjustedTurnover <= 0) {
            throw new IllegalArgumentException("adjusted total turnover must be more than zero");
        }
        BigInteger n = BigInteger.valueOf(goods).add(BigInteger.valueOf(services)).multiply(BigInteger.valueOf(netItc));
        return n.divide(BigInteger.valueOf(adjustedTurnover)).longValueExact();
    }

    /** Simple interest for {@code days} days at {@code bps} basis points a year, half-up to the paisa. */
    public static long interest(long paise, int bps, long days) {
        if (paise <= 0 || days <= 0 || bps <= 0) {
            return 0;
        }
        BigDecimal i = BigDecimal.valueOf(paise).multiply(BigDecimal.valueOf(bps)).multiply(BigDecimal.valueOf(days))
                .divide(BigDecimal.valueOf(10000L * 365), 0, RoundingMode.HALF_UP);
        return i.longValueExact();
    }

    public static View evaluate(Claim c, List<ExportCase> allCases, Settings s, LocalDate today) {
        List<Finding> f = new ArrayList<>();
        List<ExportCase> invoices = new ArrayList<>();
        if (c.category() == Claim.Category.GOODS) {
            for (ExportCase x : allCases) {
                if (x.mode() == Mode.WOPAY && c.covers(x.period())) {
                    invoices.add(x);
                }
            }
        }
        int blocked = (int) invoices.stream().filter(x -> x.status() == ExportCase.Status.BLOCKED).count();
        long goods = c.goodsTurnover() != null ? c.goodsTurnover()
                : invoices.stream().mapToLong(ExportCase::zeroRatedTurnover).sum();

        Long max = null;
        if (c.netItc() > 0 && c.adjustedTurnover() > 0) {
            max = rule89Ceiling(goods, c.servicesTurnover(), c.netItc(), c.adjustedTurnover());
            if (goods + c.servicesTurnover() > c.adjustedTurnover()) {
                f.add(Finding.warning("TURNOVER", "Zero-rated turnover ₹" + Money.format(goods + c.servicesTurnover())
                        + " is more than the adjusted total turnover ₹" + Money.format(c.adjustedTurnover()) + ".",
                        "Adjusted total turnover includes the zero-rated turnover; one of the two figures is wrong."));
            }
            if (c.claimed() > max) {
                f.add(Finding.blocker("OVER_CEILING", "Claimed ₹" + Money.format(c.claimed()) + " is more than the rule 89(4)"
                        + " amount ₹" + Money.format(max) + ".",
                        "Reduce the claim to the formula amount; the excess will be disallowed."));
            }
        } else {
            f.add(Finding.warning("NO_FORMULA", "Net ITC and adjusted total turnover not entered.",
                    "Enter both to check the claim against the rule 89(4) formula."));
        }
        if (c.category() == Claim.Category.GOODS && invoices.isEmpty()) {
            f.add(Finding.warning("NO_INVOICES", "No export invoice under LUT (WOPAY) found in " + c.from()
                    + (c.to().equals(c.from()) ? "" : " to " + c.to()) + ".",
                    "Load Table 6A and the shipping bills for the period so each invoice in the claim can be checked."));
        }
        if (blocked > 0) {
            f.add(Finding.warning("INVOICES_BLOCKED", blocked + " of the " + invoices.size()
                    + " export invoices in this claim do not reconcile.",
                    "Fix them first: the officer checks every invoice in the claim against the shipping bill."));
        }

        boolean decidedAlready = c.events().stream().anyMatch(e -> e.kind() == ClaimEvent.Kind.SANCTIONED || e.kind() == ClaimEvent.Kind.REJECTED);
        if (c.category() == Claim.Category.GOODS && !decidedAlready) {
            turnoverCap(c, goods, invoices, max, f);
        }

        LocalDate relevant = c.relevantDate();
        if (relevant == null) {
            relevant = invoices.stream().map(ExportCase::departure).filter(d -> d != null)
                    .min(Comparator.naturalOrder()).orElse(null);
        }
        LocalDate limit = relevant == null ? null : relevant.plusYears(s.limitationYears());
        if (relevant == null) {
            f.add(Finding.warning("NO_RELEVANT_DATE", "No relevant date: enter it, or load shipping bills with the EGM date.",
                    "For goods exported by sea or air the relevant date is when the vessel or aircraft left India."));
        }

        List<ClaimEvent> ev = c.events();
        ClaimEvent lastFiled = null;
        ClaimEvent ack = null;
        long sanctioned = 0;
        long paid = 0;
        boolean rejected = false;
        boolean provisional = false;
        for (ClaimEvent e : ev) {
            switch (e.kind()) {
                case FILED -> {
                    lastFiled = e;
                    ack = null;
                }
                case ACKNOWLEDGED -> ack = e;
                case PROVISIONAL -> provisional = true;
                case SANCTIONED -> sanctioned = e.amount();
                case REJECTED -> rejected = true;
                case PAID -> paid += e.amount();
                default -> {
                }
            }
        }
        ClaimEvent last = ev.isEmpty() ? null : ev.get(ev.size() - 1);
        LocalDate filedOn = lastFiled == null ? null : lastFiled.date();

        if (filedOn == null) {
            if (limit != null && today.isAfter(limit)) {
                f.add(Finding.blocker("TIME_BARRED", "The time limit to file ran out on " + limit + ".",
                        "CGST Act s.54(1): a refund must be claimed within the limitation period from the relevant date."
                                + " Check current rules and take advice."));
            } else if (limit != null && ChronoUnit.DAYS.between(today, limit) <= 90) {
                f.add(Finding.warning("FILE_SOON", "Only " + ChronoUnit.DAYS.between(today, limit)
                        + " days left to file (last date " + limit + ").", "File the RFD-01 now."));
            }
        } else if (limit != null && ev.get(0).date().isAfter(limit)) {
            f.add(Finding.warning("FILED_LATE", "First filed on " + ev.get(0).date() + ", after the last date " + limit + ".",
                    "The claim may be rejected as time-barred. Check current rules on how a deficiency memo affects the limit."));
        }

        boolean newLimits = filedOn != null && RefundRules.newLimits(filedOn);
        LocalDate ackDue = filedOn == null ? null : filedOn.plusDays(newLimits ? s.ackDaysNow() : s.ackDays());
        // Rule 90(3A): no answer in time counts as an acknowledgement, and starts the provisional clock.
        boolean deemed = newLimits && last.kind() == ClaimEvent.Kind.FILED && today.isAfter(ackDue);
        LocalDate ackDate = ack != null ? ack.date() : deemed ? ackDue : null;
        LocalDate provDue = ackDate == null ? null
                : newLimits ? RefundRules.plusWorkingDays(ackDate, s.provisionalWorkingDays()) : ackDate.plusDays(s.provisionalDays());
        LocalDate finalDue = filedOn == null ? null : filedOn.plusDays(s.finalDays());
        long provisionalExpected = BigInteger.valueOf(c.claimed()).multiply(BigInteger.valueOf(s.provisionalPercent()))
                .divide(BigInteger.valueOf(100)).longValueExact();

        boolean decided = sanctioned > 0 || rejected;
        long base = rejected ? paid : decided ? sanctioned : c.claimed();
        long outstanding = Math.max(0, base - paid);

        long interestPaid = 0;
        long interestRunning = 0;
        if (finalDue != null) {
            for (ClaimEvent e : ev) {
                if (e.kind() == ClaimEvent.Kind.PAID && e.date().isAfter(finalDue) && !e.date().isBefore(filedOn)) {
                    interestPaid += interest(e.amount(), s.interestBasisPoints(), ChronoUnit.DAYS.between(finalDue, e.date()));
                }
            }
            if (outstanding > 0 && !rejected && today.isAfter(finalDue) && (last == null || last.kind() != ClaimEvent.Kind.DEFICIENCY)) {
                interestRunning = interest(outstanding, s.interestBasisPoints(), ChronoUnit.DAYS.between(finalDue, today));
            }
        }

        if (last != null) {
            if (filedOn.isBefore(RefundRules.CHANGED) && !today.isBefore(RefundRules.CHANGED)
                    && (last.kind() == ClaimEvent.Kind.FILED || last.kind() == ClaimEvent.Kind.ACKNOWLEDGED && !provisional)) {
                f.add(Finding.warning("OLD_LIMITS", "Filed before 1 November 2026, so the dates here use the old limits: " + s.ackDays()
                        + " days to acknowledge, then " + s.provisionalDays() + " days to the provisional order.",
                        "Notification 05/2026-CT does not say whether the new limits of " + s.ackDaysNow() + " days and " + s.provisionalWorkingDays()
                                + " working days also cover claims already pending on that day. Ask the officer."));
            }
            switch (last.kind()) {
                case FILED -> {
                    if (deemed) {
                        f.add(Finding.warning("DEEMED_ACK", "No RFD-02 or RFD-03 recorded within " + s.ackDaysNow() + " days, by " + ackDue
                                + ": the claim is deemed acknowledged.", "CGST Rules, rule 90(3A): look for the RFD-02 on the portal and record it here."
                                        + " If you find a deficiency memo (RFD-03) instead, record that."));
                        if (today.isAfter(provDue)) {
                            f.add(noProvisional(provDue));
                        }
                    } else if (today.isAfter(ackDue)) {
                        f.add(Finding.warning("ACK_OVERDUE", "No acknowledgement (RFD-02) or deficiency memo (RFD-03) by "
                                + ackDue + ".", "CGST Rules, rule 90: follow up with the jurisdictional officer."));
                    }
                }
                case ACKNOWLEDGED -> {
                    if (!provisional && today.isAfter(provDue) && newLimits) {
                        f.add(noProvisional(provDue));
                    } else if (!provisional && today.isAfter(provDue)) {
                        f.add(Finding.warning("PROVISIONAL_OVERDUE", "No provisional refund order (RFD-04) by " + provDue + ".",
                                "CGST Rules, rule 91 and CGST Act s.54(6): zero-rated claims get a provisional refund."
                                        + " Follow up."));
                    }
                }
                case DEFICIENCY -> f.add(Finding.warning("REFILE", "Deficiency memo issued on " + last.date() + ".",
                        "Rectify the deficiency and file a fresh RFD-01, then record it here with the new ARN."));
                case SHOW_CAUSE -> f.add(Finding.warning("REPLY", "Notice proposing rejection (RFD-08) issued on "
                        + last.date() + ".", "Reply in RFD-09 within the time stated in the notice."));
                default -> {
                }
            }
        }
        if (finalDue != null && !decided && today.isAfter(finalDue) && (last == null || last.kind() != ClaimEvent.Kind.DEFICIENCY)) {
            f.add(Finding.warning("FINAL_OVERDUE", "No final order (RFD-06) by " + finalDue + "; interest under CGST Act"
                    + " s.56 runs from the day after.", "Follow up; claim the interest when the refund is paid."));
        }
        if (rejected) {
            f.add(Finding.blocker("REJECTED", "The claim was rejected.",
                    "An appeal is outside this tool. Check the order for the reasons and the appeal time limit."));
        }

        String status = deemed ? "Deemed acknowledged, look for RFD-02" : status(last, decided, rejected, outstanding, paid);
        f.sort(Comparator.comparing(Finding::severity));
        return new View(c, status, List.copyOf(invoices), blocked, goods, max, relevant, limit, filedOn,
                lastFiled == null ? "" : lastFiled.reference(), ackDue, provDue, finalDue, provisionalExpected, sanctioned,
                paid, outstanding, interestPaid, interestRunning, List.copyOf(f));
    }

    private static Finding noProvisional(LocalDate due) {
        return Finding.warning("PROVISIONAL_OVERDUE", "No provisional refund order (RFD-04) by " + due + ".",
                "CGST Rules, rule 91(2): the portal makes this order by itself after a risk check, so it does not come for every claim."
                        + " Look on the portal. Without it, the final order date counts. The date does not allow for public holidays.");
    }

    /** Rule 89(4)(C) capped goods turnover at 1.5 times the domestic value until 31 October 2026. */
    private static void turnoverCap(Claim c, long goods, List<ExportCase> invoices, Long max, List<Finding> f) {
        long actual = invoices.stream().mapToLong(ExportCase::zeroRatedTurnover).sum();
        boolean lower = c.goodsTurnover() != null && goods < actual;
        if (c.from().compareTo(RefundRules.FIRST_UNCAPPED_PERIOD) >= 0) {
            if (lower) {
                f.add(Finding.warning("NO_CAP_NOW", "Goods turnover entered, ₹" + Money.format(goods) + ", is less than the ₹" + Money.format(actual)
                        + " on the export invoices.", "If you entered a figure capped at 1.5 times the domestic value, clear it: that cap in rule 89(4)"
                                + " ended on 1 November 2026 and the actual export value counts."));
            }
            return;
        }
        String both = "";
        if (lower && max != null) {
            // Circular 147/03/2021-GST: adjusted total turnover counted the same capped value, so uncapping raises it by as much.
            long att = c.adjustedTurnover() + actual - goods;
            long full = rule89Ceiling(actual, c.servicesTurnover(), c.netItc(), att);
            both = " Ceiling with your figure of ₹" + Money.format(goods) + ": ₹" + Money.format(max) + ". With the ₹" + Money.format(actual)
                    + " on the invoices, and adjusted total turnover raised by the same ₹" + Money.format(actual - goods) + " to ₹" + Money.format(att)
                    + ": ₹" + Money.format(full) + ". Both take your adjusted total turnover to count the goods turnover you entered, as Circular 147/03/2021-GST asked.";
        }
        f.add(Finding.warning("CAP_UNSETTLED", "This claim covers months before November 2026, when rule 89(4) capped goods turnover at"
                + " 1.5 times the domestic value of like goods." + both,
                "Notification 05/2026-CT removed the cap from 1 November 2026 without saying whether it still binds earlier months."
                        + " If your export value is above 1.5 times the domestic value, work out both figures and take advice."));
    }

    private static String status(ClaimEvent last, boolean decided, boolean rejected, long outstanding, long paid) {
        if (last == null) {
            return "Not filed";
        }
        if (rejected) {
            return "Rejected";
        }
        if (decided) {
            return outstanding == 0 ? "Sanctioned and paid" : paid > 0 ? "Sanctioned, part paid" : "Sanctioned, awaiting payment";
        }
        return switch (last.kind()) {
            case FILED -> "Filed, awaiting acknowledgement";
            case ACKNOWLEDGED -> "Acknowledged, under scrutiny";
            case DEFICIENCY -> "Deficiency memo: rectify and refile";
            case PROVISIONAL -> "Provisional refund ordered";
            case SHOW_CAUSE -> "Notice proposing rejection: reply due";
            case REPLY -> "Reply filed, awaiting order";
            case PAID -> "Provisional refund received";
            default -> last.kind().label();
        };
    }
}
