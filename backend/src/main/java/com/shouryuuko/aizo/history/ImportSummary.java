package com.shouryuuko.aizo.history;

import java.util.UUID;

public record ImportSummary(UUID id, String name, long size, String importedAt, long requestCount, long alertCount) {
}
