package com.shouryuuko.aizo.controllers;

import com.shouryuuko.aizo.dto.response.IpStatsResponse;
import com.shouryuuko.aizo.services.ResponseService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/logs")
@RequiredArgsConstructor
public class ResponseController {

    private final ResponseService responseService;

    @PostMapping("/parse")
    public ResponseEntity<String> parseAndSaveLogs() {
        try {
            responseService.writeLogs();
            return ResponseEntity.ok("Логи успешно обработаны и сохранены в базу данных");
        } catch (IOException e) {
            return ResponseEntity.internalServerError()
                    .body("Ошибка при обработке лог-файла: " + e.getMessage());
        }
    }

    @GetMapping("/top-ips")
    public ResponseEntity<List<IpStatsResponse>> getTopIps(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate,

            @RequestParam(defaultValue = "5") Integer limit
    ) {
        return ResponseEntity.ok(responseService.getTopIps(startDate, endDate, limit));
    }
}