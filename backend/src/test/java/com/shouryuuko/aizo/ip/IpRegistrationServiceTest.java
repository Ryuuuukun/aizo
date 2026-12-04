package com.shouryuuko.aizo.ip;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IpRegistrationServiceTest {
    @Test
    void usesLongestApprovedPrefixAndCachesPublishedDetails() {
        var remoteCalls = new ArrayList<URI>();
        var service = service(uri -> {
            remoteCalls.add(uri);
            return bytes(uri.getHost().equals("data.iana.org") ? """
                    {"services": [
                      [["8.8.8.0/25"], ["https://unapproved.example/"]],
                      [["8.0.0.0/8"], ["https://rdap.apnic.net/"]],
                      [["8.8.8.0/24", "invalid"], ["https://rdap.arin.net/registry/"]]
                    ]}
                    """ : """
                    {
                      "objectClassName": "ip network",
                      "name": "PUBLIC-NET",
                      "handle": "NETWORK-ID",
                      "type": "ALLOCATION",
                      "parentHandle": "PARENT-ID",
                      "startAddress": "8.8.8.0",
                      "endAddress": "8.8.8.255",
                      "status": ["active"],
                      "remarks": [{"description": ["Published network description."]}],
                      "events": [{"eventAction": "registration", "eventDate": "2015-12-01T22:13:46Z"}],
                      "entities": [
                        {"roles": ["technical"], "vcardArray": ["vcard", [["fn", {}, "text", "Technical Contact"]]]},
                        {"handle": "REGISTRANT-ID", "roles": ["registrant"], "vcardArray": ["vcard", [
                          ["fn", {}, "text", "Registrant"],
                          ["org", {}, "text", ["Registry Example Inc."]],
                          ["adr", {"label": "Example address\\nUnited States"}, "text", ""]
                        ]]}
                      ],
                      "cidr0_cidrs": [{"v4prefix": "8.8.8.0", "length": 24}]
                    }
                    """);
        });

        var result = service.lookup(IpNetwork.parseAddress("8.8.8.8"));
        assertTrue(result.available());
        assertEquals("ARIN", result.registry());
        assertEquals("US", result.countryCode());
        assertEquals("Registry Example Inc.", result.organization());
        assertEquals("PUBLIC-NET", result.networkName());
        assertEquals("8.8.8.255", result.endAddress());
        assertEquals(List.of("8.8.8.0/24"), result.cidrs());
        assertEquals(List.of("active"), result.statuses());
        assertEquals(List.of("Published network description."), result.descriptions());
        assertEquals("registration", result.events().getFirst().action());
        assertEquals("REGISTRANT-ID", result.entities().getLast().handle());
        assertEquals(result, service.lookup(IpNetwork.parseAddress("8.8.8.8")));
        assertEquals(List.of(URI.create("https://data.iana.org/rdap/ipv4.json"),
                URI.create("https://rdap.arin.net/registry/ip/8.8.8.8")), remoteCalls);
    }

    @Test
    void supportsIpv6AndLeavesMissingRegistrationFieldsEmpty() {
        var remoteCalls = new ArrayList<URI>();
        var service = service(uri -> {
            remoteCalls.add(uri);
            return bytes(uri.getHost().equals("data.iana.org") ? """
                    {"services": [[["2a00::/12"], ["https://rdap.db.ripe.net/"]]]}
                    """ : """
                    {"objectClassName": "ip network", "name": "IPV6-NET", "country": "DE"}
                    """);
        });

        var result = service.lookup(IpNetwork.parseAddress("2a00::1"));
        assertTrue(result.available());
        assertEquals("DE", result.countryCode());
        assertEquals("Германия", result.country());
        assertEquals("v6", result.ipVersion());
        assertNull(result.organization());
        assertEquals("https://data.iana.org/rdap/ipv6.json", remoteCalls.getFirst().toString());
        assertEquals("rdap.db.ripe.net", remoteCalls.getLast().getHost());
    }

    @Test
    void privateAndSpecialAddressesNeverQueryRemoteServices() {
        var service = service(uri -> { throw new AssertionError("Unexpected external request"); });
        for (String input : List.of("127.0.0.1", "10.0.0.1", "100.72.1.1", "fc00::1", "::ffff:192.168.0.1")) {
            var result = service.lookup(IpNetwork.parseAddress(input));
            assertEquals("private", result.scope());
            assertFalse(result.available());
            assertNull(result.source());
        }
        for (String input : List.of("192.0.2.1", "198.51.100.1", "2001:db8::1", "ff02::1", "240.0.0.1")) {
            var result = service.lookup(IpNetwork.parseAddress(input));
            assertEquals("special", result.scope());
            assertFalse(result.available());
        }
    }

    @Test
    void unavailableRegistryReturnsAnEmptyResultAndShortTermNegativeCache() {
        var remoteCalls = new ArrayList<URI>();
        var service = service(uri -> {
            remoteCalls.add(uri);
            if (uri.getHost().equals("data.iana.org")) {
                return bytes("""
                        {"services": [[["8.0.0.0/8"], ["https://rdap.arin.net/registry/"]]]}
                        """);
            }
            throw new IOException("Registry unavailable");
        });

        var result = service.lookup(IpNetwork.parseAddress("8.8.8.8"));
        assertFalse(result.available());
        assertEquals("public", result.scope());
        assertEquals("ARIN", result.registry());
        assertTrue(result.cidrs().isEmpty());
        assertEquals(result, service.lookup(IpNetwork.parseAddress("8.8.8.8")));
        assertEquals(2, remoteCalls.size());
    }

    @Test
    void controllerRejectsHostNamesPortsUrlsAndScopedAddresses(@TempDir Path directory) {
        var controller = new IpRegistrationController(
                service(uri -> { throw new AssertionError("Unexpected external request"); }),
                new IpGeolocationService(directory.toString()));
        for (String input : List.of("localhost", "https://8.8.8.8", "1.2.3.4:80", "fe80::1%12",
                "127.1", "010.0.0.1", "8.8.8.900", "8.8.8.8/24", "::no")) {
            var exception = assertThrows(ResponseStatusException.class, () -> controller.lookup(input));
            assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
            assertEquals(HttpStatus.BAD_REQUEST,
                    assertThrows(ResponseStatusException.class, () -> controller.location(input)).getStatusCode());
        }
    }

    @Test
    void locationUsesNeitherRdapNorDnsWithoutALocalDatabase(@TempDir Path directory) {
        var controller = new IpRegistrationController(
                service(uri -> { throw new AssertionError("Unexpected external request"); }),
                new IpGeolocationService(directory.toString()));

        var publicLocation = controller.location("8.8.8.8").getBody();
        assertEquals("public", publicLocation.scope());
        assertFalse(publicLocation.available());
        assertTrue(publicLocation.message().contains("не подключена"));

        var privateLocation = controller.location("192.168.0.1").getBody();
        assertEquals("private", privateLocation.scope());
        assertFalse(privateLocation.available());
        assertNull(privateLocation.country());
    }

    private static IpRegistrationService service(IpRegistrationService.RdapTransport transport) {
        return new IpRegistrationService(JsonMapper.builder().build(), transport, Clock.systemUTC());
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
