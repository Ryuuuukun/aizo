package com.shouryuuko.aizo.services;

import com.shouryuuko.aizo.dto.response.IpStatsResponse;
import com.shouryuuko.aizo.entity.RequestLog;
import com.shouryuuko.aizo.repository.ResponseRepository;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import nl.basjes.parse.core.Field;
import nl.basjes.parse.core.Parser;
import nl.basjes.parse.core.exceptions.DissectionFailure;
import nl.basjes.parse.core.exceptions.InvalidDissectorException;
import nl.basjes.parse.core.exceptions.MissingDissectorsException;
import nl.basjes.parse.httpdlog.HttpdLoglineParser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class ResponseService {

    private static final int BATCH_SIZE = 1000;
    private static final String LOG_FORMAT = "%h %{X-Forwarded-For}i %l %u %t \"%r\" %>s %b";
    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd/MMM/yyyy:HH:mm:ss Z", Locale.ENGLISH);

    private final ResponseRepository responseRepository;
    private final Parser<LogRecordTarget> parser = new HttpdLoglineParser<>(LogRecordTarget.class, LOG_FORMAT);

    @Transactional
    public void writeLogs() throws IOException {
        InputStream resource = getClass().getResourceAsStream("/access.log");
        if (resource == null) {
            throw new FileNotFoundException("Файл ресурса 'access.log' не найден");
        }

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(resource, StandardCharsets.UTF_8))) {
            List<RequestLog> batch = new ArrayList<>(BATCH_SIZE);
            String line;
            int lineNumber = 0;

            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.isBlank()) {
                    continue;
                }

                batch.add(parseLogLine(line, lineNumber));
                if (batch.size() == BATCH_SIZE) {
                    responseRepository.saveAll(batch);
                    batch.clear();
                }
            }

            if (!batch.isEmpty()) {
                responseRepository.saveAll(batch);
            }
        }
    }

    @Transactional(readOnly = true)
    public List<IpStatsResponse> getTopIps(LocalDateTime startDate, LocalDateTime endDate, Integer limit) {
        int pageSize = (limit != null && limit > 0) ? limit : 5;
        return responseRepository.findTopIps(startDate, endDate, pageSize);
    }

    private RequestLog parseLogLine(String line, int lineNumber) throws IOException {
        try {
            LogRecordTarget target = new LogRecordTarget();
            parser.parse(target, line);
            return target.toEntity();
        } catch (MissingDissectorsException | InvalidDissectorException e) {
            throw new IOException("Ошибка конфигурации парсера логов на строке " + lineNumber, e);
        } catch (DissectionFailure e) {
            throw new IOException("Неверный формат записи в access.log на строке " + lineNumber, e);
        } catch (DateTimeParseException e) {
            throw new IOException("Некорректный формат даты в access.log на строке " + lineNumber, e);
        } catch (NumberFormatException e) {
            throw new IOException("Некорректное числовое значение (размер ответа) в access.log на строке " + lineNumber, e);
        }
    }

    @Setter
    public static class LogRecordTarget {
        private String ip;
        private String ip2;
        private String logname;
        private String user;
        private String rawDate;
        private String method;
        private String path;
        private String params;
        private String response;
        private String rawSize;
        private String protocol;
        private String protocolVersion;

        @Field("IP:connection.client.host")
        public void setIp(String ip) { this.ip = ip; }

        @Field("IP:request.header.x-forwarded-for")
        public void setIp2(String ip2) { this.ip2 = ip2; }

        @Field("STRING:connection.client.logname")
        public void setLogname(String logname) { this.logname = logname; }

        @Field("STRING:connection.client.user")
        public void setUser(String user) { this.user = user; }

        @Field("TIME.STAMP:request.receive.time")
        public void setRawDate(String rawDate) { this.rawDate = rawDate; }

        @Field("HTTP.METHOD:request.firstline.method")
        public void setMethod(String method) { this.method = method; }

        @Field("HTTP.PATH:request.firstline.uri.path")
        public void setPath(String path) { this.path = path; }

        @Field("HTTP.QUERYSTRING:request.firstline.uri.query")
        public void setParams(String params) { this.params = params; }

        @Field("HTTP.PROTOCOL:request.firstline.protocol")
        public void setProtocol(String protocol) { this.protocol = protocol; }

        @Field("HTTP.PROTOCOL.VERSION:request.firstline.protocol.version")
        public void setProtocolVersion(String protocolVersion) { this.protocolVersion = protocolVersion; }

        @Field("HTTP.STATUS:request.status.last")
        public void setResponse(String response) { this.response = response; }

        @Field("BYTESCLF:response.body.bytes")
        public void setRawSize(String rawSize) { this.rawSize = rawSize; }

        public RequestLog toEntity() {
            String fullVersion = (protocol != null && protocolVersion != null)
                    ? protocol + "/" + protocolVersion
                    : protocolVersion;

            boolean isEmpty = (logname == null || "-".equals(logname));
            String parsedName = "-".equals(user) ? null : user;

            LocalDateTime parsedDate = null;
            if (rawDate != null) {
                String cleanTimestamp = rawDate.replaceAll(":\\s+", ":");
                parsedDate = OffsetDateTime.parse(cleanTimestamp, DATE_FORMATTER).toLocalDateTime();
            }

            Long parsedSize = (rawSize == null || "-".equals(rawSize)) ? null : Long.valueOf(rawSize);

            return RequestLog.builder()
                    .ip(ip)
                    .ip2(ip2)
                    .empty(isEmpty)
                    .name(parsedName)
                    .date(parsedDate)
                    .method(method)
                    .path(path)
                    .params(params)
                    .version(fullVersion)
                    .response(response)
                    .size(parsedSize)
                    .build();
        }
    }
}