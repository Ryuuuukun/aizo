package com.shouryuuko.aizo.ip;

import java.util.List;

public record IpRegistration(
        String address,
        String scope,
        String countryCode,
        String country,
        String organization,
        String networkName,
        String handle,
        String ipVersion,
        String networkType,
        String parentHandle,
        String startAddress,
        String endAddress,
        List<String> cidrs,
        List<String> statuses,
        List<String> descriptions,
        List<Entity> entities,
        List<Event> events,
        String registry,
        String source,
        boolean available,
        String message
) {
    public record Entity(String handle, String name, List<String> roles) {}

    public record Event(String action, String date) {}

    static IpRegistration unavailable(String address, String scope, String ipVersion,
                                      String registry, String source, String message) {
        return new IpRegistration(address, scope, null, null, null, null, null, ipVersion,
                null, null, null, null, List.of(), List.of(), List.of(), List.of(), List.of(),
                registry, source, false, message);
    }
}
