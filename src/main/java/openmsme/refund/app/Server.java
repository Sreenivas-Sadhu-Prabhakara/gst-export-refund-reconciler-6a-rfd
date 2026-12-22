package openmsme.refund.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import openmsme.refund.domain.ClaimEvent;
import openmsme.refund.domain.ClaimTracker;
import openmsme.refund.domain.DocImport;
import openmsme.refund.domain.ExportDoc;
import openmsme.refund.domain.Money;
import openmsme.refund.domain.Reconciler;
import openmsme.refund.domain.Report;
import openmsme.refund.domain.Source;

/**
 * The local web interface and its JSON API, on the JDK's built-in HTTP server.
 * Same-origin only: the interface is served from the jar's resources and talks
 * to /api on the same loopback address. No outbound request of any kind.
 */
final class Server {

    private static final int MAX_BODY = 8 << 20;

    private final Store store;
    private final Clock clock;
    private final HttpServer http;

    Server(Store store, Clock clock, InetSocketAddress addr) throws IOException {
        this.store = store;
        this.clock = clock;
        this.http = HttpServer.create(addr, 0);
        http.createContext("/api/", this::api);
        http.createContext("/", this::asset);
    }

    void start() {
        http.start();
    }

    void stop() {
        http.stop(0);
    }

    InetSocketAddress address() {
        return http.getAddress();
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    // ---------- static files ----------

    private static final Map<String, String> TYPES = Map.of(
            "html", "text/html; charset=utf-8", "css", "text/css; charset=utf-8",
            "js", "text/javascript; charset=utf-8", "svg", "image/svg+xml", "csv", "text/csv; charset=utf-8");

    private void asset(HttpExchange ex) throws IOException {
        try (ex) {
            if (!"GET".equals(ex.getRequestMethod()) && !"HEAD".equals(ex.getRequestMethod())) {
                send(ex, 405, "text/plain; charset=utf-8", "method not allowed");
                return;
            }
            String p = ex.getRequestURI().getPath();
            if (p.equals("/")) {
                p = "/index.html";
            }
            // Only plain names under web/ are served; nothing with .. or a backslash.
            if (p.contains("..") || p.contains("\\") || !p.matches("/[A-Za-z0-9_./-]+")) {
                send(ex, 404, "text/plain; charset=utf-8", "not found");
                return;
            }
            String ext = p.substring(p.lastIndexOf('.') + 1);
            String type = TYPES.get(ext);
            try (InputStream in = Server.class.getResourceAsStream("/web" + p)) {
                if (in == null || type == null) {
                    send(ex, 404, "text/plain; charset=utf-8", "not found");
                    return;
                }
                send(ex, 200, type, in.readAllBytes());
            }
        }
    }

    // ---------- API ----------

    private void api(HttpExchange ex) throws IOException {
        try (ex) {
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();
            Map<String, String> q = query(ex.getRequestURI().getRawQuery());
            try {
                if (!"GET".equals(method) && !sameOrigin(ex)) {
                    sendError(ex, 403, "cross-origin request refused");
                    return;
                }
                route(ex, method, path, q);
            } catch (IllegalArgumentException e) {
                sendError(ex, 400, e.getMessage());
            } catch (IllegalStateException e) {
                sendError(ex, 409, e.getMessage());
            }
        }
    }

    private void route(HttpExchange ex, String method, String path, Map<String, String> q) throws IOException {
        String key = method + " " + path;
        switch (key) {
            case "GET /api/state" -> sendJson(ex, 200, state());
            case "PUT /api/settings" -> {
                Map<String, Object> b = body(ex);
                store.update(book -> book.setSettings(Codec.settingsForm(b)));
                sendJson(ex, 200, state());
            }
            case "POST /api/limits" -> {
                store.update(book -> book.useStandardLimits());
                sendJson(ex, 200, state());
            }
            case "POST /api/import" -> {
                Map<String, Object> b = body(ex);
                Source source = Source.parse(Codec.str(b, "source"));
                List<ExportDoc> rows = DocImport.parse(source, Codec.str(b, "csv"));
                int n = store.write(book -> book.load(source, rows, Codec.bool(b, "replace")));
                Map<String, Object> out = state();
                out.put("message", n + " row(s) loaded into " + source.label() + ".");
                sendJson(ex, 200, out);
            }
            case "DELETE /api/doc" -> {
                store.update(book -> book.deleteDoc(q.getOrDefault("id", "")));
                sendJson(ex, 200, state());
            }
            case "DELETE /api/source" -> {
                Source source = Source.parse(q.get("source"));
                store.update(book -> book.clear(source));
                sendJson(ex, 200, state());
            }
            case "PUT /api/threeb" -> {
                Map<String, Object> b = body(ex);
                String raw = Codec.str(b, "igst");
                Long igst = raw.isBlank() ? null : Money.parse(raw);
                store.update(book -> book.setThreeB(Codec.str(b, "period"), igst));
                sendJson(ex, 200, state());
            }
            case "POST /api/claim" -> {
                Map<String, Object> b = body(ex);
                store.write(book -> book.addClaim(Codec.claimForm(b)));
                sendJson(ex, 200, state());
            }
            case "PUT /api/claim" -> {
                Map<String, Object> b = body(ex);
                store.update(book -> book.updateClaim(q.getOrDefault("id", ""), Codec.claimForm(b)));
                sendJson(ex, 200, state());
            }
            case "DELETE /api/claim" -> {
                store.update(book -> book.deleteClaim(q.getOrDefault("id", "")));
                sendJson(ex, 200, state());
            }
            case "POST /api/event" -> {
                Map<String, Object> b = body(ex);
                ClaimEvent e = Codec.eventForm(b);
                store.update(book -> book.addEvent(q.getOrDefault("claim", ""), e, today()));
                sendJson(ex, 200, state());
            }
            case "DELETE /api/event" -> {
                store.update(book -> book.undoEvent(q.getOrDefault("claim", "")));
                sendJson(ex, 200, state());
            }
            case "GET /api/reconciliation.csv" -> {
                String csv = store.read(book -> Report.csv(book.reconcile()));
                ex.getResponseHeaders().set("Content-Disposition",
                        "attachment; filename=\"export-refund-reconciliation-" + today() + ".csv\"");
                send(ex, 200, "text/csv; charset=utf-8", csv);
            }
            default -> sendError(ex, 404, "no such endpoint: " + key);
        }
    }

    private Map<String, Object> state() {
        LocalDate today = today();
        return store.read(book -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("today", today.toString());
            m.put("dataFile", store.path().toString());
            Map<String, Object> s = Codec.settings(book.settings());
            s.put("valueTolerance", Money.plain(book.settings().valueTolerance()));
            s.put("igstTolerance", Money.plain(book.settings().igstTolerance()));
            s.put("interestPercent", java.math.BigDecimal.valueOf(book.settings().interestBasisPoints(), 2).toPlainString());
            m.put("settings", s);
            m.put("limitsNotice", book.limitsNotice(today));
            Map<String, Object> counts = new LinkedHashMap<>();
            for (Source src : Source.values()) {
                counts.put(src.name(), book.docs().stream().filter(d -> d.source() == src).count());
            }
            m.put("counts", counts);
            Reconciler.Result r = book.reconcile();
            m.put("reconciliation", Codec.result(r));
            List<Object> claims = new ArrayList<>();
            for (ClaimTracker.View v : book.claimViews(r, today)) {
                claims.add(Codec.claimView(v));
            }
            m.put("claims", claims);
            List<Object> kinds = new ArrayList<>();
            for (ClaimEvent.Kind k : ClaimEvent.Kind.values()) {
                kinds.add(Map.of("code", k.name(), "form", k.form(), "label", k.label(), "hasAmount", k.hasAmount()));
            }
            m.put("eventKinds", kinds);
            return m;
        });
    }

