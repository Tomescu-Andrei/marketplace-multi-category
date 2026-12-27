package com.marketplace.model;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.regex.Pattern;

@Component
public class PcPartModels {
    public static final String VERSION = "pc-parts-v1";
    private static final Map<String, String> EXTENSIONS = Map.of(
            "processors", "processors-text-v1", "ssds", "ssds-text-v1", "hdds", "hdds-v1");
    private static final Pattern WORD = Pattern.compile("(?U)\\b\\w\\w+\\b");

    private record Numeric(double min, double max, double mean, double scale, double weight) {}
    private record Pair(String left, String right, Map<String, List<String>> allowed) {
        boolean supports(Map<String, JsonNode> attributes) {
            return allowed.getOrDefault(label(attributes.get(left)), List.of()).contains(label(attributes.get(right)));
        }
    }
    private record Model(double intercept, Map<String, Numeric> numeric,
                         Map<String, Map<String, Double>> categorical, Pair pair, Map<String, Double> tokens) {}
    private record Extension(Model model, double factor) {}

    private final Map<String, Model> models;
    private final Map<String, Double> factors;
    private final RamPriceModel ram;
    private final Map<String, Map<String, List<String>>> suggestions = new HashMap<>();

    @Autowired
    public PcPartModels(ObjectMapper mapper) throws IOException {
        this(mapper, false);
    }

    /** Reproduces the original six-category experiment in research/BenchmarkPcParts.java. */
    public static PcPartModels ridgeBaseline(ObjectMapper mapper) throws IOException {
        return new PcPartModels(mapper, true);
    }

    private PcPartModels(ObjectMapper mapper, boolean baseline) throws IOException {
        try (var input = new ClassPathResource("valuation/" + VERSION + ".json").getInputStream()) {
            models = mapper.readValue(input, new TypeReference<>() {});
        }
        try (var input = new ClassPathResource("valuation/" + VERSION + "-intervals.json").getInputStream()) {
            factors = mapper.readValue(input, new TypeReference<>() {});
        }
        if (!models.keySet().equals(factors.keySet())) throw new IOException("Incomplete PC price intervals");
        ram = baseline ? null : load(mapper, RamPriceModel.VERSION, RamPriceModel.class);
        if (!baseline) {
            for (var entry : EXTENSIONS.entrySet()) {
                var extension = load(mapper, entry.getValue(), Extension.class);
                models.put(entry.getKey(), extension.model);
                factors.put(entry.getKey(), extension.factor);
            }
            factors.put("ram", ram.factor());
        }
        models.forEach((slug, model) -> {
            var fields = new HashMap<String, List<String>>();
            model.categorical.forEach((code, weights) -> fields.put(code, weights.keySet().stream()
                    .map(label -> label.toUpperCase(Locale.ROOT)).sorted().toList()));
            suggestions.put(slug, Map.copyOf(fields));
        });
    }

    private static <T> T load(ObjectMapper mapper, String version, Class<T> type) throws IOException {
        try (var input = new ClassPathResource("valuation/" + version + ".json").getInputStream()) {
            return mapper.readValue(input, type);
        }
    }

    public String version(String slug) {
        if (ram == null) return VERSION;
        return "ram".equals(slug) ? RamPriceModel.VERSION : EXTENSIONS.getOrDefault(slug, VERSION);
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
        if (ram != null && "ram".equals(slug)) return ram.predict(attributes);
        return evaluate(slug, attributes, null);
    }

    public record Prediction(double usd, double baseUsd, Map<String, Double> multipliers) {}

    public Optional<Prediction> explain(String slug, Map<String, JsonNode> attributes) {
        if (ram != null && "ram".equals(slug)) return ram.explain(attributes);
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
        if (model.tokens != null) {
            var name = attributes.get("part_model");
            if (name == null || !name.isTextual() || name.asText().isBlank()) return OptionalDouble.empty();
            double contribution = modelEffect(model.tokens, label(name));
            logPrice += contribution;
            if (multipliers != null) multipliers.put("part_model", Math.exp(contribution));
        }
        return OptionalDouble.of(Math.exp(logPrice));
    }

    // Mirror CountVectorizer's binary unigrams and adjacent bigrams on model names.
    private static double modelEffect(Map<String, Double> weights, String name) {
        var terms = new HashSet<String>();
        var matcher = WORD.matcher(name);
        String previous = null;
        while (matcher.find()) {
            String word = matcher.group();
            terms.add(word);
            if (previous != null) terms.add(previous + " " + word);
            previous = word;
        }
        return terms.stream().mapToDouble(term -> weights.getOrDefault(term, 0.0)).sum();
    }
}
