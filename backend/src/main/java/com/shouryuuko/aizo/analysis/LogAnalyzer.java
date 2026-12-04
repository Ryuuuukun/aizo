package com.shouryuuko.aizo.analysis;

import com.shouryuuko.aizo.dto.response.IpStatsResponse;
import com.shouryuuko.aizo.dto.response.TopIpsResponse;
import com.shouryuuko.aizo.ip.IpCountry;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.Function;
import java.util.function.Predicate;

public final class LogAnalyzer {
    private static final long HOUR = 3_600_000;
    private static final int REQUEST_PREVIEWS = 2_000;
    private static final int ALERT_PREVIEWS = 10_000;
    private static final int MAX_DISTINCT_HOURS = 30_000;
    private static final int MAX_DISTINCT_PATHS = 200_000;
    private static final int MAX_PATH_KEY_CHARACTERS = 12_000_000;
    private static final Comparator<PathTraffic.Item> PATH_ORDER = Comparator
            .comparingLong(PathTraffic.Item::count).reversed().thenComparing(PathTraffic.Item::path);

    public LogReport analyze(InputStream input, String name, long size) throws IOException {
        var storage = new Summary();
        long skipped = readEntries(input, entry -> {
            storage.add(entry);
            return true;
        });
        return storage.report(name, size, skipped);
    }

    public void entries(InputStream input, Predicate<LogReport.Entry> onEntry) throws IOException {
        readEntries(input, onEntry);
    }

    private long readEntries(InputStream input, Predicate<LogReport.Entry> onEntry) throws IOException {
        var detector = new BehaviorDetector();
        return new AccessLogReader().read(input, request -> {
            String normalized = ThreatRules.normalize(request.target());
            String path = pathOf(normalized);
            var matches = ThreatRules.signatures(normalized, path, request.status());
            detector.inspect(request, path, matches);

            var signals = List.copyOf(matches);
            return onEntry.test(new LogReport.Entry(request.line(), request.time(), request.ip(), request.method(),
                    request.target(), request.status(), request.bytes(), signals.isEmpty() ? null : signals.getFirst(), signals));
        });
    }

    public PathTraffic paths(InputStream input, Long from, Long to, boolean directory, String prefix,
                             String method, Integer statusClass, int limit) throws IOException {
        if (from != null && to != null && from > to) throw new IllegalArgumentException("Invalid time range");
        if (statusClass != null && (statusClass < 1 || statusClass > 5)) throw new IllegalArgumentException("Invalid status class");
        if (limit < 1) throw new IllegalArgumentException("Invalid path limit");
        String pathPrefix = normalizePrefix(prefix);
        String methodFilter = method == null ? "" : method.strip();
        long first = from == null ? Long.MIN_VALUE : from;
        long end = to == null ? Long.MAX_VALUE : to;
        var traffic = new PathCounts();

        new AccessLogReader().read(input, request -> {
            if (request.time() < first || request.time() >= end
                    || (statusClass != null && request.status() / 100 != statusClass)
                    || (!methodFilter.isEmpty() && !methodFilter.equalsIgnoreCase(request.method()))) return true;
            String path = pathOf(request.target());
            if (path == null || !matchesPrefix(path, pathPrefix)) return true;
            traffic.add(directory ? firstLevel(path) : path);
            return true;
        });
        return traffic.report(limit);
    }

    public List<IpStatsResponse> topIps(InputStream input, Long from, Long to, int limit) throws IOException {
        return topIps(input, from, to, limit, null, ip -> null).items();
    }

    public TopIpsResponse topIps(InputStream input, Long from, Long to, int limit, String countryCode,
                                 Function<String, IpCountry> countryLookup) throws IOException {
        if (from != null && to != null && from >= to) throw new IllegalArgumentException("Invalid time range");
        if (limit < 1) throw new IllegalArgumentException("Invalid IP limit");

        long start = from == null ? Long.MIN_VALUE : from;
        long end = to == null ? Long.MAX_VALUE : to;
        var counts = new HashMap<String, IpCount>();
        var countries = new HashMap<String, CountryCount>();
        new AccessLogReader().read(input, request -> {
            if (request.time() < start || request.time() >= end) return true;
            IpCount ipCount = counts.get(request.ip());
            if (ipCount == null) {
                IpCountry country = countryLookup.apply(request.ip());
                ipCount = new IpCount(country);
                counts.put(request.ip(), ipCount);
                if (country != null) {
                    countries.computeIfAbsent(country.countryCode(), ignored -> new CountryCount(country))
                            .ipCount++;
                }
            }
            ipCount.count++;
            return true;
        });

        var items = counts.entrySet().stream()
                .filter(entry -> countryCode == null || countryCode.equals(entry.getValue().countryCode()))
                .sorted(Comparator.<Map.Entry<String, IpCount>>comparingLong(entry -> entry.getValue().count)
                        .reversed().thenComparing(Map.Entry::getKey))
                .limit(limit)
                .map(entry -> new IpStatsResponse(entry.getKey(), entry.getValue().count))
                .toList();
        var countryItems = countries.values().stream()
                .map(value -> new TopIpsResponse.Country(value.country.countryCode(), value.country.country(), value.ipCount))
                .sorted(Comparator.comparing(TopIpsResponse.Country::country)
                        .thenComparing(TopIpsResponse.Country::countryCode))
                .toList();
        return new TopIpsResponse(items, countryItems);
    }

    private static final class IpCount {
        private final IpCountry country;
        private long count;

        private IpCount(IpCountry country) {
            this.country = country;
        }

