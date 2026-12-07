package com.marketplace.controller;

import com.marketplace.dto.LaptopValuationRequest;
import com.marketplace.dto.LaptopValuationResponse;
import com.marketplace.service.LaptopValuationService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/valuations")
public class LaptopValuationController {
    private final LaptopValuationService service;

    public LaptopValuationController(LaptopValuationService service) {
        this.service = service;
    }

    @PostMapping("/laptop")
    @Operation(summary="Estimate the listed price of a refurbished laptop on the PCComponentes dataset scale")
    public LaptopValuationResponse estimate(@Valid @RequestBody LaptopValuationRequest request) {
        return service.estimate(request);
    }
}
