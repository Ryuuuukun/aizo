package com.shouryuuko.aizo.ip;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Service
public class IpRegistrationService {
    private static final URI BOOTSTRAP_V4 = URI.create("https://data.iana.org/rdap/ipv4.json");
    private static final URI BOOTSTRAP_V6 = URI.create("https://data.iana.org/rdap/ipv6.json");
    private static final Map<URI, String> REGISTRIES = Map.of(
            URI.create("https://rdap.afrinic.net/rdap/"), "AFRINIC",
            URI.create("https://rdap.apnic.net/"), "APNIC",
            URI.create("https://rdap.arin.net/registry/"), "ARIN",
            URI.create("https://rdap.db.ripe.net/"), "RIPE NCC",
            URI.create("https://rdap.lacnic.net/rdap/"), "LACNIC");
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(8);
    private static final Duration STALE_AFTER = Duration.ofHours(12);
    private static final Duration FAILURE_TTL = Duration.ofMinutes(2);
    private static final String PUBLIC = "public";
    private static final Locale RUSSIAN = Locale.forLanguageTag("ru");
    private static final int CACHE_CAPACITY = 2_048;
    private static final long MAX_RESPONSE_BYTES = 2_000_000;

    private final ObjectMapper json;
    private final RdapTransport transport;
    private final Clock clock;
    private final Map<URI, CacheEntry<List<Delegation>>> delegations = new HashMap<>();
    private final Map<String, CacheEntry<IpRegistration>> registrationCache = new LinkedHashMap<>(16, .75f, true);

    @Autowired
    public IpRegistrationService(ObjectMapper json) {
        this(json, httpTransport(), Clock.systemUTC());
    }

    IpRegistrationService(ObjectMapper json, RdapTransport transport, Clock clock) {
        this.json = json;
        this.transport = transport;
        this.clock = clock;
    }

    IpRegistration lookup(InetAddress address) {
        String scope = IpNetwork.scope(address);
        String literal = address.getHostAddress();
        String version = address instanceof Inet4Address ? "v4" : "v6";
        if (!PUBLIC.equals(scope)) {
            String message = "private".equals(scope)
                    ? "Локальный или частный адрес. Для него нет публичных данных регистрации."
                    : "Адрес специального назначения. Публичный владелец сети не определяется.";
            return IpRegistration.unavailable(literal, scope, version, null, null, message);
        }

        synchronized (registrationCache) {
            var cached = registrationCache.get(literal);
            if (cached != null && cached.isFresh(clock.instant())) return cached.value();
        }
        var result = lookupPublic(address, literal, version);
        synchronized (registrationCache) {
            registrationCache.put(literal, new CacheEntry<>(result,
                    clock.instant().plus(result.available() ? STALE_AFTER : FAILURE_TTL)));
            if (registrationCache.size() > CACHE_CAPACITY) registrationCache.remove(registrationCache.keySet().iterator().next());
        }
        return result;
    }

    private IpRegistration lookupPublic(InetAddress address, String literal, String version) {
        URI bootstrap = address instanceof Inet4Address ? BOOTSTRAP_V4 : BOOTSTRAP_V6;
        byte[] bytes = address.getAddress();
        var delegation = getDelegations(bootstrap).stream()
                .filter(item -> item.network().matches(bytes))
                .max(Comparator.comparingInt(item -> item.network().bits()))
                .orElse(null);
        if (delegation == null) {
            return IpRegistration.unavailable(literal, PUBLIC, version, null, null,
                    "Не удалось определить региональный реестр для этого адреса.");
        }

        URI source = delegation.endpoint().resolve("ip/" + literal);
        var network = fetch(source);
        if (network == null || !"ip network".equals(text(network, "objectClassName"))) {
            return IpRegistration.unavailable(literal, PUBLIC, version, delegation.registry(), source.toString(),
                    "Реестр временно недоступен или не опубликовал сведения об этом адресе.");
        }
        return readRegistration(literal, version, delegation.registry(), source, network);
    }

    private synchronized List<Delegation> getDelegations(URI bootstrap) {
        var cached = delegations.get(bootstrap);
        if (cached != null && cached.isFresh(clock.instant())) return cached.value();

        var document = fetch(bootstrap);
        List<Delegation> entries = new ArrayList<>();
        if (document != null) {
            for (var service : document.path("services")) {
                if (!service.isArray() || service.size() < 2) continue;
                URI endpoint = approvedEndpoint(service.path(1));
                if (endpoint == null) continue;
                for (var prefix : service.path(0)) {
                    if (!prefix.isString()) continue;
                    try {
                        entries.add(new Delegation(IpNetwork.parse(prefix.asString()), endpoint, REGISTRIES.get(endpoint)));
                    } catch (IllegalArgumentException ex) {
                        // Other valid prefixes in the same response remain usable.
                    }
                }
            }
        }
        boolean refreshed = !entries.isEmpty();
        List<Delegation> result = refreshed ? List.copyOf(entries) : cached == null ? List.of() : cached.value();
        delegations.put(bootstrap, new CacheEntry<>(result, clock.instant().plus(refreshed ? STALE_AFTER : FAILURE_TTL)));
        return result;
    }

    private static URI approvedEndpoint(JsonNode endpoints) {
        for (var endpoint : endpoints) {
            if (!endpoint.isString()) continue;
            try {
                URI uri = URI.create(endpoint.asString());
                if (REGISTRIES.containsKey(uri)) return uri;
            } catch (IllegalArgumentException ex) {
                // Skip malformed registry URLs.
            }
        }
        return null;
    }

