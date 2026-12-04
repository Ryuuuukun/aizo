package com.shouryuuko.aizo.analysis;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Pattern;

final class BehaviorDetector {
    private static final int MAX_TRACKED_CLIENTS = 16_384;
    private static final int FLOOD_REQUESTS = 120;
    private static final long FLOOD_WINDOW = 10_000;
    private static final int AUTH_FAILURES = 10;
    private static final long AUTH_WINDOW = 60_000;
    private static final int SCAN_PATHS = 12;
    private static final long SCAN_WINDOW = 30_000;
    private static final long RAPID_SCAN_WINDOW = 5_000;
    private static final int REPEATED_REQUESTS = 10;
    private static final long REPLAY_MAX_GAP = 2_000;
    private static final long REPLAY_WINDOW = 12_000;

    private static final Pattern AUTH_PATH = Pattern.compile(
            "(?:^|/)(?:login|log-in|signin|sign-in|authenticate|auth(?:entication)?|sessions?|token|oauth2?)"
                    + "(?:\\.[a-z0-9]{1,8})?(?:/|$)");
    private static final Pattern STATIC_PATH = Pattern.compile(
            "\\.(?:js|mjs|css|map|ico|png|jpe?g|gif|webp|svg|woff2?|ttf|webmanifest)(?:$|/)");
    private final LinkedHashMap<String, Client> clients = new LinkedHashMap<>(256, 0.75f, true);

    void inspect(AccessLogReader.Request request, String path, List<LogReport.Threat> signals) {
        Client state = clients.computeIfAbsent(request.ip(), ignored -> new Client());
        if (clients.size() > MAX_TRACKED_CLIENTS) clients.pollFirstEntry();
        long time = request.time();
        // A late access-log line still receives signature checks without corrupting the time windows.
        if (time < state.lastTime) return;
        long gap = state.lastTime == Long.MIN_VALUE ? Long.MAX_VALUE : time - state.lastTime;
        state.lastTime = time;

        state.volume.add(time);
        boolean flood = state.volume.within(time, FLOOD_WINDOW);
        if (flood) {
            signals.add(new LogReport.Threat("dos", "Не менее " + FLOOD_REQUESTS
                    + " запросов с одного IP за " + FLOOD_WINDOW / 1_000 + " секунд"));
        }
        if (path == null) return;

        int status = request.status();
        boolean staticResource = path.indexOf('.') >= 0 && STATIC_PATH.matcher(path).find();
        boolean authFailure = (status == 401 && !staticResource)
                || ((status == 403 || status == 429) && AUTH_PATH.matcher(path).find());
        if (authFailure) {
            if (state.authFailures == null) state.authFailures = new RecentTimes(AUTH_FAILURES);
            state.authFailures.add(time);
            if (state.authFailures.within(time, AUTH_WINDOW)) {
                signals.add(new LogReport.Threat("bruteforce", "Не менее " + AUTH_FAILURES
                        + " отказов в аутентификации с одного IP за " + AUTH_WINDOW / 1_000 + " секунд"));
            }
        }

        boolean rapidEnumeration = false;
        if ((status == 400 || status == 403 || status == 404 || status == 405) && !staticResource) {
            if (state.failedPaths == null) state.failedPaths = new RecentPaths();
            state.failedPaths.add(fingerprint(0, path), time);
            if (state.failedPaths.countSince(time - SCAN_WINDOW) >= SCAN_PATHS) {
                if (signals.stream().noneMatch(signal -> signal.type().equals("scan"))) {
                    signals.add(new LogReport.Threat("scan", "Не менее " + SCAN_PATHS
                            + " разных недоступных путей с одного IP за " + SCAN_WINDOW / 1_000 + " секунд"));
                }
                rapidEnumeration = state.failedPaths.countSince(time - RAPID_SCAN_WINDOW) >= SCAN_PATHS;
            }
        }

        long route = fingerprint(request.method().hashCode(), path);
        if (state.lastRoute != route || gap > REPLAY_MAX_GAP) {
            state.replays.clear();
            state.lastRoute = route;
        }
        state.replays.add(time);
        if (rapidEnumeration) {
            signals.add(new LogReport.Threat("automation", "Быстрый перебор: не менее " + SCAN_PATHS
                    + " разных недоступных путей за " + RAPID_SCAN_WINDOW / 1_000 + " секунд", 85));
            return;
        }
        if (!state.replays.within(time, REPLAY_WINDOW) || staticResource) return;

        long elapsed = time - state.replays.oldest();
        // Access logs often resolve time only to seconds. A single busy second is weak cadence evidence.
        if (elapsed < 3_000 && !flood) return;
        int score = 55;
        if (state.replays.maxGap() <= 1_000) score += 25;
        if (status >= 400 || !request.method().equals("GET")) score += 10;
        if (flood) score += 10;
        if (score >= 75) {
            signals.add(new LogReport.Threat("automation", "Не менее " + REPEATED_REQUESTS
                    + " повторов одного метода и пути с короткими интервалами (" + elapsed / 1_000
                    + " с на серию); признаки автоматизации", score));
        }
    }

    private static long fingerprint(int seed, String path) {
        long hash = 0xcbf29ce484222325L ^ seed;
        for (int i = 0; i < path.length(); i++) hash = (hash ^ path.charAt(i)) * 0x100000001b3L;
        return hash;
    }

    private static final class Client {
        final RecentTimes volume = new RecentTimes(FLOOD_REQUESTS);
        final RecentTimes replays = new RecentTimes(REPEATED_REQUESTS);
        long lastRoute;
        long lastTime = Long.MIN_VALUE;
        RecentTimes authFailures;
        RecentPaths failedPaths;
    }

    private static final class RecentTimes {
        private final int capacity;
        private long[] times;
        private int size;
        private int next;

        RecentTimes(int capacity) {
            this.capacity = capacity;
            times = new long[Math.min(4, capacity)];
        }

        void add(long time) {
            if (size == times.length && times.length < capacity) {
                times = Arrays.copyOf(times, Math.min(times.length * 2, capacity));
                next = size;
            }
            times[next] = time;
            next = (next + 1) % times.length;
            if (size < times.length) size++;
        }

        void clear() {
            size = 0;
            next = 0;
        }

        boolean within(long time, long interval) {
            return size == capacity && time - oldest() <= interval;
        }

        long oldest() {
            return times[next];
        }

        long maxGap() {
            long maximum = 0;
            long previous = oldest();
            for (int i = 1; i < size; i++) {
                long current = times[(next + i) % times.length];
                maximum = Math.max(maximum, current - previous);
                previous = current;
            }
            return maximum;
        }
    }

    private static final class RecentPaths {
        private final long[] paths = new long[SCAN_PATHS];
        private final long[] times = new long[SCAN_PATHS];
        private int size;

        void add(long path, long time) {
            int oldest = 0;
            for (int i = 0; i < size; i++) {
                if (paths[i] == path) {
                    times[i] = time;
                    return;
                }
                if (times[i] < times[oldest]) oldest = i;
            }
            int index = size < paths.length ? size++ : oldest;
            paths[index] = path;
            times[index] = time;
        }

        int countSince(long since) {
            int count = 0;
            for (int i = 0; i < size; i++) {
                if (times[i] >= since) count++;
            }
            return count;
        }
    }
}
