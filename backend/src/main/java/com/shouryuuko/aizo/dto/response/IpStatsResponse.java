package com.shouryuuko.aizo.dto.response;

public record IpStatsResponse(
        String ip,
        Long count
) {}