    // A page on another site could otherwise POST to this loopback port from the owner's browser.
    private static boolean sameOrigin(HttpExchange ex) {
        String origin = ex.getRequestHeaders().getFirst("Origin");
        String host = ex.getRequestHeaders().getFirst("Host");
        if (origin == null) {
            return true;
        }
        return host != null && (origin.equals("http://" + host) || origin.equals("https://" + host));
    }

    private static Map<String, Object> body(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BODY) {
                    throw new IllegalArgumentException("request body too large");
                }
            }
            String s = out.toString(StandardCharsets.UTF_8);
            return s.isBlank() ? new HashMap<>() : Json.parseObject(s);
        }
    }

    static Map<String, String> query(String raw) {
        Map<String, String> q = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return q;
        }
        for (String part : raw.split("&")) {
            int eq = part.indexOf('=');
            String k = eq < 0 ? part : part.substring(0, eq);
            String v = eq < 0 ? "" : part.substring(eq + 1);
            q.put(URLDecoder.decode(k, StandardCharsets.UTF_8), URLDecoder.decode(v, StandardCharsets.UTF_8));
        }
        return q;
    }

    private static void sendJson(HttpExchange ex, int status, Object body) throws IOException {
        send(ex, status, "application/json; charset=utf-8", Json.write(body));
    }

    private static void sendError(HttpExchange ex, int status, String message) throws IOException {
        sendJson(ex, status, Map.of("error", message == null ? "error" : message));
    }

    private static void send(HttpExchange ex, int status, String type, String body) throws IOException {
        send(ex, status, type, body.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange ex, int status, String type, byte[] body) throws IOException {
        var h = ex.getResponseHeaders();
        h.set("Content-Type", type);
        h.set("X-Content-Type-Options", "nosniff");
        h.set("Referrer-Policy", "no-referrer");
        h.set("Cache-Control", "no-store");
        h.set("X-Frame-Options", "DENY");
        boolean head = "HEAD".equals(ex.getRequestMethod());
        ex.sendResponseHeaders(status, head ? -1 : body.length);
        if (!head) {
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
        }
    }
}