        private String countryCode() {
            return country == null ? null : country.countryCode();
        }
    }

    private static final class CountryCount {
        private final IpCountry country;
        private long ipCount;

        private CountryCount(IpCountry country) {
            this.country = country;
        }
    }

    private static String normalizePrefix(String prefix) {
        if (prefix == null || prefix.isBlank()) return "/";
        String path = prefix.strip();
        if (!path.startsWith("/")) path = "/" + path;
        int end = path.length();
        while (end > 1 && path.charAt(end - 1) == '/') end--;
        return path.substring(0, end);
    }

    private static boolean matchesPrefix(String path, String prefix) {
        return prefix.equals("/") || path.equals(prefix)
                || (path.startsWith(prefix) && path.length() > prefix.length() && path.charAt(prefix.length()) == '/');
    }

    static String pathOf(String target) {
        int end = target.length();
        int query = target.indexOf('?');
        int fragment = target.indexOf('#');
        if (query >= 0) end = query;
        if (fragment >= 0) end = Math.min(end, fragment);
        if (target.startsWith("/")) return target.substring(0, end);
        boolean https = target.regionMatches(true, 0, "https://", 0, 8);
        if (!https && !target.regionMatches(true, 0, "http://", 0, 7)) return null;
        int start = target.indexOf('/', https ? 8 : 7);
        return start < 0 || start >= end ? "/" : target.substring(start, end);
    }

    private static String firstLevel(String path) {
        int start = 1;
        while (start < path.length() && path.charAt(start) == '/') start++;
        if (start == path.length()) return "/";
        int end = path.indexOf('/', start);
        if (end < 0) end = path.length();
        return start == 1 ? path.substring(0, end) : "/" + path.substring(start, end);
    }

    private static <T> void append(ArrayDeque<T> queue, T value, int capacity) {
        if (queue.size() == capacity) queue.removeFirst();
        queue.addLast(value);
    }

    private static final class PathCounts {
        private final Map<String, Long> counts = new HashMap<>();
        private int keyCharacters;
        private long total;

        void add(String path) {
            Long current = counts.get(path);
            if (current == null) {
                if (counts.size() >= MAX_DISTINCT_PATHS || path.length() > MAX_PATH_KEY_CHARACTERS - keyCharacters) {
                    throw new LogAnalysisLimitException("Слишком много уникальных путей для одной диаграммы. Сузьте период или укажите префикс.");
                }
                keyCharacters += path.length();
                counts.put(path, 1L);
            } else {
                counts.put(path, current + 1);
            }
            total++;
        }

        PathTraffic report(int limit) {
            var top = new PriorityQueue<PathTraffic.Item>(Math.max(1, Math.min(limit, counts.size())),
                    PATH_ORDER.reversed());
            counts.forEach((path, count) -> {
                var item = new PathTraffic.Item(path, count);
                if (top.size() < limit) {
                    top.add(item);
                } else if (PATH_ORDER.compare(item, top.element()) < 0) {
                    top.remove();
                    top.add(item);
                }
            });
            return new PathTraffic(total, counts.size(), top.stream().sorted(PATH_ORDER).toList());
        }
    }

    private static final class Summary {
        private final Map<Long, Counters> hours = new HashMap<>();
        private final ArrayDeque<LogReport.Entry> requests = new ArrayDeque<>();
        private final ArrayDeque<LogReport.Entry> alerts = new ArrayDeque<>();
        private long first = Long.MAX_VALUE;
        private long last = Long.MIN_VALUE;

        void add(LogReport.Entry entry) {
            first = Math.min(first, entry.time());
            last = Math.max(last, entry.time());
            long hour = Math.floorDiv(entry.time(), HOUR) * HOUR;
            var counters = hours.computeIfAbsent(hour, stamp -> {
                if (hours.size() >= MAX_DISTINCT_HOURS) {
                    throw new LogAnalysisLimitException("В журнале слишком много разных часов. Разбейте файл на меньшие периоды.");
                }
                return new Counters(stamp);
            });
            counters.add(entry);
            var preview = entry.preview();
            append(requests, preview, REQUEST_PREVIEWS);
            if (!entry.signals().isEmpty()) append(alerts, preview, ALERT_PREVIEWS);
        }

        LogReport report(String name, long size, long skipped) {
            var buckets = hours.values().stream().map(Counters::bucket)
                    .sorted(Comparator.comparingLong(LogReport.Bucket::time)).toList();
            return new LogReport(name, size, first == Long.MAX_VALUE ? 0 : first, last == Long.MIN_VALUE ? 0 : last,
                    skipped, buckets, new ArrayList<>(requests.reversed()), new ArrayList<>(alerts.reversed()));
        }
    }

    private static final class Counters {
        private final long time;
        private final long[] statuses = new long[5];
        private final Map<String, Long> threats = new LinkedHashMap<>();
        private long requests;
        private long bytes;
        private long alerts;

        Counters(long time) {
            this.time = time;
            ThreatRules.TYPES.forEach(type -> threats.put(type, 0L));
        }

        void add(LogReport.Entry entry) {
            requests++;
            bytes += entry.bytes();
            int statusClass = entry.status() / 100;
            statuses[statusClass == 1 ? 4 : statusClass - 2]++;
            if (entry.signals().isEmpty()) return;
            alerts++;
            entry.signals().forEach(signal -> threats.merge(signal.type(), 1L, Long::sum));
        }

        LogReport.Bucket bucket() {
            return new LogReport.Bucket(time, requests, bytes, alerts, statuses, threats);
        }
    }
}
