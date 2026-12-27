package com.marketplace.dto;

import java.math.BigDecimal;
import java.util.List;

public record PcPartValuationResponse(String modelVersion, BigDecimal catalogUsd,
                                      BigDecimal localMedian, String currency, int comparableCount,
                                      BigDecimal localLow, BigDecimal localHigh,
                                      BigDecimal catalogRon, BigDecimal catalogLowRon, BigDecimal catalogHighRon,
                                      String exchangeRateDate, Comparison otherCondition, Comparison older,
                                      Double baseUsd, List<PriceFactor> factors) {
    public record PriceFactor(String code, String label, String value, double multiplier) {}
    public record Comparison(String condition, Integer ageMonths, int comparableCount, BigDecimal median) {}
}
