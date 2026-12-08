package openmsme.refund.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * An RFD-01 claim for refund of accumulated input tax credit on exports made
 * without payment of tax (under LUT or bond) — CGST Rules, rule 89.
 *
 * @param id               C1, C2 …
 * @param label            the exporter's own name for it
 * @param category         goods or services
 * @param from             first return period covered, YYYY-MM
 * @param to               last return period covered, YYYY-MM
 * @param relevantDate     CGST Act s.54: for goods exported by sea or air, the date the vessel or aircraft
 *                         left India; null = take the earliest departure among the invoices linked
 * @param goodsTurnover    zero-rated turnover of goods; null = the sum of the linked WOPAY invoices
 * @param servicesTurnover zero-rated turnover of services
 * @param netItc           Net ITC of the period, as rule 89(4) defines it
 * @param adjustedTurnover adjusted total turnover of the period, as rule 89(4) defines it
 * @param claimed          the amount claimed in the application
 * @param events           steps so far, in order
 */
public record Claim(String id, String label, Category category, String from, String to, LocalDate relevantDate,
        Long goodsTurnover, long servicesTurnover, long netItc, long adjustedTurnover, long claimed,
        List<ClaimEvent> events) {

    public enum Category {
        GOODS("Export of goods without payment of tax (accumulated ITC)"),
        SERVICES("Export of services without payment of tax (accumulated ITC)");

        private final String label;

        Category(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static Category parse(String s) {
            return "SERVICES".equalsIgnoreCase(s == null ? "" : s.trim()) ? SERVICES : GOODS;
        }
    }

    public Claim {
        label = label == null ? "" : label.trim();
        from = from == null ? "" : from.trim();
        to = to == null || to.isBlank() ? from : to.trim();
        if (category == null) {
            category = Category.GOODS;
        }
        if (!from.matches("\\d{4}-(0[1-9]|1[0-2])") || !to.matches("\\d{4}-(0[1-9]|1[0-2])")) {
            throw new IllegalArgumentException("claim periods must be YYYY-MM");
        }
        if (to.compareTo(from) < 0) {
            throw new IllegalArgumentException("the claim period ends before it starts");
        }
        if ((goodsTurnover != null && goodsTurnover < 0) || servicesTurnover < 0 || netItc < 0 || adjustedTurnover < 0
                || claimed < 0) {
            throw new IllegalArgumentException("amounts cannot be negative");
        }
        events = List.copyOf(events == null ? List.of() : events);
    }

    public Claim withEvents(List<ClaimEvent> list) {
        return new Claim(id, label, category, from, to, relevantDate, goodsTurnover, servicesTurnover, netItc,
                adjustedTurnover, claimed, list);
    }

    public Claim withId(String newId) {
        return new Claim(newId, label, category, from, to, relevantDate, goodsTurnover, servicesTurnover, netItc,
                adjustedTurnover, claimed, events);
    }

    /** True when the return period falls inside this claim. */
    public boolean covers(String period) {
        return !period.isEmpty() && period.compareTo(from) >= 0 && period.compareTo(to) <= 0;
    }

    /** Validates and appends a step. Steps go in date order, start with filing, and stop at a final order. */
    public Claim add(ClaimEvent e, LocalDate today) {
        if (e.date().isAfter(today)) {
            throw new IllegalArgumentException("a step cannot be dated in the future");
        }
        List<ClaimEvent> list = new ArrayList<>(events);
        ClaimEvent last = list.isEmpty() ? null : list.get(list.size() - 1);
        if (last == null && e.kind() != ClaimEvent.Kind.FILED) {
            throw new IllegalStateException("record the RFD-01 filing (with its ARN) first");
        }
        if (last != null && e.date().isBefore(last.date())) {
            throw new IllegalArgumentException("steps go in date order: the last one is dated " + last.date());
        }
        if (last != null && last.kind() == ClaimEvent.Kind.REJECTED) {
            throw new IllegalStateException("the claim was rejected; an appeal is outside this tool");
        }
        if (e.kind() == ClaimEvent.Kind.FILED && last != null && last.kind() != ClaimEvent.Kind.DEFICIENCY) {
            throw new IllegalStateException("a fresh RFD-01 is filed only after a deficiency memo (RFD-03)");
        }
        boolean decided = list.stream().anyMatch(x -> x.kind() == ClaimEvent.Kind.SANCTIONED);
        if (decided && e.kind() != ClaimEvent.Kind.PAID) {
            throw new IllegalStateException("the final order is recorded; only payments can follow");
        }
        if (e.kind() == ClaimEvent.Kind.SANCTIONED && e.amount() > claimed) {
            throw new IllegalArgumentException("sanctioned amount exceeds the ₹" + Money.format(claimed) + " claimed");
        }
        if (e.kind() == ClaimEvent.Kind.PAID) {
            long paid = list.stream().filter(x -> x.kind() == ClaimEvent.Kind.PAID).mapToLong(ClaimEvent::amount).sum();
            long cap = list.stream().filter(x -> x.kind() == ClaimEvent.Kind.SANCTIONED).mapToLong(ClaimEvent::amount)
                    .findFirst().orElse(claimed);
            if (paid + e.amount() > cap) {
                throw new IllegalArgumentException("payments would total ₹" + Money.format(paid + e.amount())
                        + ", more than the ₹" + Money.format(cap) + (decided ? " sanctioned" : " claimed"));
            }
        }
        list.add(e);
        return withEvents(list);
    }
}
