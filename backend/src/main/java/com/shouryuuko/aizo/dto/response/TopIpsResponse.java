package com.shouryuuko.aizo.dto.response;

import java.util.List;

public record TopIpsResponse(List<IpStatsResponse> items, List<Country> countries) {
    public record Country(String countryCode, String country, long ipCount) { }
}
