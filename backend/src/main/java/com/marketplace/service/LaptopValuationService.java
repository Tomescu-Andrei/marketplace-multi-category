package com.marketplace.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketplace.dto.LaptopValuationRequest;
import com.marketplace.dto.LaptopValuationResponse;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;

@Service
public class LaptopValuationService {
    private record Model(double intercept, Map<String, double[]> numeric,
                         Map<String, Map<String, Double>> categorical) {}
    private final Model model;

    public LaptopValuationService(ObjectMapper mapper) throws IOException {
        try (var input = new ClassPathResource("valuation/laptop-v1.json").getInputStream()) {
            model = mapper.readValue(input, Model.class);
        }
    }

    private double numeric(String key, double value) {
        double[] params = model.numeric.get(key);
        return (Math.log(value) - params[0]) / params[1] * params[2];
    }

    private double category(String key, String value) {
        String label = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        return model.categorical.get(key).getOrDefault(label, 0.0);
    }

    public LaptopValuationResponse estimate(LaptopValuationRequest r) {
        double score = model.intercept + numeric("RAM", r.ramGb()) + numeric("Storage", r.storageGb())
                + numeric("Screen", r.screenInches().doubleValue()) + category("Brand", r.brand())
                + category("Model", r.model()) + category("CPU", r.cpu()) + category("Storage type", r.storageType())
                + category("GPU", r.gpu()) + category("Touch", r.touchscreen() ? "yes" : "no");
        return new LaptopValuationResponse("laptop-v1", Math.exp(score), "PC_COMPONENTES_FINAL_PRICE");
    }
}
