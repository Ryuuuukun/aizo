package com.shouryuuko.aizo.ip;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.net.InetAddress;

@RestController
@RequestMapping("/api/ip")
public class IpRegistrationController {
    private final IpRegistrationService service;
    private final IpGeolocationService geolocation;

    public IpRegistrationController(IpRegistrationService service, IpGeolocationService geolocation) {
        this.service = service;
        this.geolocation = geolocation;
    }

    @GetMapping
    public ResponseEntity<IpRegistration> lookup(@RequestParam("address") String input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.lookup(address(input)));
    }

    @GetMapping("/location")
    public ResponseEntity<IpLocation> location(@RequestParam("address") String input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(geolocation.lookup(address(input)));
    }

    private static InetAddress address(String input) {
        try {
            return IpNetwork.parseAddress(input);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected an IPv4 or IPv6 address");
        }
    }
}
