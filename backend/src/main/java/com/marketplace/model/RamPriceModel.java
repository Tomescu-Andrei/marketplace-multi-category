package com.marketplace.model;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/** Evaluator for the fixed, five-feature, log-price XGBoost RAM export. */
record RamPriceModel(int columns, float base, Tree[] trees, Map<String, Numeric> numeric,
                     Map<String, Map<String, Integer>> categorical, float[] reference, double factor) {
    static final String VERSION = "ram-xgb-v1";
    private static final String[] FEATURES = {"brand", "ddr_type", "speed_mts", "modules", "module_gb"};
    private static final int ALL = (1 << FEATURES.length) - 1;
    private static final int[] COALITIONS_PER_SIZE = {1, 4, 6, 4, 1};

    record Numeric(int index, double min, double max, double mean, double scale) {}
    record Tree(int[] left, int[] right, int[] feature, float[] values) {
        float predict(float[] x) {
            int node = 0;
            while (left[node] >= 0) {
                node = x[feature[node]] < values[node] ? left[node] : right[node];
            }
            return values[node];
        }
    }

    private float[] encode(Map<String, JsonNode> attributes) {
        var x = new float[columns];
        for (var entry : numeric.entrySet()) {
            var value = attributes.get(entry.getKey());
            if (value == null || !value.isNumber()) return null;
            var p = entry.getValue();
            double v = value.doubleValue();
            if (!Double.isFinite(v) || v < p.min || v > p.max) return null;
            x[p.index] = (float) ((Math.log(v) - p.mean) / p.scale);
        }
        for (var entry : categorical.entrySet()) {
            var value = attributes.get(entry.getKey());
            if (value == null || !value.isTextual()) return null;
            var column = entry.getValue().get(value.asText().strip().toLowerCase(Locale.ROOT));
            if (column != null) x[column] = 1;
            else if (!entry.getKey().equals("brand")) return null;
        }
        return x;
    }

    private double margin(float[] x) {
        float sum = base; // Match XGBoost's single-precision accumulation.
        for (var tree : trees) sum += tree.predict(x);
        return sum;
    }

    OptionalDouble predict(Map<String, JsonNode> attributes) {
        var x = encode(attributes);
        return x == null ? OptionalDouble.empty() : OptionalDouble.of(Math.exp(margin(x)));
    }

    // Exact Shapley values in log space against one fixed training vector.
    // Change all one-hot columns of an attribute together in every coalition.
    Optional<PcPartModels.Prediction> explain(Map<String, JsonNode> attributes) {
        var x = encode(attributes);
        if (x == null) return Optional.empty();
        var margins = new double[ALL + 1];
        for (int mask = 0; mask <= ALL; mask++) {
            var mixed = reference.clone();
            for (int i = 0; i < FEATURES.length; i++) {
                if ((mask & (1 << i)) == 0) continue;
                var name = FEATURES[i];
                var field = numeric.get(name);
                if (field != null) mixed[field.index] = x[field.index];
                else for (int index : categorical.get(name).values()) mixed[index] = x[index];
            }
            margins[mask] = margin(mixed);
        }
        var multipliers = new HashMap<String, Double>();
        for (int i = 0; i < FEATURES.length; i++) {
            int bit = 1 << i;
            double effect = 0;
            for (int mask = 0; mask < ALL; mask++) {
                if ((mask & bit) == 0) {
                    effect += (margins[mask | bit] - margins[mask])
                            / (FEATURES.length * COALITIONS_PER_SIZE[Integer.bitCount(mask)]);
                }
            }
            multipliers.put(FEATURES[i], Math.exp(effect));
        }
        return Optional.of(new PcPartModels.Prediction(Math.exp(margins[ALL]), Math.exp(margins[0]),
                Map.copyOf(multipliers)));
    }
}
