package com.shouryuuko.aizo.ip;

public record IpLocation(
        String scope,
        String countryCode,
        String country,
        String region,
        String city,
        String dataset,
        String databaseDate,
        String source,
        boolean available,
        String message
) {
    static IpLocation unavailable(String scope, String message) {
        return new IpLocation(scope, null, null, null, null, null, null, null, false, message);
    }
}
