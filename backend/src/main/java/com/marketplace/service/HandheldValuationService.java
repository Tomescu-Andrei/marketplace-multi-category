package com.marketplace.service;

import com.marketplace.dto.HandheldValuationRequest;
import com.marketplace.dto.HandheldValuationResponse;
import com.marketplace.model.HandheldPriceModel;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

@Service
public class HandheldValuationService {
    private static final String VERSION = "handheld-v1";
    private final HandheldPriceModel model;

    public HandheldValuationService() throws IOException {
        model = HandheldPriceModel.load(new ClassPathResource("valuation/" + VERSION + ".tsv").getInputStream());
    }

    public HandheldValuationResponse estimate(HandheldValuationRequest input) {
        Map<String, String> row = new HashMap<>();
        row.put("device_brand", input.deviceBrand().strip());
        row.put("os", input.os().strip());
        row.put("4g", input.supports4g() ? "yes" : "no");
        row.put("5g", input.supports5g() ? "yes" : "no");
        put(row, "screen_size", input.screenSizeCm());
        put(row, "rear_camera_mp", input.rearCameraMp());
        put(row, "front_camera_mp", input.frontCameraMp());
        put(row, "internal_memory", input.storageGb());
        put(row, "ram", input.ramGb());
        put(row, "battery", input.batteryMah());
        put(row, "weight", input.weightGrams());
        put(row, "release_year", input.releaseYear());
        put(row, "days_used", input.daysUsed());
        put(row, "normalized_new_price", input.normalizedNewPrice());
        return new HandheldValuationResponse(VERSION, model.predict(row));
    }

    private static void put(Map<String, String> row, String name, Number value) {
        if (value != null) row.put(name, value.toString());
    }
}
