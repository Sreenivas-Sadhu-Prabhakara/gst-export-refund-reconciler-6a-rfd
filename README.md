# GST Export Refund Reconciler (6A/RFD-01)

A free, local tool for Indian exporters that **reconciles export invoices against GSTR-1 Table 6A and ICEGATE shipping-bill data**, **pinpoints the exact mismatch blocking each refund**, and **tracks RFD-01 claims** from filing to payment.

Part of [Open MSME](https://sreenivas-sadhu-prabhakara.github.io/openmsme/) — open-source tools for micro and small businesses in India and the Philippines. Explainer: <https://sreenivas-sadhu-prabhakara.github.io/gst-export-refund-reconciler-6a-rfd/>

## What it does

IGST and accumulated-ITC refunds on exports get stuck for months because GSTR-1 Table 6A, the shipping bill on ICEGATE and the invoice do not match on invoice number, value or date. This tool:

- **Loads the three sources** from CSV (or a spreadsheet paste): your invoice register, Table 6A as filed, and the shipping bills from ICEGATE. Headings are matched loosely; Indian date formats and the portal's `MMYYYY` return period are read. One bad line refuses the whole file and names the line.
- **Ties each invoice together the way ICEGATE does** — Table 6A to shipping bill by port code + SB number, else by invoice number. A pair that only matches ignoring punctuation and leading zeros is tied *and* reported, because ICEGATE compares the text.
- **Names every blocker and the fix**, with a side-by-side view of the three records: invoice number, invoice date, SB number, SB date, port, IGST on the shipping bill vs 6A, WPAY/WOPAY vs tax, missing EGM, wrong GSTIN on the SB, invoice missing from 6A or from ICEGATE, duplicates, value gaps, register vs return differences, rule 46(b) invoice-number shape.
- **Checks GSTR-3B Table 3.1(b) against Table 6A** per month and blocks the month's IGST refunds when 3B is short.
- **Tracks RFD-01 claims** for exports under LUT: pulls in the month's WOPAY invoices, checks the amount against the rule 89(4) formula, gives the last date to file, and as each portal step is recorded (RFD-02/03/04/08/09/06/05) the next due date, the outstanding amount and section 56 interest on late payment. The date of filing picks the time limits, because they changed on 1 November 2026.
- Exports the reconciliation as CSV for your CA.

## Who it's for

Exporters of goods claiming IGST refunds through the shipping bill or unutilised-ITC refunds through RFD-01, and the accountants who chase those refunds.

## The named rules it implements

| Rule | What the tool does |
| --- | --- |
| IGST Act 2017, section 16 | The two zero-rating routes: on payment of IGST (WPAY) or under bond/LUT (WOPAY) |
| CGST Rules, rule 96 | Shipping bill as the IGST refund application; missing EGM blocks a WPAY refund |
| GSTR-1 Table 6A and Table 9A | Export invoice details matched to the SB; fixes on your side point to Table 9A amendments |
| GSTR-3B Table 3.1(b) | Zero-rated IGST must cover the Table 6A total for the month |
| CGST Rules, rule 46(b) | Invoice serial number up to 16 characters: letters, digits, `-`, `/` |
| CGST Rules, rule 89 and 89(4); RFD-01 | Refund of ITC on zero-rated supply without payment: (goods + services zero-rated turnover) × Net ITC ÷ adjusted total turnover, rounded down to the paisa |
| CGST Act, section 54(1) | Time limit from the relevant date — default 2 years, **editable, check current rules** |
| CGST Rules, rules 90(2), 90(3), 90(3A) and 91(2), as amended by [Notification 05/2026-Central Tax](https://taxguru.in/wp-content/uploads/2026/10/central-tax-notification-no-05-2026-gst-rules-amended-for-2026-27.pdf), 26 October 2026, paras 20 and 21 | **Claims filed from 1 November 2026**: acknowledgement (RFD-02) or deficiency memo (RFD-03) within 10 days of filing; with neither, the claim is deemed acknowledged. Provisional order (RFD-04) within 3 working days of the acknowledgement, made by the portal after a risk check — **editable, check current rules** |
| The same rules before the amendment | **Claims filed up to 31 October 2026**: 15 days, then 7 calendar days — **editable** |
| CGST Act s.54(6), s.54(7); CGST Rules, rule 92 | Provisional share 90%; final order (RFD-06) within 60 days of filing — **editable, check current rules** |
| CGST Rules, rule 89(4)(C), as amended by the [same notification](https://taxguru.in/wp-content/uploads/2026/10/central-tax-notification-no-05-2026-gst-rules-amended-for-2026-27.pdf), para 19(v)(b) | From 1 November 2026 goods turnover is the actual export value. The cap of 1.5 times the domestic value ended. For claims that cover earlier months the tool warns that it is not settled whether the cap still binds |
| [CBIC Circular 147/03/2021-GST](https://gstcouncil.gov.in/sites/default/files/2024-06/circular_refund_147.pdf), 12 March 2021 | While the cap applied, adjusted total turnover counted the same capped export value. So when the tool shows the ceiling both ways, the uncapped one raises your adjusted total turnover by the amount the cap took off |
| FORM GST RFD-01, replaced from 1 December 2026 by the [same notification](https://taxguru.in/wp-content/uploads/2026/10/central-tax-notification-no-05-2026-gst-rules-amended-for-2026-27.pdf), para 58 | A note on what to prepare for an LUT claim: Statement 3, Statement 3A and Annexure 3. The tool does not produce the form |
| CGST Act, section 56 | Interest on refund paid after 60 days — default 6% a year, **editable, check current rules** |

The changed limits and dates sit in one file, `RefundRules.java`.

**If you used this tool before 22 December 2026**, it showed 15 and 7 days for every claim. Your saved limits are kept for claims filed before 1 November 2026, and claims filed from that day now use 10 days and 3 working days. The tool names the claims whose dates moved. **Use the limits in the rules** sets all four figures to those above.

## Install and run

Java 21+ and Maven. No runtime dependencies — the JDK's built-in `com.sun.net.httpserver` only; JUnit 5 is test scope.

```sh
mvn -q package
java -jar target/gst-export-refund-reconciler-6a-rfd.jar
# options
java -jar target/gst-export-refund-reconciler-6a-rfd.jar -addr 127.0.0.1:8179 -data ~/export-refunds.json
# tests
mvn -q test
```

Open <http://127.0.0.1:8080/>. Press **Use sample** then **Load** on each of the three cards to see the worked example (seven October 2026 invoices; four blocked).

| Flag | Default | Meaning |
| --- | --- | --- |
| `-addr` | `127.0.0.1:8080` | Address to listen on (loopback only by default). |
| `-data` | `./gst-export-refund-reconciler-6a-rfd-data.json` | The local data file. |

Data lives in that one JSON file, written atomically with owner-only permissions; a refused change is rolled back. Money is whole paise throughout — no binary floats. No outbound network calls of any kind.

Layout: `src/main/java/openmsme/refund/domain` (pure rules, no I/O) · `src/main/java/openmsme/refund/app` (JSON, file store, HTTP server) · `src/main/resources/web` (UI and sample CSVs) · `docs/` (GitHub Pages explainer).

## Scope and accuracy

- A reconciliation and follow-up aid, **not tax advice** and not a filing tool. It compares what you load; it cannot see what GSTN or ICEGATE actually hold, files nothing and does not log in anywhere.
- It does **not** read ICEGATE response codes — it says in words which field differs. It does not cover SEZ supplies, deemed exports, inverted-duty refunds, drawback/RoDTEP, or appeals.
- **Goods turnover**: do not enter a figure capped at 1.5 times the domestic value for exports from 1 November 2026. The tool does not know domestic prices, so for earlier months you work out the capped figure yourself. If you enter it, enter the adjusted total turnover that counts that capped figure, and the tool shows the ceiling both ways.
- **Claims pending on 1 November 2026**: the notification does not say which time limits apply to them. The tool goes by the date of filing and says so on the claim.
- **Working days** are Monday to Friday. Public holidays are not known to the tool, so the provisional order can rightly come a day or more later than shown. For a deemed acknowledgement the three days are counted from the tenth day after filing.
- Value differences within a tolerance (default ₹1) are treated as rounding; a value gap is a warning, not a blocker, because shipping bills use the customs exchange rate.
- The relevant date defaults to the earliest EGM date (else SB date) of the claim's invoices — enter the real sailing/flight date if you know it. How a deficiency memo affects the time limit is not computed; the tool warns instead.
- Section 56 interest is simple interest at the rate set, from the day after the final-order due date to payment, on each amount paid late; other interest rates are not modelled.
- Judgement calls made for this release: a missing EGM blocks WPAY refunds but is a warning under LUT; a register-vs-return difference is a warning (the return and SB decide the refund); "not in your register" is only reported once a register has been loaded.
- One user on one machine.

MIT licensed.
