package openmsme.refund.app;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import openmsme.refund.domain.Book;
import openmsme.refund.domain.Claim;
import openmsme.refund.domain.ClaimEvent;
import openmsme.refund.domain.ClaimTracker;
import openmsme.refund.domain.Dates;
import openmsme.refund.domain.ExportCase;
import openmsme.refund.domain.ExportDoc;
import openmsme.refund.domain.Finding;
import openmsme.refund.domain.Mode;
import openmsme.refund.domain.Money;
import openmsme.refund.domain.Reconciler;
import openmsme.refund.domain.RefundRules;
import openmsme.refund.domain.Settings;
import openmsme.refund.domain.Source;

/**
 * Converts the domain to and from the plain maps and lists {@link Json} reads
 * and writes. Money is stored and sent as whole paise (integers); the
 * interface also gets a formatted rupee string so it never does arithmetic.
 */
final class Codec {

    static final int FORMAT = 1;

    private Codec() {
    }

    // ---------- the data file ----------

    static Map<String, Object> book(Book b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("format", FORMAT);
        m.put("settings", settings(b.settings()));
        m.put("limitsReviewed", b.limitsReviewed());
        m.put("nextDoc", b.nextDoc());
        m.put("nextClaim", b.nextClaim());
        List<Object> docs = new ArrayList<>();
        for (ExportDoc d : b.docs()) {
            docs.add(doc(d));
        }
        m.put("docs", docs);
        m.put("threeB", new TreeMap<>(b.threeB()));
        List<Object> claims = new ArrayList<>();
        for (Claim c : b.claims()) {
            claims.add(claim(c));
        }
        m.put("claims", claims);
        return m;
    }

    static Book book(Map<String, Object> m) {
        Object fmt = m.get("format");
        if (fmt != null && !String.valueOf(fmt).equals(String.valueOf(FORMAT))) {
            throw new IllegalArgumentException("data file format " + fmt + " is newer than this version understands");
        }
        Book b = new Book();
        List<ExportDoc> docs = new ArrayList<>();
        for (Object o : list(m, "docs")) {
            docs.add(doc(asMap(o)));
        }
        Map<String, Long> threeB = new TreeMap<>();
        Object tb = m.get("threeB");
        if (tb instanceof Map<?, ?> tm) {
            for (Map.Entry<?, ?> e : tm.entrySet()) {
                threeB.put(String.valueOf(e.getKey()), paise(e.getValue()));
            }
        }
        List<Claim> claims = new ArrayList<>();
        for (Object o : list(m, "claims")) {
            claims.add(claim(asMap(o)));
        }
        Object s = m.get("settings");
        b.restore(s == null ? Settings.DEFAULTS : settings(asMap(s)), docs, threeB, claims,
                integer(m, "nextDoc", docs.size() + 1), integer(m, "nextClaim", claims.size() + 1));
        // Files from before 22 December 2026 have settings but no such key.
        b.setLimitsReviewed(s == null || bool(m, "limitsReviewed"));
        return b;
    }

    static Map<String, Object> settings(Settings s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("gstin", s.gstin());
        m.put("valueTolerance", s.valueTolerance());
        m.put("igstTolerance", s.igstTolerance());
        m.put("limitationYears", s.limitationYears());
        m.put("ackDays", s.ackDays());
        m.put("provisionalDays", s.provisionalDays());
        m.put("ackDaysNow", s.ackDaysNow());
        m.put("provisionalWorkingDays", s.provisionalWorkingDays());
        m.put("provisionalPercent", s.provisionalPercent());
        m.put("finalDays", s.finalDays());
        m.put("interestBasisPoints", s.interestBasisPoints());
        return m;
    }

    static Settings settings(Map<String, Object> m) {
        Settings d = Settings.DEFAULTS;
        return new Settings(str(m, "gstin"), longOr(m, "valueTolerance", d.valueTolerance()),
                longOr(m, "igstTolerance", d.igstTolerance()), integer(m, "limitationYears", d.limitationYears()),
                integer(m, "ackDays", d.ackDays()), integer(m, "provisionalDays", d.provisionalDays()),
                integer(m, "ackDaysNow", d.ackDaysNow()), integer(m, "provisionalWorkingDays", d.provisionalWorkingDays()),
                integer(m, "provisionalPercent", d.provisionalPercent()), integer(m, "finalDays", d.finalDays()),
                integer(m, "interestBasisPoints", d.interestBasisPoints()));
    }