    private JsonNode fetch(URI source) {
        try {
            byte[] data = transport.get(source);
            return data == null ? null : json.readTree(data);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        } catch (IOException | tools.jackson.core.JacksonException ex) {
            return null;
        }
    }

    private static IpRegistration readRegistration(String literal, String version, String registry,
                                                   URI source, JsonNode network) {
        String countryCode = countryCode(text(network, "country"));
        String organization = null;
        List<IpRegistration.Entity> entities = new ArrayList<>();
        for (var entity : network.path("entities")) {
            List<String> roles = strings(entity.path("roles"));
            String name = vcardValue(entity, "org");
            if (name == null) name = vcardValue(entity, "fn");
            if (roles.contains("registrant")) {
                if (organization == null) organization = name;
                if (countryCode == null) countryCode = vcardCountry(entity);
            }
            entities.add(new IpRegistration.Entity(text(entity, "handle"), name, roles));
        }
        String country = countryCode == null ? null : Locale.of("", countryCode).getDisplayCountry(RUSSIAN);
        List<String> descriptions = new ArrayList<>();
        for (var remark : network.path("remarks")) {
            descriptions.addAll(strings(remark.path("description")));
        }
        List<IpRegistration.Event> events = new ArrayList<>();
        for (var event : network.path("events")) {
            String action = text(event, "eventAction");
            String date = text(event, "eventDate");
            if (action != null && date != null) events.add(new IpRegistration.Event(action, date));
        }
        List<String> cidrs = new ArrayList<>();
        for (var block : network.path("cidr0_cidrs")) {
            String prefix = text(block, "v4prefix");
            if (prefix == null) prefix = text(block, "v6prefix");
            if (prefix != null && block.path("length").isIntegralNumber()) {
                String cidr = prefix + "/" + block.path("length").asInt();
                try {
                    IpNetwork.parse(cidr);
                    cidrs.add(cidr);
                } catch (IllegalArgumentException ex) {
                    // The start and end addresses remain available if a prefix extension is malformed.
                }
            }
        }
        return new IpRegistration(literal, PUBLIC, countryCode, country, organization,
                text(network, "name"), text(network, "handle"), version, text(network, "type"),
                text(network, "parentHandle"), text(network, "startAddress"), text(network, "endAddress"),
                List.copyOf(cidrs), strings(network.path("status")), List.copyOf(descriptions),
                List.copyOf(entities), List.copyOf(events), registry, source.toString(), true, null);
    }

    private static String vcardValue(JsonNode entity, String field) {
        for (var property : entity.path("vcardArray").path(1)) {
            if (!field.equals(text(property.path(0)))) continue;
            var value = property.path(3);
            if (value.isArray()) {
                var parts = strings(value);
                if (!parts.isEmpty()) return String.join(", ", parts);
            } else {
                String result = text(value);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static String vcardCountry(JsonNode entity) {
        for (var property : entity.path("vcardArray").path(1)) {
            if ("adr".equals(text(property.path(0)))) {
                String code = countryCode(text(property.path(1), "cc"));
                if (code == null) code = countryCode(text(property.path(3).path(6)));
                if (code == null) {
                    String label = text(property.path(1), "label");
                    if (label != null && label.contains("\n")) {
                        String lastLine = label.substring(label.lastIndexOf('\n') + 1).strip();
                        // Registries may publish only a formatted address. A bare regional abbreviation is ambiguous.
                        if (lastLine.length() > 2) code = countryCode(lastLine);
                    }
                }
                if (code != null) return code;
            }
        }
        return null;
    }

    private static String countryCode(String country) {
        if (country == null) return null;
        if (country.matches("[a-zA-Z]{2}")) return country.toUpperCase(Locale.ROOT);
        for (String code : Locale.getISOCountries()) {
            if (Locale.of("", code).getDisplayCountry(Locale.ENGLISH).equalsIgnoreCase(country)) return code;
        }
        return null;
    }

    private static String text(JsonNode node, String key) {
        return text(node.path(key));
    }

    private static String text(JsonNode node) {
        if (!node.isString()) return null;
        String value = node.asString().strip();
        return value.isEmpty() ? null : value;
    }

    private static List<String> strings(JsonNode list) {
        List<String> values = new ArrayList<>();
        list.forEach(node -> values.add(text(node)));
        return values.stream().filter(Objects::nonNull).toList();
    }

    private static RdapTransport httpTransport() {
        var client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(4))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        return uri -> {
            var request = HttpRequest.newBuilder(uri)
                    .timeout(REQUEST_TIMEOUT)
                    .header("Accept", "application/rdap+json, application/json")
                    .GET()
                    .build();
            var response = client.send(request, info -> HttpResponse.BodySubscribers.limiting(
                    HttpResponse.BodySubscribers.ofByteArray(), MAX_RESPONSE_BYTES));
            return response.statusCode() == 200 ? response.body() : null;
        };
    }

    @FunctionalInterface
    interface RdapTransport {
        byte[] get(URI uri) throws IOException, InterruptedException;
    }

    private record Delegation(IpNetwork network, URI endpoint, String registry) {}

    private record CacheEntry<T>(T value, Instant expiresAt) {
        boolean isFresh(Instant now) {
            return now.isBefore(expiresAt);
        }
    }
}
