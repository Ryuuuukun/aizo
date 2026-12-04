package com.shouryuuko.aizo.history;

import com.shouryuuko.aizo.analysis.LogAnalyzer;
import com.shouryuuko.aizo.analysis.LogReport;
import com.shouryuuko.aizo.analysis.PathTraffic;
import com.shouryuuko.aizo.dto.response.IpStatsResponse;
import com.shouryuuko.aizo.dto.response.TopIpsResponse;
import com.shouryuuko.aizo.ip.IpGeolocationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class AnalysisHistory {
    private static final Logger log = LoggerFactory.getLogger(AnalysisHistory.class);
    private static final String MANIFEST = "manifest.json";
    private static final String REPORT = "report.json";
    private static final String ACCESS_LOG = "access.log";
    private final Path directory;
    private final ObjectMapper json;
    private final IpGeolocationService geolocation;
    private final LogAnalyzer analyzer = new LogAnalyzer();

    public AnalysisHistory(ObjectMapper json, @Value("${aizo.history.directory}") String directory,
                           IpGeolocationService geolocation) {
        this.directory = Path.of(directory).toAbsolutePath().normalize();
        this.json = json;
        this.geolocation = geolocation;
    }

    public ImportSummary save(UUID owner, String originalName, long size, InputStream input) throws IOException {
        if (size == 0) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Файл журнала пуст");
        }

        var id = UUID.randomUUID();
        var name = displayName(originalName);
        var ownerDirectory = directory.resolve(owner.toString());
        Files.createDirectories(ownerDirectory);
        var staging = Files.createTempDirectory(ownerDirectory, ".upload-");
        try {
            var logFile = staging.resolve(ACCESS_LOG);
            Files.copy(input, logFile);
            LogReport report;
            try (var source = Files.newInputStream(logFile)) {
                report = analyzer.analyze(source, name, size);
            }
            if (report.buckets().isEmpty()) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "В файле нет поддерживаемых записей журнала");
            }

            var requestCount = report.buckets().stream().mapToLong(LogReport.Bucket::requests).sum();
            var alertCount = report.buckets().stream().mapToLong(LogReport.Bucket::alerts).sum();
            var summary = new ImportSummary(id, name, size, Instant.now().toString(), requestCount, alertCount);
            json.writeValue(staging.resolve(REPORT).toFile(), report);
            json.writeValue(staging.resolve(MANIFEST).toFile(), summary);
            Files.move(staging, ownerDirectory.resolve(id.toString()), StandardCopyOption.ATOMIC_MOVE);
            return summary;
        } finally {
            clearStaging(staging);
        }
    }

    public List<ImportSummary> list(UUID owner) throws IOException {
        var result = new ArrayList<ImportSummary>();
        try (var children = Files.newDirectoryStream(directory.resolve(owner.toString()))) {
            for (var child : children) {
                var manifest = child.resolve(MANIFEST);
                if (!child.getFileName().toString().startsWith(".") && Files.isRegularFile(manifest)) {
                    result.add(read(manifest, ImportSummary.class));
                }
            }
        } catch (NoSuchFileException ignored) {
            return result;
        }
        result.sort(Comparator.comparing((ImportSummary entry) -> Instant.parse(entry.importedAt())).reversed()
                .thenComparing(ImportSummary::id));
        return result;
    }

    public LogReport report(UUID owner, UUID id) throws IOException {
        return read(importDirectory(owner, id).resolve(REPORT), LogReport.class);
    }

    public PathTraffic paths(UUID owner, UUID id, Filters filters, boolean directory, String prefix, int limit) throws IOException {
        try (var input = Files.newInputStream(importDirectory(owner, id).resolve(ACCESS_LOG))) {
            return analyzer.paths(input, filters.from(), filters.to(), directory, prefix,
                    filters.method(), filters.statusClass(), limit);
        }
    }

    public TopIpsResponse topIps(UUID owner, UUID id, Filters filters, int limit, String countryCode) throws IOException {
        try (var input = Files.newInputStream(importDirectory(owner, id).resolve(ACCESS_LOG))) {
            return analyzer.topIps(input, filters.from(), filters.to(), limit, countryCode, geolocation::country);
        }
    }

    public RequestPage requests(UUID owner, UUID id, Filters filters, String search, long offset, int limit) throws IOException {
        var imported = importDirectory(owner, id);
        var matches = new ArrayList<LogReport.Entry>(limit);
        var query = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        var knownTotal = filters.isUnrestricted() && query.isEmpty()
                ? read(imported.resolve(MANIFEST), ImportSummary.class).requestCount() : -1;
        if (knownTotal >= 0 && offset >= knownTotal) {
            return new RequestPage(matches, knownTotal, offset, limit);
        }
        long[] matched = {0};
        try (var input = Files.newInputStream(imported.resolve(ACCESS_LOG))) {
            analyzer.entries(input, entry -> {
                if (filters.includes(entry) && (query.isEmpty() || contains(entry, query))) {
                    if (matched[0]++ >= offset && matches.size() < limit) {
                        matches.add(entry.preview());
                    }
                }
                return knownTotal < 0 || matches.size() < limit;
            });
        }
        return new RequestPage(matches, knownTotal >= 0 ? knownTotal : matched[0], offset, limit);
    }

    private Path importDirectory(UUID owner, UUID id) {
        var path = directory.resolve(owner.toString()).resolve(id.toString());
        if (!Files.isRegularFile(path.resolve(MANIFEST))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Анализ не найден");
        }
        return path;
    }

    private <T> T read(Path file, Class<T> type) throws IOException {
        try (var input = Files.newInputStream(file)) {
            return json.readValue(input, type);
        }
    }

    private static boolean contains(LogReport.Entry entry, String term) {
        return entry.ip().toLowerCase(Locale.ROOT).contains(term)
                || entry.target().toLowerCase(Locale.ROOT).contains(term)
                || entry.method().toLowerCase(Locale.ROOT).contains(term)
                || Integer.toString(entry.status()).contains(term);
    }

    private static String displayName(String name) {
        if (name == null) {
            return ACCESS_LOG;
        }
        var normalized = name.replace('\\', '/');
        var base = normalized.substring(normalized.lastIndexOf('/') + 1).replaceAll("\\p{C}", "").strip();
        return base.isEmpty() ? ACCESS_LOG : base.substring(0, Math.min(256, base.length()));
    }

    private static void clearStaging(Path staging) {
        try {
            Files.deleteIfExists(staging.resolve(MANIFEST));
            Files.deleteIfExists(staging.resolve(REPORT));
            Files.deleteIfExists(staging.resolve(ACCESS_LOG));
            Files.deleteIfExists(staging);
        } catch (IOException e) {
            log.warn("Could not clear the unfinished log import", e);
        }
    }

    public record RequestPage(List<LogReport.Entry> entries, long total, long offset, int limit) {
    }

    record Filters(Long from, Long to, String method, Integer statusClass) {
        Filters {
            if (from != null && to != null && from >= to) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Начало периода должно предшествовать концу");
            }
            if (statusClass != null && (statusClass < 1 || statusClass > 5)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Укажите класс HTTP-статуса от 1 до 5");
            }
            if (method != null) {
                method = method.strip().toUpperCase(Locale.ROOT);
                if (!method.matches("[!#$%&'*+.^_`|~0-9A-Z-]{1,32}")) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Укажите допустимый HTTP-метод");
                }
            }
        }

        boolean includes(LogReport.Entry entry) {
            return (from == null || entry.time() >= from) && (to == null || entry.time() < to)
                    && (method == null || method.equalsIgnoreCase(entry.method()))
                    && (statusClass == null || entry.status() / 100 == statusClass);
        }

        boolean isUnrestricted() {
            return from == null && to == null && method == null && statusClass == null;
        }
    }
}
