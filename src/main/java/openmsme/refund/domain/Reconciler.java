package openmsme.refund.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * The three-way match. Ties each export invoice in the register to its GSTR-1
 * Table 6A row and its shipping bill, then lists every difference that stops
 * or threatens the refund, saying which side has to change.
 *
 * <p>Matching follows what ICEGATE itself keys on: a Table 6A row is tied to a
 * shipping bill by port code and shipping-bill number; failing that, by
 * invoice number. A pair that only matches when punctuation and leading zeros
 * are ignored is still tied together — and reported, because ICEGATE will not
 * tie them.
 */
public final class Reconciler {

    /** Per return period: is the IGST shown on export invoices in Table 6A covered by GSTR-3B Table 3.1(b)? */
    public record PeriodCheck(String period, int wpayInvoices, long igst6A, Long igst3B, long shortfall,
            int wopayInvoices, long zeroRatedTurnover) {
    }

    public record Result(List<ExportCase> cases, List<PeriodCheck> periods) {

        public long count(ExportCase.Status s) {
            return cases.stream().filter(c -> c.status() == s).count();
        }

        /** WPAY IGST on invoices with no blocker / with a blocker. */
        public long igst(boolean blocked) {
            return cases.stream().filter(c -> c.mode() == Mode.WPAY)
                    .filter(c -> (c.status() == ExportCase.Status.BLOCKED) == blocked)
                    .mapToLong(ExportCase::igstRefund).sum();
        }
    }

    private static final class Bucket {
        ExportDoc books;
        ExportDoc gstr1;
        ExportDoc sb;
        final List<String> how = new ArrayList<>();
        final List<Finding> findings = new ArrayList<>();
    }

    private Reconciler() {
    }

    public static Result run(List<ExportDoc> docs, Map<String, Long> threeB, Settings s) {
        List<Bucket> buckets = new ArrayList<>();
        for (ExportDoc d : docs) {
            if (d.source() == Source.BOOKS) {
                Bucket b = new Bucket();
                b.books = d;
                buckets.add(b);
            }
        }
        for (ExportDoc g : docs) {
            if (g.source() != Source.GSTR1) {
                continue;
            }
            Bucket b = first(buckets, x -> x.gstr1 == null && x.books != null
                    && InvoiceNo.exact(x.books.invoiceNo()).equals(InvoiceNo.exact(g.invoiceNo())));
            if (b == null) {
                b = first(buckets, x -> x.gstr1 == null && x.books != null
                        && InvoiceNo.loose(x.books.invoiceNo()).equals(InvoiceNo.loose(g.invoiceNo())));
                if (b != null) {
                    b.how.add("register ↔ 6A by invoice number ignoring punctuation");
                }
            } else {
                b.how.add("register ↔ 6A by invoice number");
            }
            if (b == null && !g.sbKey().isEmpty()) {
                b = first(buckets, x -> x.gstr1 == null && x.books != null && x.books.sbKey().equals(g.sbKey()));
                if (b != null) {
                    b.how.add("register ↔ 6A by shipping bill");
                }
            }
            if (b == null) {
                b = new Bucket();
                buckets.add(b);
            }
            b.gstr1 = g;
        }
        for (ExportDoc sb : docs) {
            if (sb.source() != Source.ICEGATE) {
                continue;
            }
            Bucket b = first(buckets, x -> x.sb == null && x.gstr1 != null && x.gstr1.sbKey().equals(sb.sbKey()));
            String how = "6A ↔ shipping bill by port and SB number";
            if (b == null) {
                b = first(buckets, x -> x.sb == null && x.gstr1 == null && x.books != null
                        && x.books.sbKey().equals(sb.sbKey()));
                how = "register ↔ shipping bill by port and SB number";
            }
            if (b == null && !sb.invoiceNo().isEmpty()) {
                b = first(buckets, x -> x.sb == null && InvoiceNo.exact(primary(x).invoiceNo()).equals(InvoiceNo.exact(sb.invoiceNo())));
                how = "shipping bill by invoice number";
                if (b == null) {
                    b = first(buckets, x -> x.sb == null
                            && InvoiceNo.loose(primary(x).invoiceNo()).equals(InvoiceNo.loose(sb.invoiceNo())));
                    how = "shipping bill by invoice number ignoring punctuation";
                }
            }
            if (b == null) {
                b = new Bucket();
                buckets.add(b);
                how = null;
            }
            if (how != null) {
                b.how.add(how);
            }
            b.sb = sb;
        }

        duplicates(buckets);
        List<ExportCase> cases = new ArrayList<>();
        boolean haveBooks = docs.stream().anyMatch(d -> d.source() == Source.BOOKS);
        for (Bucket b : buckets) {
            check(b, s, haveBooks);
        }
        List<PeriodCheck> periods = periods(buckets, threeB, s);
        for (Bucket b : buckets) {
            cases.add(build(b));
        }
        cases.sort(Comparator.comparing(ExportCase::period).thenComparing(ExportCase::invoiceNo));
        return new Result(cases, periods);
    }

