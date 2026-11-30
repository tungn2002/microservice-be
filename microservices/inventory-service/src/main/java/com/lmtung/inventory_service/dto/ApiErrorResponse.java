package com.lmtung.inventory_service.dto;

import java.time.Instant;
import java.util.Map;

public record ApiErrorResponse(
        int status,
        String message,
        Map<String, String> errors,
        Instant timestamp
) {
}
