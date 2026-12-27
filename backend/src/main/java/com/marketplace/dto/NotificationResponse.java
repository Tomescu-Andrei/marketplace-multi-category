package com.marketplace.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record NotificationResponse(long id, String type, long listingId, String title,
                                   BigDecimal amount, String currency, OffsetDateTime createdAt,
                                   OffsetDateTime readAt) {}
