package com.shouryuuko.aizo.analysis;

import java.util.List;

public record PathTraffic(long total, int distinct, List<Item> items) {
    public record Item(String path, long count) { }
}
