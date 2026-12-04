package com.shouryuuko.aizo.analysis;

import com.shouryuuko.aizo.dto.response.IpStatsResponse;
import com.shouryuuko.aizo.dto.response.TopIpsResponse;
import com.shouryuuko.aizo.ip.IpCountry;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogAnalyzerTests {
    private final LogAnalyzer analyzer = new LogAnalyzer();

    @Test
    void parsesBothFormatsAndSkipsMalformedAndOversizedLines() throws Exception {
        String raw = "2001:db8::1 - - [29/Jan/2026:13:49:30 +0300] \"GET / HTTP/2.0\" 200 - \"-\" \"Example browser\"\r\n"
                + "bad line\n"
                + "x".repeat(300_000) + "\n"
                + "\n"
                + row("192.0.2.1", "GET", "/api?sort=updated", 503, 31);

        var report = report(raw);
        assertEquals(2, report.skipped());
        assertEquals(Instant.parse("2026-01-29T10:49:30Z").toEpochMilli(), report.first());
        assertEquals(2, report.requests().size());
        assertEquals(5, report.requests().getFirst().line());
        assertEquals("/api?sort=updated", report.requests().getFirst().target());
        assertEquals("2001:db8::1", report.requests().getLast().ip());
        assertEquals(1, report.buckets().size());
        assertArrayEquals(new long[]{1, 0, 0, 1, 0}, report.buckets().getFirst().statuses());
        assertNull(report.requests().getFirst().threat());
    }

    @Test
    void recognizesAllSignatureCategoriesAndCountsOneRequestWithMultipleSignals() throws Exception {
        String raw = String.join("\n",
                row("192.0.2.1", "GET", "/api?q=UNION%2520SELECT", 404, 0),
                row("192.0.2.2", "GET", "/api?route=%2e%2e%2f", 404, 1),
                row("192.0.2.3", "GET", "/api?term=%7c" + "powershell.exe", 404, 2),
                row("192.0.2.4", "GET", "/api?term=%3cscript", 404, 3),
                row("192.0.2.5", "GET", "/.git/", 404, 4),
                row("192.0.2.6", "GET", "/.env?term=%3cscript", 404, 5));

        var result = report(raw);
        var bucket = result.buckets().getFirst();
        assertEquals(6, bucket.alerts());
        assertEquals(1L, bucket.threats().get("sqli"));
        assertEquals(1L, bucket.threats().get("traversal"));
        assertEquals(1L, bucket.threats().get("command"));
        assertEquals(2L, bucket.threats().get("xss"));
        assertEquals(2L, bucket.threats().get("scan"));
        assertEquals(List.of("xss", "scan"), result.alerts().getFirst().signals().stream()
                .map(LogReport.Threat::type).toList());
    }

    @Test
    void detectsTimedPatternsPerClient() throws Exception {
        StringBuilder raw = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            raw.append(row("192.0.2.1", "POST", "/auth/login", 401, i)).append('\n');
            raw.append(row("192.0.2.2", "GET", "/api/catalog?p=" + i, 200, i)).append('\n');
            raw.append(row("192.0.2.3", "GET", "/assets/main.js", 200, i)).append('\n');
            raw.append(row("192.0.2.7", "GET", "/private", 401, i)).append('\n');
        }
        for (int i = 0; i < 120; i++) {
            raw.append(row("192.0.2.4", "GET", "/catalog", 200, 15 + i / 30)).append('\n');
        }
        for (int i = 0; i < 12; i++) {
            raw.append(row("192.0.2.5", "GET", "/unavailable/" + i, 404, 30 + i)).append('\n');
            raw.append(row("192.0.2.6", "GET", "/unavailable/" + i, 404, 30 + i / 3)).append('\n');
        }

        var result = report(raw.toString());
        assertTrue(hasSignal(result, "192.0.2.1", "bruteforce"));
        assertTrue(hasSignal(result, "192.0.2.2", "automation"));
        assertFalse(hasSignal(result, "192.0.2.3", "automation"));
        assertTrue(hasSignal(result, "192.0.2.4", "dos"));
        assertTrue(hasSignal(result, "192.0.2.5", "scan"));
        assertFalse(hasSignal(result, "192.0.2.5", "automation"));
        assertTrue(hasSignal(result, "192.0.2.6", "automation"));
        assertTrue(hasSignal(result, "192.0.2.7", "bruteforce"));
    }

    @Test
    void ranksPathsIndependentlyOfQueryAndSupportsDirectoryTimeMethodAndStatusFilters() throws Exception {
        String raw = String.join("\n",
                row("192.0.2.1", "GET", "/api/items?page=1", 200, 0),
                row("192.0.2.1", "GET", "https://example.test/api/items?page=2", 200, 1),
                row("192.0.2.1", "POST", "/api/checkout", 403, 2),
                row("192.0.2.1", "GET", "/apix/items", 200, 3),
                row("192.0.2.1", "GET", "/", 200, 4));
        long start = Instant.parse("2026-01-29T10:49:00Z").toEpochMilli();

        var full = analyzer.paths(input(raw), null, null, false, "/api", "get", 2, 10);
        assertEquals(new PathTraffic(2, 1, List.of(new PathTraffic.Item("/api/items", 2))), full);
        var filtered = analyzer.paths(input(raw), start + 1_000, start + 3_000, true, null, null, null, 1);
        assertEquals(new PathTraffic(2, 1, List.of(new PathTraffic.Item("/api", 2))), filtered);

        var ranked = analyzer.paths(input(raw), null, null, true, null, null, null, 2);
        assertEquals(new PathTraffic(5, 3, List.of(new PathTraffic.Item("/api", 3), new PathTraffic.Item("/", 1))), ranked);
    }

    @Test
    void ranksTopIpsFromFullLogAndAppliesExclusiveTimeRange() throws Exception {
        String raw = String.join("\n",
                row("192.0.2.1", "GET", "/first", 200, 0),
                row("192.0.2.2", "GET", "/second", 200, 1),
                row("192.0.2.1", "GET", "/third", 200, 2),
                row("192.0.2.3", "GET", "/fourth", 200, 3));
        long start = Instant.parse("2026-01-29T10:49:01Z").toEpochMilli();
        long end = Instant.parse("2026-01-29T10:49:03Z").toEpochMilli();

        assertEquals(List.of(
                new IpStatsResponse("192.0.2.1", 1L),
                new IpStatsResponse("192.0.2.2", 1L)),
                analyzer.topIps(input(raw), start, end, 5));
        assertEquals(List.of(new IpStatsResponse("192.0.2.1", 2L)),
                analyzer.topIps(input(raw), null, null, 1));

        String longLog = String.join("\n", IntStream.range(0, 2_010)
                .mapToObj(index -> row(index < 2_005 ? "192.0.2.1" : "192.0.2.2", "GET", "/asset", 200, 0))
                .toList());
        assertEquals(List.of(new IpStatsResponse("192.0.2.1", 2_005L)),
                analyzer.topIps(input(longLog), null, null, 1));
    }

    @Test
    void filtersTopIpsByCountryAndReturnsAvailableCountries() throws Exception {
        String raw = String.join("\n",
                row("192.0.2.1", "GET", "/first", 200, 0),
                row("192.0.2.2", "GET", "/second", 200, 1),
                row("192.0.2.1", "GET", "/third", 200, 2),
                row("192.0.2.3", "GET", "/fourth", 200, 3));
        var stats = analyzer.topIps(input(raw), null, null, 5, "CA", ip -> switch (ip) {
            case "192.0.2.1" -> new IpCountry("US", "США");
            case "192.0.2.2" -> new IpCountry("CA", "Канада");
            default -> null;
        });

        assertEquals(List.of(new IpStatsResponse("192.0.2.2", 1L)), stats.items());
        assertEquals(List.of(
                new TopIpsResponse.Country("CA", "Канада", 1),
                new TopIpsResponse.Country("US", "США", 1)), stats.countries());
    }

    @Test
    void supportsMoreThanTwoHundredThousandDistinctIps() throws Exception {
        int addressCount = 200_001;
        var raw = new StringBuilder(addressCount * 90);
        for (int index = 0; index < addressCount; index++) {
            String ip = "10." + ((index >> 16) & 255) + "." + ((index >> 8) & 255) + "." + (index & 255);
            raw.append(row(ip, "GET", "/asset", 200, 0)).append('\n');
        }

        assertEquals(List.of(new IpStatsResponse("10.0.0.0", 1L)),
                analyzer.topIps(input(raw.toString()), null, null, 1));
    }

    @Test
    void readsAllRequestsOnDemandAndSupportsEarlyStopWithoutLosingReportTotals() throws Exception {
        String raw = String.join("\n", IntStream.range(0, 2_010)
                .mapToObj(index -> row("192.0.2.1", "GET", "/assets/" + index + ".css", 200, 0)).toList());
        var report = report(raw);
        assertEquals(2_000, report.requests().size());
        assertEquals(2_010, report.buckets().getFirst().requests());
        var lines = new ArrayList<Long>();
        analyzer.entries(input(raw), entry -> {
            lines.add(entry.line());
            return lines.size() < 3;
        });
        assertEquals(List.of(1L, 2L, 3L), lines);
    }

    @Test
    void streamsFullTargetForSearchAndBoundsReportPreview() throws Exception {
        String path = "/api?q=" + "a".repeat(4_096) + "search-tail";
        String raw = row("192.0.2.1", "GET", path, 200, 0);
        var matches = new ArrayList<LogReport.Entry>();

        analyzer.entries(input(raw), entry -> {
            if (entry.target().endsWith("search-tail")) matches.add(entry);
            return true;
        });

        assertEquals(path, matches.getFirst().target());
        assertEquals(matches.getFirst().preview(), report(raw).requests().getFirst());
        assertTrue(matches.getFirst().preview().target().endsWith("…"));
    }

    @Test
    void reportsWhenExactPathKeysExceedTheMemoryBudget() {
        String suffix = "a".repeat(240_000);
        String raw = String.join("\n", IntStream.range(0, 51)
                .mapToObj(index -> row("192.0.2.1", "GET", "/" + index + "/" + suffix, 200, 0)).toList());

        assertThrows(LogAnalysisLimitException.class,
                () -> analyzer.paths(input(raw), null, null, false, null, null, null, 10));
    }

    private static boolean hasSignal(LogReport report, String ip, String type) {
        return report.alerts().stream().filter(entry -> entry.ip().equals(ip))
                .anyMatch(entry -> entry.signals().stream().anyMatch(threat -> threat.type().equals(type)));
    }

    private LogReport report(String raw) throws Exception {
        return analyzer.analyze(input(raw), "sample.log", raw.getBytes(StandardCharsets.UTF_8).length);
    }

    private static ByteArrayInputStream input(String raw) {
        return new ByteArrayInputStream(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static String row(String ip, String method, String path, int status, int second) {
        return "%s 192.0.2.200 - - [29/Jan/2026:13:49:%02d +0300] \"%s %s HTTP/1.1\" %d 42"
                .formatted(ip, second, method, path, status);
    }
}
