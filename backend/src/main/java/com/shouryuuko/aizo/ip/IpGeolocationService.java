package com.shouryuuko.aizo.ip;

import com.maxmind.db.Reader;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class IpGeolocationService {
    private static final Logger LOGGER = LoggerFactory.getLogger(IpGeolocationService.class);
    private static final Locale RUSSIAN = Locale.forLanguageTag("ru");
    private static final String MAXMIND = "https://www.maxmind.com/";
    private static final List<Source> SOURCES = List.of(
            new Source("GeoLite2-City.mmdb", "GeoLite2 City by MaxMind", MAXMIND),
            new Source("dbip-city-lite.mmdb", "IP Geolocation by DB-IP", "https://db-ip.com/"),
            new Source("GeoLite2-Country.mmdb", "GeoLite2 Country by MaxMind", MAXMIND)
    );

    private final Database database;

    public IpGeolocationService(@Value("${aizo.geoip.directory}") String directory) {
        database = open(Path.of(directory));
    }

    public IpLocation lookup(InetAddress address) {
        String scope = IpNetwork.scope(address);
        if (!"public".equals(scope)) {
            return IpLocation.unavailable(scope, "Геолокация применяется к публичным IP-адресам.");
        }
        if (database == null) {
            return IpLocation.unavailable(scope, "База офлайн-геолокации не подключена.");
        }

        try {
            Map<?, ?> record = database.reader().get(address, Map.class);
            if (record != null) {
                return locationFrom(record, database.source(), database.date());
            }
            return IpLocation.unavailable(scope, "Этого IP-адреса нет в локальной базе.");
        } catch (IOException failure) {
            LOGGER.warn("Could not read the local IP geolocation database", failure);
            return IpLocation.unavailable(scope, "Не удалось прочитать локальную базу геолокации.");
        }
    }

    public IpCountry country(String literal) {
        try {
            IpLocation location = lookup(IpNetwork.parseAddress(literal));
            if (location.countryCode() == null || location.country() == null) return null;
            return new IpCountry(location.countryCode(), location.country());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static IpLocation locationFrom(Map<?, ?> record, Source source, String date) {
        Map<?, ?> countryRecord = asMap(record.get("country"));
        String code = text(countryRecord.get("iso_code"));
        String country = localizedName(countryRecord);
        if (country == null && code != null && Locale.getISOCountries(Locale.IsoCountryCode.PART1_ALPHA2).contains(code)) {
            country = new Locale.Builder().setRegion(code).build().getDisplayCountry(RUSSIAN);
        }
        String region = null;
        if (record.get("subdivisions") instanceof List<?> subdivisions && !subdivisions.isEmpty()) {
            Map<?, ?> first = asMap(subdivisions.getFirst());
            region = localizedName(first);
            if (region == null) region = text(first.get("iso_code"));
        }
        String city = localizedName(asMap(record.get("city")));
        if (country == null && code == null && region == null && city == null) {
            return IpLocation.unavailable("public", "Для этого IP-адреса в базе нет географических данных.");
        }
        return new IpLocation("public", code, country, region, city, source.attribution(), date,
                source.url(), true, null);
    }

    private static Database open(Path directory) {
        for (Source source : SOURCES) {
            Path path = directory.resolve(source.filename());
            if (!Files.isRegularFile(path)) continue;
            try {
                var reader = new Reader(path.toFile());
                String date = reader.getMetadata().buildTime().atOffset(ZoneOffset.UTC).toLocalDate().toString();
                return new Database(reader, source, date);
            } catch (IOException failure) {
                LOGGER.warn("Could not open local geolocation database {}", path, failure);
            }
        }
        return null;
    }

    private static Map<?, ?> asMap(Object value) {
        return value instanceof Map<?, ?> map ? map : Map.of();
    }

    private static String localizedName(Map<?, ?> record) {
        Map<?, ?> names = asMap(record.get("names"));
        String localized = text(names.get("ru"));
        return localized == null ? text(names.get("en")) : localized;
    }

    private static String text(Object value) {
        return value instanceof String string && !string.isBlank() ? string : null;
    }

    @PreDestroy
    void close() throws IOException {
        if (database != null) database.reader().close();
    }

    private record Source(String filename, String attribution, String url) {}
    private record Database(Reader reader, Source source, String date) {}
}
