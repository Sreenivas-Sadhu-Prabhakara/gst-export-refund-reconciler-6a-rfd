package openmsme.refund.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Everything one exporter keeps: the rows loaded from the three sources, the
 * IGST paid in GSTR-3B Table 3.1(b) per month, the RFD-01 claims, and the
 * settings. All changes go through here and are checked; the reconciliation
 * itself is always recomputed, never stored.
 */
public final class Book {

    private Settings settings = Settings.DEFAULTS;
    private final List<ExportDoc> docs = new ArrayList<>();
    private final Map<String, Long> threeB = new TreeMap<>();
    private final List<Claim> claims = new ArrayList<>();
    private int nextDoc = 1;
    private int nextClaim = 1;
    /** False when the settings were saved before the time limits of 1 November 2026 had fields of their own. */
    private boolean limitsReviewed = true;

    public Settings settings() {
        return settings;
    }

    public List<ExportDoc> docs() {
        return List.copyOf(docs);
    }

    public Map<String, Long> threeB() {
        return Map.copyOf(threeB);
    }

    public List<Claim> claims() {
        return List.copyOf(claims);
    }

    public int nextDoc() {
        return nextDoc;
    }

    public int nextClaim() {
        return nextClaim;
    }

    public boolean limitsReviewed() {
        return limitsReviewed;
    }

    public void setLimitsReviewed(boolean reviewed) {
        limitsReviewed = reviewed;
    }

    /** Takes the limits of the rules in place of the saved ones, for claims filed before and from 1 November 2026. */
    public void useStandardLimits() {
        setSettings(settings.withStandardLimits());
    }

    /**
     * What to tell someone whose saved limits predate the change of 1 November 2026: which figures are
     * out of date, since when, and which claims now show other dates. Blank once they have looked.
     */
    public String limitsNotice(LocalDate today) {
        if (limitsReviewed) {
            return "";
        }
        boolean standard = settings.ackDays() == RefundRules.OLD_ACK_DAYS && settings.provisionalDays() == RefundRules.OLD_PROVISIONAL_DAYS;
        StringBuilder b = new StringBuilder("Refund time limits changed on 1 November 2026. Your saved limits, " + settings.ackDays()
                + " days to acknowledge and " + settings.provisionalDays() + " days to the provisional order, are out of date for claims filed from"
                + " that day: those now use " + settings.ackDaysNow() + " days and " + settings.provisionalWorkingDays() + " working days."
                + " Your saved limits are kept for claims filed before it"
                + (standard ? "." : ", where the rule was " + RefundRules.OLD_ACK_DAYS + " and " + RefundRules.OLD_PROVISIONAL_DAYS + " days."));
        for (ClaimTracker.View v : claimViews(reconcile(), today)) {
            if (v.filedOn() != null && RefundRules.newLimits(v.filedOn())) {
                b.append(" Claim ").append(v.claim().id()).append(", filed ").append(v.filedOn()).append(": acknowledgement due ")
                        .append(v.ackDue()).append(", not ").append(v.filedOn().plusDays(settings.ackDays())).append(".");
            }
        }
        return b.toString();
    }

    /** Loads a saved book. */
    public void restore(Settings s, List<ExportDoc> d, Map<String, Long> b, List<Claim> c, int nd, int nc) {
        settings = s;
        docs.clear();
        docs.addAll(d);
        threeB.clear();
        threeB.putAll(b);
        claims.clear();
        claims.addAll(c);
        nextDoc = nd;
        nextClaim = nc;
    }

    /** Settings chosen by the user, who sees both sets of limits in the form. */
    public void setSettings(Settings s) {
        settings = s;
        limitsReviewed = true;
    }

    /**
     * Adds rows from one source. With {@code replace}, the rows already held for
     * that source are dropped first — the usual case when a fresh download
     * supersedes the last one. Returns how many rows were added.
     */
    public int load(Source source, List<ExportDoc> rows, boolean replace) {
        for (ExportDoc r : rows) {
            if (r.source() != source) {
                throw new IllegalArgumentException("row for " + r.source() + " loaded as " + source);
            }
        }
        if (replace) {
            docs.removeIf(d -> d.source() == source);
        }
        String prefix = switch (source) {
            case BOOKS -> "B";
            case GSTR1 -> "G";
            case ICEGATE -> "S";
        };
        for (ExportDoc r : rows) {
            docs.add(r.withId(prefix + nextDoc++));
        }
        return rows.size();
    }

    public void deleteDoc(String id) {
        if (!docs.removeIf(d -> d.id().equals(id))) {
            throw new IllegalArgumentException("no row " + id);
        }
    }

    public int clear(Source source) {
        int before = docs.size();
        docs.removeIf(d -> d.source() == source);
        return before - docs.size();
    }

    /** Records the IGST paid in GSTR-3B Table 3.1(b) for a month; null removes it. */
    public void setThreeB(String period, Long igst) {
        String p = period == null ? "" : period.trim();
        if (!p.matches("\\d{4}-(0[1-9]|1[0-2])")) {
            throw new IllegalArgumentException("period must be YYYY-MM");
        }
        if (igst == null) {
            threeB.remove(p);
        } else if (igst < 0) {
            throw new IllegalArgumentException("IGST cannot be negative");
        } else {
            threeB.put(p, igst);
        }
    }

    public Reconciler.Result reconcile() {
        return Reconciler.run(docs, threeB, settings);
    }

    public Claim claim(String id) {
        for (Claim c : claims) {
            if (c.id().equals(id)) {
                return c;
            }
        }
        throw new IllegalArgumentException("no claim " + id);
    }

    public Claim addClaim(Claim c) {
        Claim saved = c.withId("C" + nextClaim++).withEvents(List.of());
        claims.add(saved);
        return saved;
    }

    /** Replaces a claim's details, keeping its id and steps. */
    public void updateClaim(String id, Claim details) {
        Claim old = claim(id);
        boolean filed = !old.events().isEmpty();
        if (filed && details.claimed() != old.claimed()) {
            throw new IllegalStateException("the amount claimed is fixed once the RFD-01 is filed");
        }
        claims.set(claims.indexOf(old), details.withId(id).withEvents(old.events()));
    }

    public void deleteClaim(String id) {
        claims.remove(claim(id));
    }

    public void addEvent(String id, ClaimEvent e, LocalDate today) {
        Claim c = claim(id);
        claims.set(claims.indexOf(c), c.add(e, today));
    }

    /** Undoes the most recent step, for a typing mistake. */
    public void undoEvent(String id) {
        Claim c = claim(id);
        if (c.events().isEmpty()) {
            throw new IllegalStateException("claim " + id + " has no steps to undo");
        }
        claims.set(claims.indexOf(c), c.withEvents(c.events().subList(0, c.events().size() - 1)));
    }

    public List<ClaimTracker.View> claimViews(Reconciler.Result r, LocalDate today) {
        List<ClaimTracker.View> out = new ArrayList<>();
        for (Claim c : claims) {
            out.add(ClaimTracker.evaluate(c, r.cases(), settings, today));
        }
        return out;
    }
}
