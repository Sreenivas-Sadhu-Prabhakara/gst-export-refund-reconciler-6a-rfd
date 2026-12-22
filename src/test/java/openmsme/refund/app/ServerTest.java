package openmsme.refund.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerTest {

    @TempDir
    Path dir;

    private Server server;
    private String base;
    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void start() throws IOException {
        Clock clock = Clock.fixed(Instant.parse("2026-12-08T06:00:00Z"), ZoneOffset.UTC);
        server = new Server(Store.open(dir.resolve("data.json")), clock, new InetSocketAddress("127.0.0.1", 0));
        server.start();
        base = "http://127.0.0.1:" + server.address().getPort();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    private HttpResponse<String> call(String method, String path, Object body) throws Exception {
        HttpRequest.Builder r = HttpRequest.newBuilder(URI.create(base + path));
        String text = body == null ? null : body instanceof String s ? s : Json.write(body);
        r.method(method, text == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(text));
        return client.send(r.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String sample(String name) throws IOException {
        try (InputStream in = ServerTest.class.getResourceAsStream("/web/samples/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void loadExample() throws Exception {
        for (String[] f : new String[][] {{"BOOKS", "books.csv"}, {"GSTR1", "gstr1-6a.csv"}, {"ICEGATE", "shipping-bills.csv"}}) {
            HttpResponse<String> r = call("POST", "/api/import", Map.of("source", f[0], "csv", sample(f[1]), "replace", true));
            assertEquals(200, r.statusCode(), r.body());
        }
    }

    @Test
    void servesTheInterfaceAndSamples() throws Exception {
        HttpResponse<String> r = call("GET", "/", null);
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("<title>GST Export Refund Reconciler"));
        assertEquals(200, call("GET", "/assets/app.js", null).statusCode());
        assertEquals(200, call("GET", "/samples/books.csv", null).statusCode());
        assertEquals(404, call("GET", "/../pom.xml", null).statusCode());
        assertEquals(404, call("GET", "/nothing.html", null).statusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void reconcilesTheExampleAndTracksAClaim() throws Exception {
        assertEquals(200, call("PUT", "/api/settings", Map.of("gstin", "29ABCDE1234F1Z5", "valueTolerance", "1.00",
                "igstTolerance", "1.00", "interestPercent", "6")).statusCode());
        loadExample();
        assertEquals(200, call("PUT", "/api/threeb", Map.of("period", "2026-10", "igst", "4,41,900.00")).statusCode());

        Map<String, Object> s = Json.parseObject(call("GET", "/api/state", null).body());
        Map<String, Object> rec = (Map<String, Object>) s.get("reconciliation");
        Map<String, Object> sum = (Map<String, Object>) rec.get("summary");
        assertEquals("2", String.valueOf(sum.get("ready")));
        assertEquals("4", String.valueOf(sum.get("blocked")));
        assertEquals("₹2,61,900.00", sum.get("igstBlocked"));
        assertEquals(7, ((List<?>) rec.get("cases")).size());

        HttpResponse<String> csv = call("GET", "/api/reconciliation.csv", null);
        assertTrue(csv.body().startsWith("Invoice number,"));
        assertTrue(csv.body().contains("INVOICE_NO"));
        assertTrue(csv.headers().firstValue("Content-Disposition").orElse("").contains("2026-12-08"));

        assertEquals(200, call("POST", "/api/claim", Map.of("label", "October LUT", "category", "GOODS", "from", "2026-10",
                "to", "2026-10", "netItc", "2,40,000", "adjustedTurnover", "40,00,000", "claimed", "90,000")).statusCode());
        HttpResponse<String> filed = call("POST", "/api/event?claim=C1", Map.of("kind", "FILED", "date", "2026-11-02",
                "reference", "AA2911260012345"));
        assertEquals(200, filed.statusCode(), filed.body());
        Map<String, Object> claim = (Map<String, Object>) ((List<?>) Json.parseObject(filed.body()).get("claims")).get(0);
        assertEquals("Deemed acknowledged, look for RFD-02", claim.get("status"), "36 days without an answer");
        assertEquals("2026-11-12", claim.get("ackDue"));
        assertEquals("2026-11-17", claim.get("provisionalDue"));
        assertEquals("₹90,000.00", claim.get("maxRefund"));
        assertEquals("2027-01-01", claim.get("finalDue"));

        Map<String, Object> limits = Json.parseObject(call("POST", "/api/limits", "").body());
        assertEquals("", limits.get("limitsNotice"));
        assertEquals("10", String.valueOf(((Map<String, Object>) limits.get("settings")).get("ackDaysNow")));

        HttpResponse<String> early = call("POST", "/api/event?claim=C1", Map.of("kind", "ACKNOWLEDGED", "date", "2026-10-01"));
        assertEquals(400, early.statusCode());
        assertEquals(409, call("PUT", "/api/claim?id=C1", Map.of("from", "2026-10", "claimed", "1")).statusCode());
        assertEquals(200, call("DELETE", "/api/event?claim=C1", null).statusCode());
        assertEquals(200, call("DELETE", "/api/claim?id=C1", null).statusCode());
    }

    @Test
    void reportsBadInputAsClientErrors() throws Exception {
        HttpResponse<String> bad = call("POST", "/api/import", Map.of("source", "BOOKS", "csv", "Invoice No,IGST\nA,1.234\n"));
        assertEquals(400, bad.statusCode());
        assertTrue(bad.body().contains("line 2"));
        assertEquals(400, call("POST", "/api/import", Map.of("source", "NOPE", "csv", "x")).statusCode());
        assertEquals(400, call("PUT", "/api/threeb", Map.of("period", "Oct", "igst", "1")).statusCode());
        assertEquals(400, call("PUT", "/api/settings", Map.of("gstin", "bad")).statusCode());
        assertEquals(400, call("POST", "/api/event?claim=C9", Map.of("kind", "FILED", "date", "2026-11-02", "reference", "A"))
                .statusCode());
        assertEquals(400, call("POST", "/api/claim", "{not json").statusCode());
        assertEquals(404, call("GET", "/api/nothing", null).statusCode());
    }

    @Test
    void refusesCrossOriginWrites() throws Exception {
        HttpRequest r = HttpRequest.newBuilder(URI.create(base + "/api/threeb"))
                .header("Origin", "https://evil.example")
                .PUT(HttpRequest.BodyPublishers.ofString("{\"period\":\"2026-10\",\"igst\":\"1\"}")).build();
        assertEquals(403, client.send(r, HttpResponse.BodyHandlers.ofString()).statusCode());
    }
}
