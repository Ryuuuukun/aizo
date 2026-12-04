package com.shouryuuko.aizo.history;

import com.shouryuuko.aizo.dto.response.IpStatsResponse;
import com.shouryuuko.aizo.dto.response.TopIpsResponse;
import com.shouryuuko.aizo.ip.IpGeolocationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnalysisHistoryTests {
    private static final UUID OWNER = UUID.randomUUID();
    private static final AnalysisHistory.Filters ALL = new AnalysisHistory.Filters(null, null, null, null);
    private static final String LOG = """
            192.0.2.1 192.0.2.2 - - [29/Jan/2026:13:49:30 +0300] "GET /shop/items?q=a HTTP/1.1" 200 20
            192.0.2.3 192.0.2.2 - - [29/Jan/2026:13:49:31 +0300] "GET /shop/cart HTTP/1.1" 404 12
            192.0.2.1 192.0.2.2 - - [29/Jan/2026:13:49:32 +0300] "POST /auth/login HTTP/1.1" 401 10
            """;

    @TempDir
    Path storage;

    @Test
    void persistingAnImportKeepsReportAndRequestsAccessibleOnlyToItsOwner() throws Exception {
        var saved = save(history(), "../sample.log", LOG);
        assertEquals("sample.log", saved.name());
        assertEquals(3L, saved.requestCount());
        Instant.parse(saved.importedAt());

        var reopened = history();
        assertEquals(1, reopened.list(OWNER).size());
        assertEquals(saved.id(), reopened.list(OWNER).getFirst().id());
        assertEquals(saved.name(), reopened.report(OWNER, saved.id()).name());

        var secondPage = reopened.requests(OWNER, saved.id(), ALL, null, 1, 1);
        assertEquals(3L, secondPage.total());
        assertEquals("/shop/cart", secondPage.entries().getFirst().target());

        var otherUser = UUID.randomUUID();
        assertTrue(reopened.list(otherUser).isEmpty());
        var foreignId = assertThrows(ResponseStatusException.class, () -> reopened.report(otherUser, saved.id()));
        assertEquals(HttpStatus.NOT_FOUND, foreignId.getStatusCode());
        assertThrows(ResponseStatusException.class, () -> reopened.requests(otherUser, saved.id(), ALL, null, 0, 1));
        assertThrows(ResponseStatusException.class, () -> reopened.paths(otherUser, saved.id(), ALL, true, null, 10));
        assertThrows(ResponseStatusException.class, () -> reopened.topIps(otherUser, saved.id(), ALL, 5, null));
    }

    @Test
    void requestAndPathFiltersUseTheFullLogAndAnExclusiveEnd() throws Exception {
        var history = history();
        var saved = save(history, "sample.log", LOG);
        var from = Instant.parse("2026-01-29T10:49:31Z").toEpochMilli();
        var to = Instant.parse("2026-01-29T10:49:32Z").toEpochMilli();
        var filter = new AnalysisHistory.Filters(from, to, "get", 4);

        var requests = history.requests(OWNER, saved.id(), filter, "SHOP", 0, 10);
        assertEquals(1L, requests.total());
        assertEquals(404, requests.entries().getFirst().status());

        var directory = history.paths(OWNER, saved.id(), ALL, true, "/shop", 10);
        assertEquals(2L, directory.total());
        assertEquals("/shop", directory.items().getFirst().path());
        assertEquals(2L, directory.items().getFirst().count());

        var fullPath = history.paths(OWNER, saved.id(), filter, false, "/shop", 10);
        assertEquals(1L, fullPath.total());
        assertEquals("/shop/cart", fullPath.items().getFirst().path());
        assertEquals(List.of(new IpStatsResponse("192.0.2.3", 1L)),
                history.topIps(OWNER, saved.id(), filter, 5, null).items());
    }

    @Test
    void invalidUploadDoesNotLeaveAHistoryEntryOrRawFile() throws Exception {
        var history = history();
        var error = assertThrows(ResponseStatusException.class, () -> save(history, "invalid.log", "unsupported line\n"));
        assertEquals(422, error.getStatusCode().value());
        assertTrue(history.list(OWNER).isEmpty());
        try (var files = Files.list(storage.resolve(OWNER.toString()))) {
            assertEquals(0, files.count());
        }
    }

    private AnalysisHistory history() {
        return new AnalysisHistory(JsonMapper.builder().build(), storage.toString(),
                new IpGeolocationService(storage.resolve("geoip").toString()));
    }

    private ImportSummary save(AnalysisHistory history, String name, String content) throws Exception {
        var bytes = content.getBytes(StandardCharsets.UTF_8);
        try (var input = new ByteArrayInputStream(bytes)) {
            return history.save(OWNER, name, bytes.length, input);
        }
    }
}
