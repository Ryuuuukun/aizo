package com.shouryuuko.aizo.analysis;

import java.util.List;
import java.util.Map;

public record LogReport(
        String name,
        long size,
        long first,
        long last,
        long skipped,
        List<Bucket> buckets,
        List<Entry> requests,
        List<Entry> alerts
) {
    public record Bucket(long time, long requests, long bytes, long alerts, long[] statuses,
                         Map<String, Long> threats) { }

    public record Entry(long line, long time, String ip, String method, String target, int status,
                        long bytes, Threat threat, List<Threat> signals) {
        private static final int MAX_TARGET_PREVIEW = 4_096;

        public Entry preview() {
            if (target.length() <= MAX_TARGET_PREVIEW) return this;
            int cut = MAX_TARGET_PREVIEW;
            if (Character.isSurrogatePair(target.charAt(cut - 1), target.charAt(cut))) cut--;
            return new Entry(line, time, ip, method, target.substring(0, cut) + "…",
                    status, bytes, threat, signals);
        }
    }

    public record Threat(String type, String reason, Integer score) {
        public Threat(String type, String reason) {
            this(type, reason, null);
        }
    }
}
