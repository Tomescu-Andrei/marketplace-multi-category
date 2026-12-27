import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketplace.dto.HandheldValuationRequest;
import com.marketplace.dto.LaptopValuationRequest;
import com.marketplace.service.HandheldValuationService;
import com.marketplace.service.LaptopValuationService;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.IntToDoubleFunction;

/** Run once per JVM and model, after Maven has compiled the application. */
public class BenchmarkDevices {
    static final int WARMUP = 10_000;
    static final int SAMPLES = 30_000;

    public static void main(String[] args) throws Exception {
        var mapper = new ObjectMapper();
        IntToDoubleFunction predict;
        long start;
        if ("handheld".equals(args[0])) {
            var rows = new HandheldValuationRequest[64];
            for (int i = 0; i < rows.length; i++) {
                rows[i] = new HandheldValuationRequest("Honor", "Android", new BigDecimal("15.32"), true, false,
                        BigDecimal.valueOf(13), BigDecimal.valueOf(8), BigDecimal.valueOf(64), BigDecimal.valueOf(4),
                        5000, BigDecimal.valueOf(185), 2020, 344 + i * 10, i % 2 == 0 ? new BigDecimal("4.770176021") : null);
            }
            start = System.nanoTime();
            var model = new HandheldValuationService();
            predict = i -> model.estimate(rows[i % rows.length]).normalizedUsedPrice();
        } else if ("laptop".equals(args[0])) {
            var rows = new LaptopValuationRequest[8];
            for (int i = 0; i < rows.length; i++) {
                rows[i] = new LaptopValuationRequest("Lenovo", "IdeaPad", "Intel Core i7",
                        i % 2 == 0 ? 16 : 8, i % 4 < 2 ? 512 : 256, "SSD", null, new BigDecimal("15.6"), i >= 4);
            }
            start = System.nanoTime();
            var model = new LaptopValuationService(mapper);
            predict = i -> model.estimate(rows[i % rows.length]).estimatedListedPrice();
        } else throw new IllegalArgumentException("Expected handheld or laptop");

        long ready = System.nanoTime();
        double first = predict.applyAsDouble(0);
        long firstEnd = System.nanoTime();
        double sum = first;
        for (int i = 0; i < WARMUP; i++) sum += predict.applyAsDouble(i);
        long[] samples = new long[SAMPLES];
        for (int i = 0; i < SAMPLES; i++) {
            long t = System.nanoTime();
            double value = predict.applyAsDouble(i);
            samples[i] = System.nanoTime() - t;
            sum += value;
        }
        if (!Double.isFinite(sum) || Math.abs(first - ("handheld".equals(args[0]) ? 4.48511584 : 953.71)) > 0.005)
            throw new AssertionError("Unexpected result " + first);
        Arrays.sort(samples);
        System.out.printf(Locale.ROOT,
                "%s  init_ms=%.4f  first_us=%.3f  median_us=%.3f  p95_us=%.3f  checksum=%.6f%n",
                args[0], (ready - start) / 1e6, (firstEnd - ready) / 1e3,
                (samples[SAMPLES / 2 - 1] + samples[SAMPLES / 2]) / 2e3,
                samples[SAMPLES * 95 / 100 - 1] / 1e3, sum);
    }
}