    static Map<String, Object> doc(ExportDoc d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.id());
        m.put("source", d.source().name());
        m.put("period", d.period());
        m.put("invoiceNo", d.invoiceNo());
        m.put("invoiceDate", date(d.invoiceDate()));
        m.put("port", d.port());
        m.put("sbNo", d.sbNo());
        m.put("sbDate", date(d.sbDate()));
        m.put("mode", d.mode() == null ? "" : d.mode().name());
        m.put("value", d.value());
        m.put("taxable", d.taxable());
        m.put("igst", d.igst());
        m.put("gstin", d.gstin());
        m.put("egmFiled", d.egmFiled());
        m.put("egmDate", date(d.egmDate()));
        return m;
    }

    static ExportDoc doc(Map<String, Object> m) {
        return new ExportDoc(str(m, "id"), Source.parse(str(m, "source")), str(m, "period"), str(m, "invoiceNo"),
                date(m, "invoiceDate"), str(m, "port"), str(m, "sbNo"), date(m, "sbDate"), Mode.parse(str(m, "mode")),
                paise(m.get("value")), paise(m.get("taxable")), paise(m.get("igst")), str(m, "gstin"),
                bool(m, "egmFiled"), date(m, "egmDate"));
    }

    static Map<String, Object> claim(Claim c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.id());
        m.put("label", c.label());
        m.put("category", c.category().name());
        m.put("from", c.from());
        m.put("to", c.to());
        m.put("relevantDate", date(c.relevantDate()));
        m.put("goodsTurnover", c.goodsTurnover());
        m.put("servicesTurnover", c.servicesTurnover());
        m.put("netItc", c.netItc());
        m.put("adjustedTurnover", c.adjustedTurnover());
        m.put("claimed", c.claimed());
        List<Object> ev = new ArrayList<>();
        for (ClaimEvent e : c.events()) {
            Map<String, Object> em = new LinkedHashMap<>();
            em.put("kind", e.kind().name());
            em.put("date", e.date().toString());
            em.put("amount", e.amount());
            em.put("reference", e.reference());
            em.put("note", e.note());
            ev.add(em);
        }
        m.put("events", ev);
        return m;
    }

    static Claim claim(Map<String, Object> m) {
        List<ClaimEvent> ev = new ArrayList<>();
        for (Object o : list(m, "events")) {
            ev.add(event(asMap(o)));
        }
        Object goods = m.get("goodsTurnover");
        return new Claim(str(m, "id"), str(m, "label"), Claim.Category.parse(str(m, "category")), str(m, "from"),
                str(m, "to"), date(m, "relevantDate"), goods == null ? null : paise(goods), paise(m.get("servicesTurnover")),
                paise(m.get("netItc")), paise(m.get("adjustedTurnover")), paise(m.get("claimed")), ev);
    }

    static ClaimEvent event(Map<String, Object> m) {
        return new ClaimEvent(ClaimEvent.Kind.parse(str(m, "kind")), date(m, "date"), paise(m.get("amount")),
                str(m, "reference"), str(m, "note"));
    }

    // ---------- requests from the interface: rupees as typed ----------

    /** A claim from the form: money fields are rupee strings; a blank goods turnover means "sum the invoices". */
    static Claim claimForm(Map<String, Object> m) {
        String goods = str(m, "goodsTurnover");
        return new Claim("", str(m, "label"), Claim.Category.parse(str(m, "category")), str(m, "from"), str(m, "to"),
                Dates.parse(str(m, "relevantDate")), goods.isBlank() ? null : Money.parse(goods),
                Money.parse(str(m, "servicesTurnover")), Money.parse(str(m, "netItc")),
                Money.parse(str(m, "adjustedTurnover")), Money.parse(str(m, "claimed")), List.of());
    }

    static ClaimEvent eventForm(Map<String, Object> m) {
        return new ClaimEvent(ClaimEvent.Kind.parse(str(m, "kind")), Dates.parse(str(m, "date")),
                Money.parse(str(m, "amount")), str(m, "reference"), str(m, "note"));
    }

    static Settings settingsForm(Map<String, Object> m) {
        return new Settings(str(m, "gstin"), Money.parse(str(m, "valueTolerance")), Money.parse(str(m, "igstTolerance")),
                integer(m, "limitationYears", 2), integer(m, "ackDays", RefundRules.OLD_ACK_DAYS),
                integer(m, "provisionalDays", RefundRules.OLD_PROVISIONAL_DAYS), integer(m, "ackDaysNow", RefundRules.ACK_DAYS),
                integer(m, "provisionalWorkingDays", RefundRules.PROVISIONAL_WORKING_DAYS),
                integer(m, "provisionalPercent", 90), integer(m, "finalDays", 60),
                percentBps(str(m, "interestPercent")));
    }

    private static int percentBps(String s) {
        try {
            return new BigDecimal(s.trim().isEmpty() ? "0" : s.trim()).movePointRight(2).intValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new IllegalArgumentException("interest rate must be a percentage with at most two decimals");
        }
    }

    // ---------- views for the interface ----------

    static Map<String, Object> result(Reconciler.Result r) {
        Map<String, Object> m = new LinkedHashMap<>();
        List<Object> cases = new ArrayList<>();
        for (ExportCase c : r.cases()) {
            cases.add(exportCase(c));
        }
        m.put("cases", cases);
        Map<String, Object> sum = new LinkedHashMap<>();
        sum.put("ready", r.count(ExportCase.Status.READY));
        sum.put("check", r.count(ExportCase.Status.CHECK));
        sum.put("blocked", r.count(ExportCase.Status.BLOCKED));
        sum.put("igstClear", rupees(r.igst(false)));
        sum.put("igstBlocked", rupees(r.igst(true)));
        m.put("summary", sum);
        List<Object> periods = new ArrayList<>();
        for (Reconciler.PeriodCheck p : r.periods()) {
            Map<String, Object> pm = new LinkedHashMap<>();
            pm.put("period", p.period());
            pm.put("wpayInvoices", p.wpayInvoices());
            pm.put("igst6A", rupees(p.igst6A()));
            pm.put("igst3B", p.igst3B() == null ? "" : rupees(p.igst3B()));
            pm.put("igst3BPlain", p.igst3B() == null ? "" : Money.plain(p.igst3B()));
            pm.put("shortfall", p.shortfall() == 0 ? "" : rupees(p.shortfall()));
            pm.put("wopayInvoices", p.wopayInvoices());
            pm.put("zeroRatedTurnover", rupees(p.zeroRatedTurnover()));
            periods.add(pm);
        }
        m.put("periods", periods);
        return m;
    }

    static Map<String, Object> exportCase(ExportCase c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("invoiceNo", c.invoiceNo());
        m.put("period", c.period());
        m.put("mode", c.mode() == null ? "" : c.mode().name());
        m.put("route", c.mode() == null ? "" : c.mode().route());
        m.put("status", c.status().name());
        m.put("statusLabel", c.status().label());
        m.put("matchedBy", c.matchedBy());
        m.put("igstRefund", rupees(c.igstRefund()));
        m.put("zeroRatedTurnover", rupees(c.zeroRatedTurnover()));
        m.put("books", c.books() == null ? null : docView(c.books()));
        m.put("gstr1", c.gstr1() == null ? null : docView(c.gstr1()));
        m.put("sb", c.sb() == null ? null : docView(c.sb()));
        m.put("findings", findings(c.findings()));
        return m;
    }

    private static Map<String, Object> docView(ExportDoc d) {
        Map<String, Object> m = doc(d);
        m.put("value", rupees(d.value()));
        m.put("taxable", rupees(d.taxable()));
        m.put("igst", rupees(d.igst()));
        return m;
    }

    static List<Object> findings(List<Finding> list) {
        List<Object> out = new ArrayList<>();
        for (Finding f : list) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("severity", f.severity().name());
            m.put("code", f.code());
            m.put("message", f.message());
            m.put("fix", f.fix());
            out.add(m);
        }
        return out;
    }

    static Map<String, Object> claimView(ClaimTracker.View v) {
        Claim c = v.claim();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.id());
        m.put("label", c.label());
        m.put("category", c.category().name());
        m.put("categoryLabel", c.category().label());
        m.put("from", c.from());
        m.put("to", c.to());
        m.put("status", v.status());
        m.put("form", Map.of(
                "label", c.label(), "category", c.category().name(), "from", c.from(), "to", c.to(),
                "relevantDate", date(c.relevantDate()),
                "goodsTurnover", c.goodsTurnover() == null ? "" : Money.plain(c.goodsTurnover()),
                "servicesTurnover", Money.plain(c.servicesTurnover()), "netItc", Money.plain(c.netItc()),
                "adjustedTurnover", Money.plain(c.adjustedTurnover()), "claimed", Money.plain(c.claimed())));
        m.put("claimed", rupees(c.claimed()));
        m.put("goodsTurnover", rupees(v.goodsTurnover()));
        m.put("goodsFromInvoices", c.goodsTurnover() == null);
        m.put("maxRefund", v.maxRefund() == null ? "" : rupees(v.maxRefund()));
        m.put("invoices", v.invoices().size());
        m.put("blockedInvoices", v.blockedInvoices());
        List<Object> inv = new ArrayList<>();
        for (ExportCase x : v.invoices()) {
            inv.add(Map.of("invoiceNo", x.invoiceNo(), "status", x.status().name(), "turnover", rupees(x.zeroRatedTurnover())));
        }
        m.put("invoiceList", inv);
        m.put("relevantDate", date(v.relevantDate()));
        m.put("relevantDateEntered", c.relevantDate() != null);
        m.put("lastDateToFile", date(v.lastDateToFile()));
        m.put("filedOn", date(v.filedOn()));
        m.put("arn", v.arn());
        m.put("ackDue", date(v.ackDue()));
        m.put("provisionalDue", date(v.provisionalDue()));
        m.put("finalDue", date(v.finalDue()));
        m.put("provisionalExpected", rupees(v.provisionalExpected()));
        m.put("sanctioned", rupees(v.sanctioned()));
        m.put("paid", rupees(v.paid()));
        m.put("outstanding", rupees(v.outstanding()));
        m.put("interestOnLatePayments", rupees(v.interestOnLatePayments()));
        m.put("interestAccruing", rupees(v.interestAccruing()));
        List<Object> ev = new ArrayList<>();
        for (ClaimEvent e : c.events()) {
            Map<String, Object> em = new LinkedHashMap<>();
            em.put("kind", e.kind().name());
            em.put("form", e.kind().form());
            em.put("label", e.kind().label());
            em.put("date", e.date().toString());
            em.put("amount", e.amount() == 0 ? "" : rupees(e.amount()));
            em.put("reference", e.reference());
            em.put("note", e.note());
            ev.add(em);
        }
        m.put("events", ev);
        m.put("findings", findings(v.findings()));
        return m;
    }

    static String rupees(long paise) {
        return "₹" + Money.format(paise);
    }

    // ---------- reading plain maps ----------

    @SuppressWarnings("unchecked")
    static Map<String, Object> asMap(Object o) {
        if (o instanceof Map<?, ?>) {
            return (Map<String, Object>) o;
        }
        throw new IllegalArgumentException("expected an object");
    }

    static List<Object> list(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) {
            return List.of();
        }
        if (v instanceof List<?> l) {
            return new ArrayList<>(l);
        }
        throw new IllegalArgumentException(k + " must be a list");
    }

    static String str(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) {
            return "";
        }
        if (v instanceof String s) {
            return s;
        }
        if (v instanceof BigDecimal || v instanceof Boolean) {
            return v.toString();
        }
        throw new IllegalArgumentException(k + " must be text");
    }

    static boolean bool(Map<String, Object> m, String k) {
        Object v = m.get(k);
        return Boolean.TRUE.equals(v) || "true".equals(v);
    }

    static int integer(Map<String, Object> m, String k, int fallback) {
        Object v = m.get(k);
        if (v == null || (v instanceof String s && s.isBlank())) {
            return fallback;
        }
        try {
            return new BigDecimal(String.valueOf(v).trim()).intValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new IllegalArgumentException(k + " must be a whole number");
        }
    }

    static long longOr(Map<String, Object> m, String k, long fallback) {
        return m.get(k) == null ? fallback : paise(m.get(k));
    }

    /** A stored amount: whole paise as a JSON integer. */
    static long paise(Object v) {
        if (v == null) {
            return 0;
        }
        try {
            return new BigDecimal(String.valueOf(v)).longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new IllegalArgumentException("stored amount '" + v + "' is not whole paise");
        }
    }

    static LocalDate date(Map<String, Object> m, String k) {
        return Dates.parse(str(m, k));
    }

    static String date(LocalDate d) {
        return d == null ? "" : d.toString();
    }
}