    private static ExportDoc primary(Bucket b) {
        return b.gstr1 != null ? b.gstr1 : b.books;
    }

    private static Bucket first(List<Bucket> buckets, Predicate<Bucket> p) {
        for (Bucket b : buckets) {
            if (p.test(b)) {
                return b;
            }
        }
        return null;
    }

    private static Mode mode(Bucket b) {
        if (b.gstr1 != null) {
            return b.gstr1.mode() != null ? b.gstr1.mode() : b.gstr1.igst() > 0 ? Mode.WPAY : Mode.WOPAY;
        }
        if (b.books != null && b.books.mode() != null) {
            return b.books.mode();
        }
        ExportDoc d = b.books != null ? b.books : b.sb;
        return d == null ? null : d.igst() > 0 ? Mode.WPAY : Mode.WOPAY;
    }

    private static void duplicates(List<Bucket> buckets) {
        Map<String, Integer> books = new HashMap<>();
        Map<String, Integer> gstr1 = new HashMap<>();
        Map<String, Integer> sbs = new HashMap<>();
        for (Bucket b : buckets) {
            if (b.books != null) {
                books.merge(InvoiceNo.exact(b.books.invoiceNo()), 1, Integer::sum);
            }
            if (b.gstr1 != null) {
                gstr1.merge(InvoiceNo.exact(b.gstr1.invoiceNo()), 1, Integer::sum);
            }
            if (b.sb != null) {
                sbs.merge(b.sb.sbKey() + "|" + b.sb.sbDate(), 1, Integer::sum);
            }
        }
        for (Bucket b : buckets) {
            if (b.gstr1 != null && gstr1.get(InvoiceNo.exact(b.gstr1.invoiceNo())) > 1) {
                b.findings.add(Finding.blocker("DUPLICATE_6A", "Invoice " + b.gstr1.invoiceNo()
                        + " appears more than once in Table 6A.",
                        "Keep one row. Delete or amend the extra one through Table 9A of a later GSTR-1."));
            }
            if (b.books != null && books.get(InvoiceNo.exact(b.books.invoiceNo())) > 1) {
                b.findings.add(Finding.warning("DUPLICATE_BOOKS", "Invoice " + b.books.invoiceNo()
                        + " appears more than once in your register.",
                        "An invoice number can be used once in a financial year; correct the register."));
            }
            if (b.sb != null && sbs.get(b.sb.sbKey() + "|" + b.sb.sbDate()) > 1) {
                b.findings.add(Finding.warning("DUPLICATE_SB", "Shipping bill " + b.sb.sbKey()
                        + " was loaded more than once.", "Delete the extra shipping-bill row."));
            }
        }
    }

