package com.shouryuuko.aizo.repository;

import com.shouryuuko.aizo.dto.response.IpStatsResponse;

import java.time.LocalDateTime;
import java.util.List;

public interface ResponseRepositoryCustom {
    List<IpStatsResponse> findTopIps(LocalDateTime startDate, LocalDateTime endDate, int limit);
}