package com.marketplace;

import com.fasterxml.jackson.databind.node.IntNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.marketplace.model.ListingSimilarity.Item;
import com.marketplace.model.LocalPricing;
import com.marketplace.model.LocalPricing.Sale;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LocalPricingTests {
    private final OffsetDateTime now = OffsetDateTime.parse("2026-12-01T10:00:00Z");
    private Item item(long id, String model, int age) {
        return new Item(id, "Monitor", Map.of("part_model", TextNode.valueOf(model), "age_months", IntNode.valueOf(age)));
    }

    private Sale sale(long id, int age, int amount) {
        return new Sale(item(id, "A", age), BigDecimal.valueOf(amount), id, now.minusDays(1));
    }

    @Test
    void excludesFutureSalesAndMismatchedModelIdentifiers() {
        var sales = List.of(sale(1, 0, 100), sale(2, 0, 100),
                new Sale(item(3, "B", 0), BigDecimal.TEN, 3, now.minusDays(1)),
                new Sale(item(4, "A", 0), BigDecimal.TEN, 4, now.plusDays(1)));
        var result = LocalPricing.predict(item(0, "A", 0), sales, now);
        assertThat(result.sellers()).isEqualTo(2);
        assertThat(result.amount()).isNull();
    }

    @Test
    void emphasizesComparableAgeAndBoundsOutliers() {
        var sales = List.of(sale(1, 0, 100), sale(2, 0, 100), sale(3, 24, 100000));
        var newer = LocalPricing.predict(item(0, "A", 0), sales, now);
        var older = LocalPricing.predict(item(0, "A", 24), sales, now);
        assertThat(newer.amount()).isBetween(BigDecimal.valueOf(100), BigDecimal.valueOf(110));
        assertThat(older.amount()).isGreaterThan(newer.amount()).isLessThan(BigDecimal.valueOf(200));
    }
}
