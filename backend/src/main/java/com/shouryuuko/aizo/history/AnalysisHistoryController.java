package com.shouryuuko.aizo.history;

import com.shouryuuko.aizo.analysis.LogReport;
import com.shouryuuko.aizo.analysis.LogAnalysisLimitException;
import com.shouryuuko.aizo.analysis.PathTraffic;
import com.shouryuuko.aizo.dto.response.TopIpsResponse;
import com.shouryuuko.aizo.history.AnalysisHistory.Filters;
import com.shouryuuko.aizo.security.CurrentUserProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/analyses")
public class AnalysisHistoryController {
    private final AnalysisHistory history;
    private final CurrentUserProvider currentUser;

    public AnalysisHistoryController(AnalysisHistory history, CurrentUserProvider currentUser) {
        this.history = history;
        this.currentUser = currentUser;
    }

    @ExceptionHandler(LogAnalysisLimitException.class)
    public ProblemDetail analysisLimit(LogAnalysisLimitException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, exception.getMessage());
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ImportSummary upload(@RequestPart("file") MultipartFile file) throws IOException {
        try (var input = file.getInputStream()) {
            return history.save(currentUser.getCurrentKeycloakId(), file.getOriginalFilename(), file.getSize(), input);
        }
    }

    @GetMapping
    public List<ImportSummary> list() throws IOException {
        return history.list(currentUser.getCurrentKeycloakId());
    }

    @GetMapping("/{id}")
    public LogReport report(@PathVariable UUID id) throws IOException {
        return history.report(currentUser.getCurrentKeycloakId(), id);
    }

    @GetMapping("/{id}/paths")
    public PathTraffic paths(@PathVariable UUID id, @RequestParam(required = false) Long from,
                             @RequestParam(required = false) Long to, @RequestParam(defaultValue = "true") boolean directory,
                             @RequestParam(required = false) String prefix, @RequestParam(required = false) String method,
                             @RequestParam(required = false) Integer statusClass, @RequestParam(defaultValue = "15") int limit)
            throws IOException {
        validateLength(prefix, 2048);
        validatePage(0, limit, 100);
        return history.paths(currentUser.getCurrentKeycloakId(), id, new Filters(from, to, method, statusClass),
                directory, prefix, limit);
    }

    @GetMapping("/{id}/top-ips")
    public TopIpsResponse topIps(@PathVariable UUID id, @RequestParam(required = false) Long from,
                                 @RequestParam(required = false) Long to,
                                 @RequestParam(required = false) String countryCode,
                                 @RequestParam(defaultValue = "5") int limit) throws IOException {
        validatePage(0, limit, 100);
        return history.topIps(currentUser.getCurrentKeycloakId(), id, new Filters(from, to, null, null), limit,
                normalizeCountryCode(countryCode));
    }

    @GetMapping("/{id}/requests")
    public AnalysisHistory.RequestPage requests(@PathVariable UUID id, @RequestParam(required = false) Long from,
                                                @RequestParam(required = false) Long to, @RequestParam(required = false) String method,
                                                @RequestParam(required = false) Integer statusClass, @RequestParam(required = false) String q,
                                                @RequestParam(defaultValue = "0") long offset, @RequestParam(defaultValue = "50") int limit)
            throws IOException {
        validateLength(q, 256);
        validatePage(offset, limit, 200);
        return history.requests(currentUser.getCurrentKeycloakId(), id, new Filters(from, to, method, statusClass), q,
                offset, limit);
    }

    private static void validateLength(String value, int maximum) {
        if (value != null && value.length() > maximum) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Значение фильтра слишком длинное");
        }
    }

    private static void validatePage(long offset, int limit, int maximum) {
        if (offset < 0 || limit < 1 || limit > maximum) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Недопустимый размер или номер страницы");
        }
    }

    private static String normalizeCountryCode(String value) {
        if (value == null || value.isBlank()) return null;
        String code = value.strip().toUpperCase(Locale.ROOT);
        if (!Arrays.asList(Locale.getISOCountries()).contains(code)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Укажите допустимый код страны");
        }
        return code;
    }
}