    private static void check(Bucket b, Settings s, boolean haveBooks) {
        ExportDoc g = b.gstr1;
        ExportDoc sb = b.sb;
        ExportDoc bk = b.books;
        Mode mode = mode(b);
        List<Finding> f = b.findings;

        if (g == null) {
            f.add(Finding.blocker("NOT_IN_6A", "Not reported in GSTR-1 Table 6A.",
                    "Report it in Table 6A of GSTR-1 with the shipping-bill details. If it went into another table"
                            + " (for example as a B2B invoice), correct it through Table 9A."));
        }
        if (sb == null) {
            f.add(Finding.blocker("NO_SB", g != null && !g.sbKey().isEmpty()
                    ? "No shipping bill " + g.sbKey() + " in the ICEGATE data loaded."
                    : "No shipping bill found for this invoice in the ICEGATE data loaded.",
                    "Download the shipping bill from ICEGATE and load it. If the shipping-bill number in Table 6A is"
                            + " wrong, amend it through Table 9A."));
        }
        if (bk == null && haveBooks) {
            f.add(Finding.warning("NOT_IN_BOOKS", "Not in your invoice register.",
                    "Add the invoice to your register, or find out why the return or shipping bill carries it."));
        }

        if (g != null) {
            String fmt = InvoiceNo.problem(g.invoiceNo());
            if (!fmt.isEmpty()) {
                f.add(Finding.warning("INVOICE_FORMAT", "Invoice number " + g.invoiceNo() + ": " + fmt + ".",
                        "CGST Rules, rule 46(b). Use the same compliant number on the invoice, the shipping bill and"
                                + " Table 6A."));
            }
            if (g.sbNo().isEmpty() || g.sbDate() == null || g.port().isEmpty()) {
                f.add(Finding.blocker("6A_SB_DETAILS", "Table 6A row has no " + missing(g) + ".",
                        "Without them ICEGATE cannot tie the return to the shipping bill. Add them by amending the"
                                + " invoice in Table 9A of a later GSTR-1."));
            }
            if (!g.port().isEmpty() && !g.port().matches("[A-Z0-9]{6}")) {
                f.add(Finding.warning("PORT_FORMAT", "Port code '" + g.port() + "' in Table 6A is not six letters or digits.",
                        "Use the six-character Customs port code, e.g. INNSA1."));
            }
            if (g.mode() == Mode.WPAY && g.igst() == 0) {
                f.add(Finding.blocker("MODE_TAX", "Table 6A says WPAY (IGST paid) but shows no IGST.",
                        "Amend through Table 9A: enter the IGST paid, or change the type to WOPAY if exported under LUT."));
            }
            if (g.mode() == Mode.WOPAY && g.igst() > 0) {
                f.add(Finding.blocker("MODE_TAX", "Table 6A says WOPAY (under LUT) but shows IGST of ₹"
                        + Money.format(g.igst()) + ".",
                        "Amend through Table 9A so the type and the tax agree."));
            }
            if (g.invoiceDate() != null && !g.period().isEmpty() && !g.period().equals(Dates.period(g.invoiceDate()))) {
                f.add(Finding.warning("PERIOD", "Invoice dated " + g.invoiceDate() + " is reported in the "
                        + g.period() + " return.", "Late reporting is allowed, but the refund waits for that return."
                        + " Check the date is not a typing error."));
            }
        }

        if (g != null && sb != null) {
            if (!InvoiceNo.exact(g.invoiceNo()).equals(InvoiceNo.exact(sb.invoiceNo()))) {
                boolean near = !sb.invoiceNo().isEmpty() && InvoiceNo.loose(g.invoiceNo()).equals(InvoiceNo.loose(sb.invoiceNo()));
                f.add(Finding.blocker("INVOICE_NO", "Invoice number differs: Table 6A has '" + g.invoiceNo()
                        + "', the shipping bill has '" + sb.invoiceNo() + "'"
                        + (near ? " — the same invoice typed differently." : "."),
                        "ICEGATE compares the two as text. Amend Table 6A through Table 9A to read exactly as on the"
                                + " shipping bill (a shipping-bill correction needs Customs)."));
            }
            dateCheck(f, "INVOICE_DATE", "Invoice date", g.invoiceDate(), sb.invoiceDate());
            if (!g.sbNo().isEmpty() && !g.sbNo().equals(sb.sbNo())) {
                f.add(Finding.blocker("SB_NO", "Shipping-bill number differs: Table 6A " + g.sbNo() + ", ICEGATE "
                        + sb.sbNo() + ".", "Amend the shipping-bill number in Table 6A through Table 9A."));
            }
            dateCheck(f, "SB_DATE", "Shipping-bill date", g.sbDate(), sb.sbDate());
            if (!g.port().isEmpty() && !sb.port().isEmpty() && !g.port().equals(sb.port())) {
                f.add(Finding.blocker("PORT", "Port code differs: Table 6A " + g.port() + ", shipping bill "
                        + sb.port() + ".", "Amend the port code in Table 6A through Table 9A."));
            }
            if (g.value() > 0 && sb.value() > 0 && Math.abs(g.value() - sb.value()) > s.valueTolerance()) {
                f.add(Finding.warning("VALUE", "Invoice value differs: Table 6A ₹" + Money.format(g.value())
                        + ", shipping bill ₹" + Money.format(sb.value()) + " (difference ₹"
                        + Money.format(Math.abs(g.value() - sb.value())) + ").",
                        "A difference from the exchange rate is common; a large one is queried. Correct whichever is wrong."));
            }
            if (mode == Mode.WPAY) {
                if (sb.igst() == 0) {
                    f.add(Finding.blocker("SB_NO_IGST", "Table 6A shows IGST paid but the shipping bill declares no IGST.",
                            "The shipping bill was filed as if under LUT, so it cannot carry an IGST refund. Ask your"
                                    + " customs broker about a shipping-bill amendment, or claim through RFD-01 — take advice."));
                } else if (g.igst() - sb.igst() > s.igstTolerance()) {
                    f.add(Finding.warning("IGST_SB_LOWER", "Table 6A shows IGST ₹" + Money.format(g.igst())
                            + " but the shipping bill only ₹" + Money.format(sb.igst()) + ".",
                            "The refund through the shipping bill is limited to the lower amount; ₹"
                                    + Money.format(g.igst() - sb.igst()) + " stays unrefunded on this route — take advice."));
                } else if (sb.igst() - g.igst() > s.igstTolerance()) {
                    f.add(Finding.warning("IGST_6A_LOWER", "The shipping bill declares IGST ₹" + Money.format(sb.igst())
                            + " but Table 6A shows only ₹" + Money.format(g.igst()) + ".",
                            "Only IGST actually reported and paid is refunded. Amend Table 6A through Table 9A if it is wrong."));
                }
                if (!sb.egmFiled()) {
                    f.add(Finding.blocker("EGM", "No export general manifest (EGM) recorded for shipping bill "
                            + sb.sbKey() + ".",
                            "CGST Rules, rule 96: the shipping bill counts as a refund application only after the EGM is"
                                    + " filed. Ask the shipping line / airline or your customs broker to file or correct it."));
                }
            } else if (mode == Mode.WOPAY) {
                if (sb.igst() > 0) {
                    f.add(Finding.blocker("SB_IGST_UNDER_LUT", "Exported under LUT, but the shipping bill declares IGST ₹"
                            + Money.format(sb.igst()) + ".", "Table 6A and the shipping bill must agree on whether IGST was paid."));
                }
                if (!sb.egmFiled()) {
                    f.add(Finding.warning("EGM", "No export general manifest (EGM) recorded for shipping bill "
                            + sb.sbKey() + ".", "Proof of export is checked when the RFD-01 claim is processed."));
                }
            }
            if (!s.gstin().isEmpty() && !sb.gstin().isEmpty() && !s.gstin().equals(sb.gstin())) {
                f.add(Finding.blocker("GSTIN", "The shipping bill carries GSTIN " + sb.gstin() + ", not yours ("
                        + s.gstin() + ").", "A GSTIN error on the shipping bill is corrected with Customs, not in the return."));
            }
            if (g.invoiceDate() != null && sb.sbDate() != null && sb.sbDate().isBefore(g.invoiceDate())) {
                f.add(Finding.warning("SB_BEFORE_INVOICE", "Shipping bill dated " + sb.sbDate()
                        + " is before the invoice date " + g.invoiceDate() + ".",
                        "The export invoice is normally issued on or before the shipping bill; check both dates."));
            }
        } else if (sb != null && !s.gstin().isEmpty() && !sb.gstin().isEmpty() && !s.gstin().equals(sb.gstin())) {
            f.add(Finding.blocker("GSTIN", "The shipping bill carries GSTIN " + sb.gstin() + ", not yours ("
                    + s.gstin() + ").", "A GSTIN error on the shipping bill is corrected with Customs."));
        }

        if (bk != null && g != null) {
            List<String> diffs = new ArrayList<>();
            if (!InvoiceNo.exact(bk.invoiceNo()).equals(InvoiceNo.exact(g.invoiceNo()))) {
                diffs.add("invoice number " + bk.invoiceNo() + " vs " + g.invoiceNo());
            }
            if (bk.invoiceDate() != null && g.invoiceDate() != null && !bk.invoiceDate().equals(g.invoiceDate())) {
                diffs.add("date " + bk.invoiceDate() + " vs " + g.invoiceDate());
            }
            if (bk.value() > 0 && Math.abs(bk.value() - g.value()) > s.valueTolerance()) {
                diffs.add("value ₹" + Money.format(bk.value()) + " vs ₹" + Money.format(g.value()));
            }
            if (Math.abs(bk.igst() - g.igst()) > s.igstTolerance()) {
                diffs.add("IGST ₹" + Money.format(bk.igst()) + " vs ₹" + Money.format(g.igst()));
            }
            if (!bk.sbNo().isEmpty() && !bk.sbNo().equals(g.sbNo())) {
                diffs.add("shipping bill " + bk.sbNo() + " vs " + g.sbNo());
            }
            if (!diffs.isEmpty()) {
                f.add(Finding.warning("BOOKS_VS_6A", "Your register and Table 6A differ: " + String.join("; ", diffs) + ".",
                        "Find which one is wrong. If the return is wrong, amend through Table 9A; if the register is,"
                                + " correct your books."));
            }
        }
    }

