package com.marketplace.model;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Content-based retrieval with binary term frequency, smoothed IDF and cosine similarity. */
public final class ListingSimilarity {
    private ListingSimilarity() {}

    public record Item(long id, String title, Map<String, JsonNode> attributes) {}
    public record Match(long id, double score, List<String> attributes) {}
    public static final List<String> IDENTIFIERS = List.of("isbn", "part_model", "gpu_model", "console_model", "model");
    private static final Set<String> IGNORED = Set.of("age_months", "controller_count", "page_count", "year",
            "publication_year", "language", "publisher", "days_used", "warranty_months", "battery_health");
    private static final Set<String> STOP_WORDS = Set.of("cu", "de", "la", "in", "în", "si", "și", "pe",
            "din", "pentru", "vand", "vând", "nou", "nouă", "stare", "bună", "buna");

    public static List<Match> rank(Item source, List<Item> candidates, int limit) {
        var query = features(source);
        var documents = candidates.stream().map(ListingSimilarity::features).toList();
        var frequencies = new HashMap<String, Integer>();
        for (var doc : documents) doc.keySet().forEach(token -> frequencies.merge(token, 1, Integer::sum));
        double queryNorm = weight(query, frequencies, documents.size());
        if (queryNorm == 0) return List.of();

        var matches = new ArrayList<Match>();
        for (int i = 0; i < documents.size(); i++) {
            var doc = documents.get(i);
            double norm = weight(doc, frequencies, documents.size());
            if (norm == 0) continue;
            double dot = 0;
            var attributes = new ArrayList<String>();
            for (var feature : query.entrySet()) {
                String token = feature.getKey();
                if (!doc.containsKey(token)) continue;
                dot += feature.getValue() * doc.get(token);
                if (token.startsWith("@")) attributes.add(token.substring(1, token.indexOf('=')));
            }
            if (dot > 0) {
                attributes.sort(Comparator.comparingInt(ListingSimilarity::importance).reversed().thenComparing(String::compareTo));
                matches.add(new Match(candidates.get(i).id(), dot / (norm * queryNorm), attributes));
            }
        }
        // Stable ordering retains the repository's most-recent-first order for ties.
        return matches.stream().sorted(Comparator.comparingDouble(Match::score).reversed()).limit(limit).toList();
    }

    private static double weight(Map<String, Double> vector, Map<String, Integer> frequencies, int size) {
        vector.replaceAll((term, base) -> base * (1 + Math.log((size + 1.0) / (frequencies.getOrDefault(term, 0) + 1))));
        return Math.sqrt(vector.values().stream().mapToDouble(v -> v * v).sum());
    }

    private static int importance(String code) {
        if (IDENTIFIERS.contains(code)) return 5;
        if ("author".equals(code)) return 3;
        return 2;
    }

    private static java.util.stream.Stream<String> titleWords(Item item) {
        return java.util.Arrays.stream(item.title().toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
                .filter(token -> token.length() > 1 && !STOP_WORDS.contains(token));
    }

    static boolean sharesTitleWord(Item target, Item candidate) {
        var brand = target.attributes().get("brand");
        var words = titleWords(target).filter(word -> brand == null || !brand.asText().equalsIgnoreCase(word)).toList();
        return titleWords(candidate).anyMatch(words::contains);
    }

    private static Map<String, Double> features(Item item) {
        Map<String, Double> vector = new HashMap<>();
        titleWords(item).forEach(token -> vector.put(token, 1.0));
        item.attributes().forEach((code, value) -> {
            if (value == null || value.isNull() || value.isBoolean() || code.endsWith("_condition") || IGNORED.contains(code)) return;
            String normalized = value.isNumber() ? value.decimalValue().stripTrailingZeros().toString()
                    : value.asText().strip().toLowerCase(Locale.ROOT);
            if (!normalized.isEmpty()) vector.put("@" + code + "=" + normalized, (double) importance(code));
        });
        return vector;
    }
}
