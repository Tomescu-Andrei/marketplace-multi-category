import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketplace.model.PcPartModels;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;

/** Research-only evaluator for the dense, single-output exports from study_pc_inference.py. */
public class BenchmarkPcParts {
    private static final int WARMUP = 10_000;
    private static final int SAMPLES = 30_000;

    private record Numeric(int index, double min, double max, double mean, double scale) {}

    private record Tree(int[] left, int[] right, int[] feature, float[] values) {
        float predict(float[] x) {
            int node = 0;
            while (left[node] >= 0) {
                node = x[feature[node]] < values[node] ? left[node] : right[node];
            }
            return values[node];
        }
    }

    private interface Predictor {
        OptionalDouble predict(Map<String, JsonNode> attrs);
    }

    private record Forest(int columns, float base, Tree[] trees, Map<String, Numeric> numeric,
                          Map<String, Map<String, Integer>> categorical) implements Predictor {
        public OptionalDouble predict(Map<String, JsonNode> attrs) {
            float[] x = new float[columns];
            for (var entry : numeric.entrySet()) {
                var value = attrs.get(entry.getKey());
                if (value == null || !value.isNumber()) return OptionalDouble.empty();
                double v = value.doubleValue();
                Numeric p = entry.getValue();
                if (!Double.isFinite(v) || v < p.min || v > p.max) return OptionalDouble.empty();
                x[p.index] = (float) ((Math.log(v) - p.mean) / p.scale);
            }
            for (var entry : categorical.entrySet()) {
                var value = attrs.get(entry.getKey());
                if (value == null || !value.isTextual()) return OptionalDouble.empty();
                Integer index = entry.getValue().get(value.asText().strip().toLowerCase(Locale.ROOT));
                if (index != null) x[index] = 1;
                else if (!entry.getKey().equals("brand")) return OptionalDouble.empty();
            }
            // XGBoost accumulates each tree's leaf in single precision.
            float margin = base;
            for (var tree : trees) margin += tree.predict(x);
            return OptionalDouble.of(Math.exp(margin));
        }
    }

    private record Case(Map<String, JsonNode> attributes, Double Ridge, Double XGBoost, Double expected) {}

    public static void main(String[] args) throws Exception {
        Path directory = Path.of(args[0]);
        String slug = args[1];
        boolean ridge = args[2].equals("Ridge");
        boolean active = args[2].equals("Active");
        ObjectMapper mapper = new ObjectMapper();
        var cases = mapper.readValue(directory.resolve(slug + (active ? "-parity.json" : "-cases.json")).toFile(), Case[].class);

        long start = System.nanoTime();
        Predictor predictor;
        PcPartModels models = null;
        if (ridge || active) {
            var deployed = active ? new PcPartModels(mapper) : PcPartModels.ridgeBaseline(mapper);
            models = deployed;
            predictor = attrs -> deployed.catalogUsd(slug, attrs);
        } else {
            predictor = mapper.readValue(directory.resolve(slug + "-trees.json").toFile(), Forest.class);
        }
        long loaded = System.nanoTime();
        double first = predictor.predict(cases[0].attributes).orElseThrow();
        long firstEnd = System.nanoTime();

        var scored = new ArrayList<Map<String, JsonNode>>();
        double maxDelta = 0;
        for (Case sample : cases) {
            Double expected = active ? sample.expected : ridge ? sample.Ridge : sample.XGBoost;
            var result = predictor.predict(sample.attributes);
            if (expected == null) {
                if (result.isPresent()) throw new AssertionError("Unexpected coverage " + sample);
                continue;
            }
            double delta = Math.abs(expected - result.orElseThrow());
            if (!Double.isFinite(delta) || delta > 1e-6) throw new AssertionError("Parity failure " + sample + " " + delta);
            if (active) {
                var price = models.explain(slug, sample.attributes).orElseThrow();
                double explain = price.multipliers().values().stream().reduce(price.baseUsd(), (a, b) -> a * b);
                if (!Double.isFinite(explain) || Math.abs(expected - explain) > 1e-6)
                    throw new AssertionError("Explanation parity failure " + sample);
            }
            maxDelta = Math.max(maxDelta, delta);
            scored.add(sample.attributes);
        }

        long[] times = new long[SAMPLES];
        double sum = first;
        for (int i = 0; i < WARMUP; i++) sum += predictor.predict(scored.get(i % scored.size())).orElseThrow();
        for (int i = 0; i < SAMPLES; i++) {
            var attrs = scored.get(i % scored.size());
            long begin = System.nanoTime();
            double value = predictor.predict(attrs).orElseThrow();
            times[i] = System.nanoTime() - begin;
            sum += value;
        }
        if (!Double.isFinite(sum)) throw new AssertionError("Non-finite prediction");
        Arrays.sort(times);
        var report = new HashMap<String, Object>();
        report.put("load_ms", (loaded - start) / 1e6);
        report.put("first_us", (firstEnd - loaded) / 1e3);
        report.put("median_us", (times[SAMPLES / 2 - 1] + times[SAMPLES / 2]) / 2e3);
        report.put("p95_us", times[SAMPLES * 95 / 100 - 1] / 1e3);
        report.put("max_abs_difference_usd", maxDelta);
        report.put("java", System.getProperty("java.runtime.version"));
        report.put("checksum", sum);
        System.out.println(mapper.writeValueAsString(report));
    }
}
