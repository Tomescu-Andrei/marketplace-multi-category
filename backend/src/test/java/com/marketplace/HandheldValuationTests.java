package com.marketplace;

import com.marketplace.controller.HandheldValuationController;
import com.marketplace.exception.GlobalExceptionHandler;
import com.marketplace.service.HandheldValuationService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.hamcrest.Matchers.closeTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class HandheldValuationTests {
    private static final String EXAMPLE = """
            {"deviceBrand":"Honor","os":"Android","screenSizeCm":15.32,"supports4g":true,
             "supports5g":false,"rearCameraMp":13,"frontCameraMp":8,"storageGb":64,"ramGb":4,
             "batteryMah":5000,"weightGrams":185,"releaseYear":2020,"daysUsed":344,
             "normalizedNewPrice":4.770176021}
            """;

    @Test
    void estimateMatchesPythonAndInvalidCapacityIsRejected() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new HandheldValuationController(new HandheldValuationService()))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        var endpoint = "/api/v1/valuations/handheld";
        mvc.perform(post(endpoint).contentType(MediaType.APPLICATION_JSON).content(EXAMPLE))
                .andExpect(status().isOk()).andExpect(jsonPath("$.modelVersion").value("handheld-v1"))
                .andExpect(jsonPath("$.normalizedUsedPrice").value(closeTo(4.485115839613167, 1e-10)));
        mvc.perform(post(endpoint).contentType(MediaType.APPLICATION_JSON)
                        .content(EXAMPLE.replace("\"ramGb\":4", "\"ramGb\":-1")))
                .andExpect(status().isBadRequest());
    }
}
