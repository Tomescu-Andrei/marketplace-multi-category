package com.marketplace.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

public record AiReport(List<Experiment> experiments, List<Segment> segments, List<Outcome> recent) {
    public record Experiment(String slug, String version, String algorithm, String unit, int rows, double mae,
                             double rmse, double r2, double medianMae, Double p95Micros, boolean active,
                             String trainedOn, Map<String, Double> importance) {}

    public record Segment(String category, String type, String currency, String version, int listings, int estimates,
                          BigDecimal p95Micros, long sold, long predicted, BigDecimal mae, BigDecimal rmse, BigDecimal r2) {}

    public record Outcome(String category, String type, String currency, String version, OffsetDateTime soldAt,
                          BigDecimal prediction, BigDecimal actual) {}
}
