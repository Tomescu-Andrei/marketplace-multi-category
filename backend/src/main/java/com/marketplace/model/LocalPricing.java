package com.marketplace.model;

import com.marketplace.model.ListingSimilarity.Item;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

public final class LocalPricing {
    private LocalPricing() {}
    public static final String VERSION = "local-knn-v1";
    public record Sale(Item item, BigDecimal amount, long seller, OffsetDateTime soldAt) {}
    public record Result(int sellers, BigDecimal amount) {}
    private record Neighbor(Sale sale, double weight) {}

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
            double weight = match.score() * match.score()
                    * Math.pow(0.5, ChronoUnit.DAYS.between(sale.soldAt(), now) / 180.0);
            for (var field : target.attributes().entrySet()) {
                if (field.getKey().endsWith("_condition") &&
                        !Objects.equals(field.getValue(), sale.item().attributes().get(field.getKey()))) weight *= 0.55;
            }
            weight *= proximity(target, sale.item(), "age_months", 12);
            weight *= proximity(target, sale.item(), "year", 2);
            if (weight <= 0) continue;
            nearest.merge(sale.seller(), new Neighbor(sale, weight),
                    (a, b) -> a.weight() > b.weight() || (a.weight() == b.weight()
                            && a.sale().item().id() > b.sale().item().id()) ? a : b);
        }
        var neighbors = nearest.values().stream()
                .sorted(Comparator.comparingDouble(Neighbor::weight).reversed().thenComparingLong(n -> n.sale().item().id()))
                .limit(12).toList();
        if (neighbors.size() < 3) return new Result(neighbors.size(), null);
        var prices = neighbors.stream().map(n -> n.sale().amount().doubleValue()).sorted().toList();
        int n = prices.size();
        double median = (prices.get((n - 1) / 2) + prices.get(n / 2)) / 2;
        double total = 0, logSum = 0;
        for (var neighbor : neighbors) {
            double price = Math.clamp(neighbor.sale().amount().doubleValue(), median / 2, median * 2);
            logSum += neighbor.weight() * Math.log(price);
            total += neighbor.weight();
        }
        return new Result(n, BigDecimal.valueOf(Math.exp(logSum / total)).setScale(2, RoundingMode.HALF_UP));
    }

    private static double proximity(Item target, Item candidate, String key, double halfLife) {
        var a = target.attributes().get(key);
        var b = candidate.attributes().get(key);
        if (a == null || !a.isNumber()) return 1;
        if (b == null || !b.isNumber()) return 0.7;
        return Math.pow(0.5, Math.min(20, Math.abs(a.doubleValue() - b.doubleValue()) / halfLife));
    }

    private static boolean compatible(Item target, Item candidate) {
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
