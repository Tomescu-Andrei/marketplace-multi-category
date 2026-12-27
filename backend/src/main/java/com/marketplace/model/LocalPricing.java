package com.marketplace.model;

import com.marketplace.model.ListingSimilarity.Item;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

public final class LocalPricing {
    private LocalPricing() {}
    public static final String VERSION = "local-knn-v2";
    public static final String ASKING_VERSION = "asking-knn-v2";
    public static final String CALIBRATED_VERSION = "pc-ron-ratio-v1";
    private static final Set<String> BROAD_FIELDS = Set.of("brand", "author", "book_genre", "platform", "genre", "format");
    public record Sale(Item item, BigDecimal amount, long seller, OffsetDateTime soldAt) {}
    public record Result(int sellers, BigDecimal amount, BigDecimal lower, BigDecimal upper, List<String> matches) {}
    private record Neighbor(Sale sale, double weight, List<String> matches) {}

    // Distance-weighted regression in log price. Keep at most one observation per seller.
    public static Result predict(Item target, List<Sale> sales, OffsetDateTime now) {
        Map<Long, Sale> byId = new HashMap<>();
        for (Sale sale : sales) {
            if (sale.soldAt().isAfter(now) || !compatible(target, sale.item())) continue;
            byId.put(sale.item().id(), sale);
        }
        var items = byId.values().stream().map(Sale::item).toList();
        var nearest = new HashMap<Long, Neighbor>();
        for (var match : ListingSimilarity.rank(target, items, items.size())) {
            if (match.score() < 0.45) continue;
            Sale sale = byId.get(match.id());
            // Legacy electronics may share only a brand. Require some product-level evidence.
            if (match.attributes().stream().allMatch(BROAD_FIELDS::contains)
                    && !ListingSimilarity.sharesTitleWord(target, sale.item())) continue;
            double weight = match.score() * match.score()
                    * Math.pow(0.5, ChronoUnit.DAYS.between(sale.soldAt(), now) / 180.0);
            for (var field : target.attributes().entrySet()) {
                if (field.getKey().endsWith("_condition") &&
                        !Objects.equals(field.getValue(), sale.item().attributes().get(field.getKey()))) weight *= 0.55;
            }
            weight *= proximity(target, sale.item(), "age_months", 12);
            weight *= proximity(target, sale.item(), "year", 2);
            weight *= proximity(target, sale.item(), "battery_health", 10);
            weight *= proximity(target, sale.item(), "warranty_months", 12);
            if (!target.attributes().containsKey("age_months")) weight *= proximity(target, sale.item(), "days_used", 365);
            if (weight <= 0) continue;
            nearest.merge(sale.seller(), new Neighbor(sale, weight, match.attributes()),
                    (a, b) -> a.weight() > b.weight() || (a.weight() == b.weight()
                            && a.sale().item().id() > b.sale().item().id()) ? a : b);
        }
        var neighbors = nearest.values().stream()
                .sorted(Comparator.comparingDouble(Neighbor::weight).reversed().thenComparingLong(n -> n.sale().item().id()))
                .limit(12).toList();
        if (neighbors.size() < 3) return new Result(neighbors.size(), null, null, null, List.of());
        return summarize(neighbors);
    }

    // Scale each compatible sale by the ratio of two predictions from the SAME catalog model.
    // Catalog units cancel out. No exchange rate or arbitrary depreciation curve is used.
    public static Optional<Result> calibrateRon(Item target, List<Sale> sales, OffsetDateTime now,
            java.util.function.Function<Item, OptionalDouble> reference) {
        var targetPrice = reference.apply(target);
        var condition = target.attributes().get("part_condition");
        if (targetPrice.isEmpty() || condition == null) return Optional.empty();
        var best = new LinkedHashMap<Long, Neighbor>();
        for (var sale : sales) {
            if (sale.soldAt().isAfter(now) || sale.soldAt().isBefore(now.minusDays(180))
                    || !condition.equals(sale.item().attributes().get("part_condition"))) continue;
            double age = proximity(target, sale.item(), "age_months", 12);
            if (age < 0.5) continue;
            var price = reference.apply(sale.item());
            if (price.isEmpty()) continue;
            double ratio = targetPrice.getAsDouble() / price.getAsDouble();
            if (!(ratio >= 0.67 && ratio <= 1.5)) continue;
            var amount = sale.amount().multiply(BigDecimal.valueOf(ratio));
            if (amount.compareTo(new BigDecimal("999999999999.99")) > 0) continue;
            var adjusted = new Sale(sale.item(), amount, sale.seller(), sale.soldAt());
            double weight = age * Math.min(ratio, 1 / ratio)
                    * Math.pow(0.5, ChronoUnit.DAYS.between(sale.soldAt(), now) / 90.0);
            best.merge(sale.seller(), new Neighbor(adjusted, weight, List.of("part_condition")),
                    (a, b) -> a.weight() >= b.weight() ? a : b);
        }
        if (best.size() < 5) return Optional.empty();
        var result = summarize(best.values().stream().sorted(Comparator.comparingDouble(Neighbor::weight).reversed())
                .limit(12).toList());
        // Avoid transferring a highly inconsistent relationship to another configuration.
        return result.upper().doubleValue() > 1.6 * result.lower().doubleValue() ? Optional.empty() : Optional.of(result);
    }

