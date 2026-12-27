package com.marketplace.model;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

@Component
public class PcPartModels {
    public static final String VERSION = "pc-parts-v1";

    private record Numeric(double min, double max, double mean, double scale, double weight) {}
    private record Pair(String left, String right, Map<String, List<String>> allowed) {
        boolean supports(Map<String, JsonNode> attributes) {
            return allowed.getOrDefault(label(attributes.get(left)), List.of()).contains(label(attributes.get(right)));
        }
    }
    private record Model(double intercept, Map<String, Numeric> numeric,
                         Map<String, Map<String, Double>> categorical, Pair pair) {}

    private final Map<String, Model> models;
    private final Map<String, Double> factors;
    private final Map<String, Map<String, List<String>>> suggestions = new HashMap<>();

    public PcPartModels(ObjectMapper mapper) throws IOException {
        try (var input = new ClassPathResource("valuation/" + VERSION + ".json").getInputStream()) {
            models = mapper.readValue(input, new TypeReference<>() {});
        }
        try (var input = new ClassPathResource("valuation/" + VERSION + "-intervals.json").getInputStream()) {
            factors = mapper.readValue(input, new TypeReference<>() {});
        }
        if (!models.keySet().equals(factors.keySet())) throw new IOException("Incomplete PC price intervals");
        models.forEach((slug, model) -> {
            var fields = new HashMap<String, List<String>>();
            model.categorical.forEach((code, weights) -> fields.put(code, weights.keySet().stream()
                    .map(label -> label.toUpperCase(Locale.ROOT)).sorted().toList()));
            suggestions.put(slug, Map.copyOf(fields));
        });
    }

    public Map<String, List<String>> suggestions(String slug) {
        return suggestions.getOrDefault(slug, Map.of());
    }

    public boolean supports(String slug) {
        return models.containsKey(slug);
    }

    public double intervalFactor(String slug) {
        return factors.get(slug);
    }

    private static String label(JsonNode value) {
        return value.textValue().strip().toLowerCase(Locale.ROOT);
    }

    public OptionalDouble catalogUsd(String slug, Map<String, JsonNode> attributes) {
        return evaluate(slug, attributes, null);
    }

    public record Prediction(double usd, double baseUsd, Map<String, Double> multipliers) {}

    public Optional<Prediction> explain(String slug, Map<String, JsonNode> attributes) {
        var multipliers = new HashMap<String, Double>();
        var price = evaluate(slug, attributes, multipliers);
        if (price.isEmpty()) return Optional.empty();
        return Optional.of(new Prediction(price.getAsDouble(), Math.exp(models.get(slug).intercept),
                Map.copyOf(multipliers)));
    }

    private OptionalDouble evaluate(String slug, Map<String, JsonNode> attributes, Map<String, Double> multipliers) {
        var model = models.get(slug);
        if (model == null) return OptionalDouble.empty();
        double logPrice = model.intercept;
        for (var entry : model.numeric.entrySet()) {
            var value = attributes.get(entry.getKey());
            if (value == null || !value.isNumber()) return OptionalDouble.empty();
            double x = value.doubleValue();
            var p = entry.getValue();
            if (!Double.isFinite(x) || x < p.min || x > p.max) return OptionalDouble.empty();
            double contribution = (Math.log(x) - p.mean) / p.scale * p.weight;
            logPrice += contribution;
            if (multipliers != null) multipliers.put(entry.getKey(), Math.exp(contribution));
        }
        for (var entry : model.categorical.entrySet()) {
            var value = attributes.get(entry.getKey());
            if (value == null || !value.isTextual()) return OptionalDouble.empty();
            var weight = entry.getValue().get(label(value));
            // An unseen brand has no brand adjustment. Other unknown specs are unsupported.
            if (weight == null && !entry.getKey().equals("brand")) return OptionalDouble.empty();
            if (weight != null) {
                logPrice += weight;
                if (multipliers != null) multipliers.put(entry.getKey(), Math.exp(weight));
            }
        }
        if (model.pair != null && !model.pair.supports(attributes)) return OptionalDouble.empty();
        return OptionalDouble.of(Math.exp(logPrice));
    }
}
