package com.marketplace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketplace.controller.LaptopValuationController;
import com.marketplace.service.LaptopValuationService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.hamcrest.Matchers.closeTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LaptopValuationTests {
    @Test
    void estimateMatchesPythonAndRequiresPositiveRam() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new LaptopValuationController(
                new LaptopValuationService(new ObjectMapper()))).build();
        var example = """
                {"brand":"Lenovo","model":"IdeaPad","cpu":"Intel Core i7","ramGb":16,"storageGb":512,
                 "storageType":"SSD","screenInches":15.6,"touchscreen":false}
                """;
        var url = "/api/v1/valuations/laptop";
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(example))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estimatedListedPrice").value(closeTo(953.7073896562397, 1e-8)));
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(example.replace("\"ramGb\":16", "\"ramGb\":0")))
                .andExpect(status().isBadRequest());
    }
}