    private static String missing(ExportDoc g) {
        List<String> m = new ArrayList<>();
        if (g.port().isEmpty()) {
            m.add("port code");
        }
        if (g.sbNo().isEmpty()) {
            m.add("shipping-bill number");
        }
        if (g.sbDate() == null) {
            m.add("shipping-bill date");
        }
        return String.join(", ", m);
    }

    private static void dateCheck(List<Finding> f, String code, String what, LocalDate a, LocalDate b) {
        if (a != null && b != null && !a.equals(b)) {
            f.add(Finding.blocker(code, what + " differs: Table 6A " + a + ", shipping bill " + b + ".",
                    "Amend Table 6A through Table 9A to the date on the shipping bill."));
        } else if (a == null && b != null && code.equals("INVOICE_DATE")) {
            f.add(Finding.warning(code, what + " missing in Table 6A.", "Amend Table 6A through Table 9A."));
        }
    }

    private static List<PeriodCheck> periods(List<Bucket> buckets, Map<String, Long> threeB, Settings s) {
        Map<String, long[]> sums = new TreeMap<>();
        for (Bucket b : buckets) {
            if (b.gstr1 == null) {
                continue;
            }
            long[] t = sums.computeIfAbsent(b.gstr1.period(), k -> new long[4]);
            if (mode(b) == Mode.WPAY) {
                t[0]++;
                t[1] += b.gstr1.igst();
            } else {
                t[2]++;
                t[3] += b.gstr1.taxable();
            }
        }
        List<PeriodCheck> out = new ArrayList<>();
        for (Map.Entry<String, long[]> e : sums.entrySet()) {
            long[] t = e.getValue();
            Long paid = threeB.get(e.getKey());
            long shortfall = paid == null ? 0 : Math.max(0, t[1] - paid);
            if (shortfall <= s.igstTolerance()) {
                shortfall = 0;
            }
            out.add(new PeriodCheck(e.getKey(), (int) t[0], t[1], paid, shortfall, (int) t[2], t[3]));
            for (Bucket b : buckets) {
                if (b.gstr1 == null || !Objects.equals(b.gstr1.period(), e.getKey()) || mode(b) != Mode.WPAY) {
                    continue;
                }
                if (shortfall > 0) {
                    b.findings.add(Finding.blocker("3B_SHORT", "GSTR-3B Table 3.1(b) for " + e.getKey() + " shows IGST ₹"
                            + Money.format(paid) + ", less than the ₹" + Money.format(t[1])
                            + " on export invoices in Table 6A (short ₹" + Money.format(shortfall) + ").",
                            "The return data is not passed to ICEGATE while GSTR-3B pays less IGST on zero-rated supplies"
                                    + " than Table 6A shows. Pay the shortfall in a later GSTR-3B."));
                } else if (paid == null && t[1] > 0) {
                    b.findings.add(Finding.warning("3B_UNKNOWN", "GSTR-3B Table 3.1(b) IGST for " + e.getKey()
                            + " not entered, so the 6A-vs-3B check could not run.",
                            "Enter the IGST from Table 3.1(b) of that month's GSTR-3B."));
                }
            }
        }
        return out;
    }

    private static ExportCase build(Bucket b) {
        Mode mode = mode(b);
        List<Finding> findings = new ArrayList<>(b.findings);
        findings.sort(Comparator.comparing(Finding::severity));
        ExportDoc lead = b.gstr1 != null ? b.gstr1 : b.books != null ? b.books : b.sb;
        String invoiceNo = lead.invoiceNo().isEmpty() ? "(SB " + lead.sbKey() + ")" : lead.invoiceNo();
        long igst = 0;
        long turnover = 0;
        if (mode == Mode.WPAY) {
            if (b.gstr1 != null && b.sb != null) {
                igst = Math.min(b.gstr1.igst(), b.sb.igst());
            } else {
                igst = lead.igst();
            }
        } else if (mode == Mode.WOPAY) {
            turnover = lead.taxable() > 0 ? lead.taxable() : lead.value();
        }
        String how = b.how.isEmpty() ? "only one source has it" : String.join("; ", b.how);
        return new ExportCase(invoiceNo, b.books, b.gstr1, b.sb, mode, how, List.copyOf(findings), igst, turnover);
    }
}
