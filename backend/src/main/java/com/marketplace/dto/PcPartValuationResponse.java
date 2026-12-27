package com.marketplace.dto;

import java.math.BigDecimal;

public record PcPartValuationResponse(String modelVersion, BigDecimal catalogUsd,
                                      BigDecimal localMedian, String currency, int comparableCount,
                                      BigDecimal localLow, BigDecimal localHigh,
                                      BigDecimal catalogRon, BigDecimal catalogLowRon, BigDecimal catalogHighRon,
                                      String exchangeRateDate, Comparison otherCondition, Comparison older) {
    public record Comparison(String condition, Integer ageMonths, int comparableCount, BigDecimal median) {}
}