    private static Result summarize(List<Neighbor> neighbors) {
        var prices = neighbors.stream().map(n -> n.sale().amount().doubleValue()).sorted().toList();
        int n = prices.size();
        double median = (prices.get((n - 1) / 2) + prices.get(n / 2)) / 2;
        double total = 0, logSum = 0;
        for (var neighbor : neighbors) {
            double price = Math.clamp(neighbor.sale().amount().doubleValue(), median / 2, median * 2);
            logSum += neighbor.weight() * Math.log(price);
            total += neighbor.weight();
        }
        var matches = neighbors.stream().flatMap(neighbor -> neighbor.matches().stream().distinct())
                .collect(java.util.stream.Collectors.groupingBy(code -> code, java.util.stream.Collectors.counting()));
        var common = matches.keySet().stream().filter(code -> matches.get(code) * 2 > n)
                .sorted(Comparator.<String, Long>comparing(matches::get).reversed().thenComparing(String::compareTo))
                .limit(6).toList();
        return new Result(n, BigDecimal.valueOf(Math.exp(logSum / total)).setScale(2, RoundingMode.HALF_UP),
                quartile(prices, 0.25), quartile(prices, 0.75), common);
    }

    private static BigDecimal quartile(List<Double> prices, double p) {
        double position = p * (prices.size() - 1);
        double low = prices.get((int) position);
        return BigDecimal.valueOf(low + (prices.get((int) Math.ceil(position)) - low) * (position % 1))
                .setScale(2, RoundingMode.HALF_UP);
    }

    private static double proximity(Item target, Item candidate, String key, double halfLife) {
        var a = target.attributes().get(key);
        var b = candidate.attributes().get(key);
        if (a == null || !a.isNumber()) return 1;
        if (b == null || !b.isNumber()) return 0.7;
        return Math.pow(0.5, Math.min(20, Math.abs(a.doubleValue() - b.doubleValue()) / halfLife));
    }

    private static boolean compatible(Item target, Item candidate) {
        for (String code : List.of("storage_gb", "ram_gb", "ddr_type", "module_gb", "modules", "capacity_gb",
                "cpu", "gpu", "platform", "product_type", "rpm")) {
            var a = target.attributes().get(code);
            var b = candidate.attributes().get(code);
            if (a == null) continue;
            if (b == null || (a.isNumber() ? a.decimalValue().compareTo(b.decimalValue()) != 0
                    : !a.asText().equalsIgnoreCase(b.asText()))) return false;
        }
        for (var field : target.attributes().entrySet()) {
            if (!field.getKey().endsWith("_condition")) continue;
            var other = candidate.attributes().get(field.getKey());
            if ("Defectă".equals(field.getValue().asText()) != (other != null && "Defectă".equals(other.asText()))) return false;
        }
        for (var code : ListingSimilarity.IDENTIFIERS) {
            var value = target.attributes().get(code);
            if (value != null && value.isTextual()) {
                var other = candidate.attributes().get(code);
                if (other == null || !value.asText().equalsIgnoreCase(other.asText())) return false;
            }
        }
        var brand = target.attributes().get("brand");
        var other = candidate.attributes().get("brand");
        return brand == null || !brand.isTextual() || (other != null && brand.asText().equalsIgnoreCase(other.asText()));
    }
}
