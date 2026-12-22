/* Export Refund Reconciler — the local interface.
 *
 * Every rule lives in the Java domain behind /api; this file only draws the
 * answers. All user text goes in with textContent, never as markup. */
(function () {
  "use strict";

  var state = null;       // /api/state
  var openCase = null;    // invoice number of the case shown in detail
  var openClaim = null;   // id of the claim shown in detail
  var editingClaim = null; // id of the claim in the form, or null for a new one

  var SOURCES = [
    { code: "BOOKS", title: "Your invoice register", sample: "books.csv",
      hint: "Invoice no, date, export type (WPAY/WOPAY), port, SB no and date, values, IGST." },
    { code: "GSTR1", title: "GSTR-1 Table 6A", sample: "gstr1-6a.csv",
      hint: "The exports table as filed: export type, invoice, port code, shipping bill, taxable value, IGST, return period." },
    { code: "ICEGATE", title: "Shipping bills (ICEGATE)", sample: "shipping-bills.csv",
      hint: "SB no and date, port, GSTIN, invoice no and date, values, IGST paid, EGM filed / EGM date." }
  ];

  function el(tag, cls, text) {
    var n = document.createElement(tag);
    if (cls) n.className = cls;
    if (text !== undefined && text !== null) n.textContent = String(text);
    return n;
  }
  function byId(id) { return document.getElementById(id); }
  function clear(n) { while (n.firstChild) n.removeChild(n.firstChild); }
  function row(cells, header) {
    var tr = el("tr");
    cells.forEach(function (c) {
      var td = el(header ? "th" : "td");
      if (c instanceof Node) td.appendChild(c); else td.textContent = c == null ? "" : String(c);
      tr.appendChild(td);
    });
    return tr;
  }
  function num(td) { td.className = "num"; return td; }
  function chip(text, colour) { return el("span", "chip " + colour, text); }
  function button(text, onClick, cls) {
    var b = el("button", cls || "", text); b.type = "button"; b.addEventListener("click", onClick); return b;
  }
  function statusChip(code, label) {
    return chip(label, code === "BLOCKED" ? "red" : code === "CHECK" ? "amber" : "green");
  }

  function flash(msg, level) {
    var box = byId("flash");
    box.textContent = msg || "";
    if (level) box.setAttribute("data-level", level); else box.removeAttribute("data-level");
    box.hidden = !msg;
  }

  function api(method, path, body) {
    var opts = { method: method, headers: {} };
    if (body !== undefined) { opts.headers["Content-Type"] = "application/json"; opts.body = JSON.stringify(body); }
    return fetch(path, opts).then(function (r) {
      return r.json().then(function (j) {
        if (!r.ok) throw new Error(j && j.error ? j.error : "the tool returned " + r.status);
        return j;
      });
    });
  }
  function fail(e) { flash(e.message, "bad"); }
  function apply(s, msg) { state = s; draw(); if (msg) flash(msg, "ok"); return s; }

  function formData(form) {
    var out = {};
    Array.prototype.forEach.call(form.elements, function (f) {
      if (f.name) out[f.name] = f.type === "checkbox" ? f.checked : f.value;
    });
    return out;
  }
  function fill(form, values) {
    Object.keys(values).forEach(function (k) {
      var f = form.elements[k];
      if (f) f.value = values[k] == null ? "" : values[k];
    });
  }

  function findings(list) {
    var ul = el("ul", "findings");
    if (!list.length) { ul.appendChild(el("li", "", "Nothing found: all three sources agree.")); return ul; }
    list.forEach(function (f) {
      var li = el("li", f.severity === "BLOCKER" ? "bad" : "warn");
      li.appendChild(el("strong", "", f.severity === "BLOCKER" ? "blocker" : "warning"));
      li.appendChild(document.createTextNode(f.message));
      li.appendChild(el("span", "fix", f.fix));
      ul.appendChild(li);
    });
    return ul;
  }

  function fact(box, k, v) {
    var d = el("div");
    d.appendChild(el("span", "k", k));
    d.appendChild(el("span", "v", v || "—"));
    box.appendChild(d);
  }

  /* ---------- drawing ---------- */

  function draw() {
    byId("data-file").textContent = state.dataFile;
    byId("limits-text").textContent = state.limitsNotice;
    byId("limits-notice").hidden = !state.limitsNotice;
    drawSummary();
    drawSources();
    drawPeriods();
    drawCases();
    drawClaims();
    fill(byId("settings-form"), state.settings);
  }

  function drawSummary() {
    var box = byId("summary"), s = state.reconciliation.summary;
    clear(box);
    var total = state.reconciliation.cases.length;
    if (!total) {
      box.appendChild(el("div", "k", "Nothing loaded yet"));
      box.appendChild(el("div", "sub", "Load your register, Table 6A and the shipping bills below — or use the samples to see a worked example."));
      return;
    }
    var stats = el("div", "stats");
    [["Blocked invoices", s.blocked, "bad"], ["IGST held up", s.igstBlocked, "bad"],
     ["Ready", Number(s.ready) + Number(s.check), "ok"], ["IGST clear to flow", s.igstClear, "ok"]].forEach(function (x) {
      var d = el("div", x[2]);
      d.appendChild(el("div", "k", x[0]));
      d.appendChild(el("div", "v", x[1]));
      stats.appendChild(d);
    });
    box.appendChild(stats);
    box.appendChild(el("div", "sub", total + " export invoice(s) across the three sources; " + s.check + " of the ready ones carry a warning."));
  }

  function drawSources() {
    var box = byId("sources");
    if (box.childNodes.length) {
      SOURCES.forEach(function (src) {
        byId("count-" + src.code).textContent = state.counts[src.code] + " row(s) loaded";
      });
      return;
    }
    SOURCES.forEach(function (src) {
      var card = el("div", "source");
      card.appendChild(el("h3", "", src.title));
      var count = el("p", "count", state.counts[src.code] + " row(s) loaded");
      count.id = "count-" + src.code;
      card.appendChild(count);
      var ta = el("textarea");
      ta.id = "csv-" + src.code;
      ta.setAttribute("aria-label", "CSV for " + src.title);
      ta.placeholder = src.hint;
      card.appendChild(ta);
      var file = el("input");
      file.type = "file";
      file.accept = ".csv,.txt,text/csv";
      file.setAttribute("aria-label", "Choose a CSV file for " + src.title);
      file.addEventListener("change", function () {
        var f = file.files && file.files[0];
        if (!f) return;
        var reader = new FileReader();
        reader.onload = function () { ta.value = String(reader.result || ""); };
        reader.readAsText(f);
      });
      var r1 = el("div", "row");
      r1.appendChild(file);
      card.appendChild(r1);
      var r2 = el("div", "row");
      var lab = el("label");
      var replace = el("input");
      replace.type = "checkbox";
      replace.checked = true;
      replace.id = "replace-" + src.code;
      lab.appendChild(replace);
      lab.appendChild(document.createTextNode("Replace rows already loaded"));
      r2.appendChild(lab);
      card.appendChild(r2);
      var r3 = el("div", "row");
      r3.appendChild(button("Load", function () {
        api("POST", "/api/import", { source: src.code, csv: ta.value, replace: replace.checked })
          .then(function (s) { ta.value = ""; apply(s, s.message); }).catch(fail);
      }, "btn primary small"));
      r3.appendChild(button("Use sample", function () {
        fetch("samples/" + src.sample).then(function (r) { return r.text(); })
          .then(function (t) { ta.value = t; }).catch(fail);
      }, "btn ghost small"));
      r3.appendChild(button("Clear", function () {
        if (!window.confirm("Remove every row loaded from " + src.title + "?")) return;
        api("DELETE", "/api/source?source=" + src.code).then(function (s) { apply(s, src.title + " cleared."); }).catch(fail);
      }, "btn ghost small danger"));
      card.appendChild(r3);
      box.appendChild(card);
    });
  }

  function drawPeriods() {
    var t = byId("periods");
    clear(t);
    var list = state.reconciliation.periods;
    if (!list.length) { t.appendChild(row(["Load Table 6A to see the months."])); return; }
    t.appendChild(row(["Month", "WPAY invoices", "IGST in 6A", "IGST in 3B 3.1(b)", "Short", "LUT invoices", "Zero-rated turnover (LUT)", ""], true));
    list.forEach(function (p) {
      var input = el("input");
      input.type = "text";
      input.inputMode = "decimal";
      input.value = p.igst3BPlain;
      input.setAttribute("aria-label", "GSTR-3B IGST for " + p.period);
      var tr = row([p.period, p.wpayInvoices, p.igst6A, input,
        p.shortfall ? chip(p.shortfall, "red") : (p.igst3B ? chip("covered", "green") : chip("not entered", "amber")),
        p.wopayInvoices, p.zeroRatedTurnover,
        button("Save", function () {
          api("PUT", "/api/threeb", { period: p.period, igst: input.value })
            .then(function (s) { apply(s, "GSTR-3B for " + p.period + " saved."); }).catch(fail);
        })]);
      [1, 2, 5, 6].forEach(function (i) { num(tr.children[i]); });
      t.appendChild(tr);
    });
  }

  function drawCases() {
    var t = byId("cases"), filter = byId("filter").value;
    clear(t);
    var list = state.reconciliation.cases.filter(function (c) { return !filter || c.status === filter; });
    if (!list.length) {
      t.appendChild(row([state.reconciliation.cases.length ? "No invoice in this view." : "No invoices yet."]));
      byId("case-panel").hidden = true;
      return;
    }
    t.appendChild(row(["Invoice", "Month", "Type", "Status", "IGST refund / LUT turnover", "First problem"], true));
    list.forEach(function (c) {
      var first = c.findings.length ? c.findings[0].message : "";
      var tr = row([c.invoiceNo, c.period, c.mode, statusChip(c.status, c.statusLabel),
        c.mode === "WPAY" ? c.igstRefund : c.zeroRatedTurnover, first]);
      tr.className = "pick" + (c.invoiceNo === openCase ? " sel" : "");
      num(tr.children[4]);
      tr.tabIndex = 0;
      tr.addEventListener("click", function () { openCase = c.invoiceNo; drawCases(); });
      tr.addEventListener("keydown", function (e) { if (e.key === "Enter") { openCase = c.invoiceNo; drawCases(); } });
      t.appendChild(tr);
    });
    drawCase();
  }

  var FIELDS = [
    ["Invoice number", "invoiceNo"], ["Invoice date", "invoiceDate"], ["Return period", "period"],
    ["Export type", "mode"], ["Port code", "port"], ["Shipping bill no.", "sbNo"], ["Shipping bill date", "sbDate"],
    ["Invoice value", "value"], ["Taxable / FOB value", "taxable"], ["IGST", "igst"], ["GSTIN on SB", "gstin"],
    ["EGM", "egm"]
  ];

  function cell(doc, key) {
    if (!doc) return "";
    if (key === "egm") return doc.source === "ICEGATE" ? (doc.egmFiled ? "filed" + (doc.egmDate ? " " + doc.egmDate : "") : "not filed") : "";
    return doc[key];
  }

  function drawCase() {
    var box = byId("case-panel");
    var c = state.reconciliation.cases.filter(function (x) { return x.invoiceNo === openCase; })[0];
    clear(box);
    box.hidden = !c;
    if (!c) return;
    box.appendChild(el("h3", "", "Invoice " + c.invoiceNo));
    box.appendChild(el("p", "hint", (c.route ? c.route + " · " : "") + "matched: " + c.matchedBy));
    var wrap = el("div", "tablewrap"), t = el("table", "board");
    t.appendChild(row(["", "Register", "Table 6A", "Shipping bill"], true));
    FIELDS.forEach(function (f) {
      var a = cell(c.gstr1, f[1]), b = cell(c.sb, f[1]);
      if (!cell(c.books, f[1]) && !a && !b) return;
      var tr = row([f[0], cell(c.books, f[1]), a, b]);
      if (a && b && f[1] !== "period" && f[1] !== "mode" && String(a).toUpperCase() !== String(b).toUpperCase()) {
        tr.children[2].className = "diff";
        tr.children[3].className = "diff";
      }
      t.appendChild(tr);
    });
    wrap.appendChild(t);
    box.appendChild(wrap);
    box.appendChild(el("h4", "", "What blocks or threatens the refund"));
    box.appendChild(findings(c.findings));
    var rows = el("div", "btnrow");
    [c.books, c.gstr1, c.sb].forEach(function (d) {
      if (!d) return;
      rows.appendChild(button("Delete " + (d.source === "BOOKS" ? "register" : d.source === "GSTR1" ? "6A" : "SB") + " row " + d.id, function () {
        api("DELETE", "/api/doc?id=" + encodeURIComponent(d.id)).then(function (s) { apply(s, "Row " + d.id + " deleted."); }).catch(fail);
      }, "btn ghost small danger"));
    });
    box.appendChild(rows);
  }

  /* ---------- claims ---------- */

  function nextDue(c) {
    if (!c.filedOn) return c.lastDateToFile ? "file by " + c.lastDateToFile : "";
    if (c.status.indexOf("awaiting acknowledgement") >= 0) return "ack by " + c.ackDue;
    if (c.status.indexOf("Sanctioned") === 0 || c.status === "Rejected") return "";
    if (c.provisionalDue && /^(Acknowledged|Deemed)/.test(c.status)) return "provisional by " + c.provisionalDue;
    return "final order by " + c.finalDue;
  }

  function drawClaims() {
    var t = byId("claims");
    clear(t);
    if (!state.claims.length) { t.appendChild(row(["No claims yet."])); byId("claim-panel").hidden = true; return; }
    t.appendChild(row(["Claim", "Months", "Status", "Claimed", "Rule 89(4) ceiling", "Next due"], true));
    state.claims.forEach(function (c) {
      var blockers = c.findings.filter(function (f) { return f.severity === "BLOCKER"; }).length;
      var tr = row([c.id + (c.label ? " · " + c.label : ""), c.from === c.to ? c.from : c.from + " – " + c.to,
        chip(c.status, blockers ? "red" : c.findings.length ? "amber" : "green"), c.claimed, c.maxRefund, nextDue(c)]);
      tr.className = "pick" + (c.id === openClaim ? " sel" : "");
      num(tr.children[3]); num(tr.children[4]);
      tr.tabIndex = 0;
      tr.addEventListener("click", function () { openClaim = c.id; drawClaims(); });
      tr.addEventListener("keydown", function (e) { if (e.key === "Enter") { openClaim = c.id; drawClaims(); } });
      t.appendChild(tr);
    });
    drawClaim();
  }

  function drawClaim() {
    var box = byId("claim-panel");
    var c = state.claims.filter(function (x) { return x.id === openClaim; })[0];
    clear(box);
    box.hidden = !c;
    if (!c) return;
    box.appendChild(el("h3", "", c.id + (c.label ? " · " + c.label : "") + " — " + c.status));
    box.appendChild(el("p", "hint", c.categoryLabel));
    var facts = el("div", "facts");
    fact(facts, "Claimed", c.claimed);
    fact(facts, "Rule 89(4) ceiling", c.maxRefund);
    fact(facts, "Zero-rated goods turnover" + (c.goodsFromInvoices ? " (from invoices)" : ""), c.goodsTurnover);
    fact(facts, "Invoices in the claim", c.invoices + (c.blockedInvoices ? " (" + c.blockedInvoices + " blocked)" : ""));
    fact(facts, "Relevant date" + (c.relevantDateEntered ? "" : " (from EGM/SB)"), c.relevantDate);
    fact(facts, "Last date to file", c.lastDateToFile);
    fact(facts, "Filed on · ARN", c.filedOn ? c.filedOn + " · " + c.arn : "");
    fact(facts, "Acknowledgement due", c.ackDue);
    fact(facts, "Provisional order due", c.provisionalDue);
    fact(facts, "Provisional share expected", c.filedOn ? c.provisionalExpected : "");
    fact(facts, "Final order due", c.finalDue);
    fact(facts, "Sanctioned", c.sanctioned);
    fact(facts, "Received", c.paid);
    fact(facts, "Outstanding", c.outstanding);
    fact(facts, "Interest on late payments", c.interestOnLatePayments);
    fact(facts, "Interest running to today", c.interestAccruing);
    box.appendChild(facts);
    box.appendChild(findings(c.findings));

    if (c.invoiceList.length) {
      box.appendChild(el("h4", "", "Export invoices under LUT in these months"));
      var it = el("table", "board");
      it.appendChild(row(["Invoice", "Status", "Turnover"], true));
      c.invoiceList.forEach(function (x) {
        var tr = row([x.invoiceNo, statusChip(x.status, x.status === "BLOCKED" ? "Blocked" : x.status === "CHECK" ? "Warnings" : "Ready"), x.turnover]);
        num(tr.children[2]);
        it.appendChild(tr);
      });
      var w = el("div", "tablewrap"); w.appendChild(it); box.appendChild(w);
    }

    box.appendChild(el("h4", "", "Steps"));
    var et = el("table", "board");
    if (c.events.length) {
      et.appendChild(row(["Date", "Form", "Step", "Amount", "Reference", "Note"], true));
      c.events.forEach(function (e) { var tr = row([e.date, e.form, e.label, e.amount, e.reference, e.note]); num(tr.children[3]); et.appendChild(tr); });
    } else {
      et.appendChild(row(["Not filed yet. Record the RFD-01 filing with its ARN first."]));
    }
    var ew = el("div", "tablewrap"); ew.appendChild(et); box.appendChild(ew);

    var form = el("form", "grid3");
    var kind = el("select"); kind.name = "kind"; kind.id = "e-kind";
    state.eventKinds.forEach(function (k) { var o = el("option", "", k.form + " · " + k.label); o.value = k.code; kind.appendChild(o); });
    form.appendChild(field("Step", kind));
    var date = el("input"); date.type = "date"; date.name = "date"; date.id = "e-date"; date.value = state.today; date.required = true;
    form.appendChild(field("Date", date));
    var amount = el("input"); amount.type = "text"; amount.name = "amount"; amount.id = "e-amount"; amount.inputMode = "decimal";
    form.appendChild(field("Amount (₹) — orders and payments", amount));
    var ref = el("input"); ref.type = "text"; ref.name = "reference"; ref.id = "e-reference";
    form.appendChild(field("ARN / order / payment reference", ref));
    var note = el("input"); note.type = "text"; note.name = "note"; note.id = "e-note";
    form.appendChild(field("Note", note));
    var br = el("div", "btnrow span");
    var add = el("button", "btn primary", "Record step"); add.type = "submit";
    br.appendChild(add);
    br.appendChild(button("Undo last step", function () {
      api("DELETE", "/api/event?claim=" + c.id).then(function (s) { apply(s, "Last step removed."); }).catch(fail);
    }, "btn ghost"));
    br.appendChild(button("Edit claim", function () { editClaim(c); }, "btn ghost"));
    br.appendChild(button("Delete claim", function () {
      if (!window.confirm("Delete claim " + c.id + " and its steps?")) return;
      api("DELETE", "/api/claim?id=" + c.id).then(function (s) { openClaim = null; apply(s, "Claim deleted."); }).catch(fail);
    }, "btn ghost danger"));
    form.appendChild(br);
    form.addEventListener("submit", function (e) {
      e.preventDefault();
      api("POST", "/api/event?claim=" + c.id, formData(form)).then(function (s) { apply(s, "Step recorded."); }).catch(fail);
    });
    box.appendChild(el("h4", "", "Record the next step"));
    box.appendChild(form);
  }

  function field(label, input) {
    var d = el("div", "field");
    var l = el("label", "", label);
    l.htmlFor = input.id;
    d.appendChild(l);
    d.appendChild(input);
    return d;
  }

  function editClaim(c) {
    var form = byId("claim-form");
    editingClaim = c ? c.id : null;
    form.reset();
    byId("claim-form-title").textContent = c ? "Edit claim " + c.id : "New claim";
    if (c) fill(form, c.form);
    form.hidden = false;
    byId("c-label").focus();
  }

  /* ---------- wiring ---------- */

  byId("filter").addEventListener("change", drawCases);
  byId("new-claim").addEventListener("click", function () { editClaim(null); });
  byId("claim-cancel").addEventListener("click", function () { byId("claim-form").hidden = true; });
  byId("claim-form").addEventListener("submit", function (e) {
    e.preventDefault();
    var body = formData(e.target);
    var req = editingClaim ? api("PUT", "/api/claim?id=" + editingClaim, body) : api("POST", "/api/claim", body);
    req.then(function (s) {
      e.target.hidden = true;
      if (!editingClaim) openClaim = s.claims[s.claims.length - 1].id;
      apply(s, "Claim saved.");
    }).catch(fail);
  });
  byId("use-limits").addEventListener("click", function () {
    api("POST", "/api/limits").then(function (s) { apply(s, "Time limits set to those in the rules."); }).catch(fail);
  });
  byId("settings-form").addEventListener("submit", function (e) {
    e.preventDefault();
    api("PUT", "/api/settings", formData(e.target)).then(function (s) { apply(s, "Settings saved."); }).catch(fail);
  });

  api("GET", "/api/state").then(function (s) { apply(s); }).catch(fail);
})();
