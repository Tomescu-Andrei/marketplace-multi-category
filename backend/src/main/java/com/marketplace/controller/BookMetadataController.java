package com.marketplace.controller;

import com.marketplace.dto.BookMetadataResponse;
import com.marketplace.service.BookMetadataService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BookMetadataController {
    private final BookMetadataService service;

    public BookMetadataController(BookMetadataService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/products/books/{isbn}")
    @Operation(summary = "Suggest book details from Open Library for an exact ISBN-10 or ISBN-13",
            description = "Missing metadata is returned as null. Sellers can enter all fields manually.",
            security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponse(responseCode = "200", description = "Matching edition")
    @ApiResponse(responseCode = "400", ref = "#/components/responses/BadRequest")
    @ApiResponse(responseCode = "401", ref = "#/components/responses/Unauthorized")
    @ApiResponse(responseCode = "404", description = "No matching edition")
    @ApiResponse(responseCode = "503", description = "Open Library unavailable or request limit reached")
    public BookMetadataResponse lookup(@Parameter(example = "9789735050597") @PathVariable String isbn) {
        return service.lookup(isbn);
    }
}
