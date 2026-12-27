package com.marketplace.controller;

import com.marketplace.dto.CreateListingRequest;
import com.marketplace.dto.ListingResponse;
import com.marketplace.dto.ListingSort;
import com.marketplace.dto.RecommendationResponse;
import org.springframework.util.MultiValueMap;
import com.marketplace.service.ListingService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.http.CacheControl;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.math.BigDecimal;
import java.util.List;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/v1/listings")
@Tag(name = "Listings", description = "Public listing retrieval and creation by the authenticated seller")
public class ListingController {
    private final ListingService service;

    public ListingController(ListingService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Search listings", description = "Price filters use RON. A group ID includes its child categories. "
            + "With categoryId use spec.CODE for text, boolean or exact numbers, "
            + "minSpec.CODE and maxSpec.CODE for inclusive numeric ranges. Example: ?categoryId=1&spec.brand=Lenovo&minSpec.year=2020")
    public List<ListingResponse> findAll(@RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
                                         @RequestParam(defaultValue = "0") @Min(0) int offset,
                                         @RequestParam(required = false) @Positive Long categoryId,
                                         @RequestParam(required = false) @Size(max = 200) String q,
                                         @RequestParam(required = false) @DecimalMin("0") @Digits(integer = 12, fraction = 2) BigDecimal minPrice,
                                         @RequestParam(required = false) @DecimalMin("0") @Digits(integer = 12, fraction = 2) BigDecimal maxPrice,
                                         @RequestParam(defaultValue = "NEWEST") ListingSort sort,
                                         @io.swagger.v3.oas.annotations.Parameter(hidden = true)
                                         @RequestParam MultiValueMap<String, String> parameters) {
        return service.search(limit, offset, categoryId, q, minPrice, maxPrice, sort, parameters);
    }

    @GetMapping("/{id}/similar")
    @Operation(summary = "Find similar active listings by title and category specifications")
    public List<RecommendationResponse> similar(@PathVariable @Positive long id,
            @RequestParam(defaultValue = "4") @Min(1) @Max(12) int limit) {
        return service.similar(id, limit);
    }

    @GetMapping("/mine")
    public List<ListingResponse> findMine(@RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
                                         @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return service.findMine(limit, offset);
    }

    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ListingResponse update(@PathVariable @Positive long id, @RequestBody @Valid CreateListingRequest request) {
        return service.update(id, request, null, List.of());
    }

    @PutMapping(path = "/{id}/with-images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ListingResponse updateWithImages(@PathVariable @Positive long id,
            @RequestPart("listing") @Valid CreateListingRequest request,
            @RequestPart("imageOrder") List<Integer> imageOrder,
            @RequestPart(name = "images", required = false) List<MultipartFile> images) {
        return service.update(id, request, imageOrder, images == null ? List.of() : images);
    }

    public record Sale(@jakarta.validation.constraints.NotNull @DecimalMin("0.01")
                       @Digits(integer = 12, fraction = 2) BigDecimal finalPrice) {}

    @PostMapping("/{id}/sold")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void sell(@PathVariable @Positive long id, @Valid @RequestBody Sale sale) {
        service.sell(id, sale.finalPrice());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void delete(@PathVariable @Positive long id) {
        service.delete(id);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get listing details")
    public ListingResponse findById(@PathVariable @Positive long id) {
        return service.findById(id);
    }

    @GetMapping("/{id}/images/{position}")
    public ResponseEntity<byte[]> findImage(@PathVariable @Positive long id,
                                           @PathVariable @Min(0) @Max(4) int position) {
        var image = service.findImage(id, position);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType()))
                .cacheControl(CacheControl.noCache()).header("X-Content-Type-Options", "nosniff")
                .body(image.content());
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Create a listing", description = "The authenticated user is the seller. FIXED_PRICE requires a positive price. "
            + "AUCTION requires start/end times, a starting price and minimum increment. Attribute codes and JSON scalar types must match the category definitions.")
    @ApiResponse(responseCode = "201", description = "Listing created",
            headers = @Header(name = "Location", description = "Relative URL of the created listing", schema = @Schema(type = "string")),
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ListingResponse.class)))
    public ResponseEntity<ListingResponse> create(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(examples = @ExampleObject(
                    name = "Electronics fixed-price listing", value = """
                    {"categoryId":1,"title":"Used laptop","description":"Working laptop",
                     "listingType":"FIXED_PRICE","price":1250.50,"currency":"RON",
                     "attributes":{"brand":"Lenovo","year":2022,"original_packaging":false}}
                    """)))
            @RequestBody @Valid CreateListingRequest request) {
        return created(service.create(request));
    }

    @PostMapping(path = "/with-images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Create a listing with up to five JPEG or PNG images, cover first")
    public ResponseEntity<ListingResponse> createWithImages(
            @RequestPart("listing") @Valid CreateListingRequest request,
            @RequestPart("images") List<MultipartFile> images) {
        return created(service.create(request, images));
    }

    private ResponseEntity<ListingResponse> created(ListingResponse listing) {
        return ResponseEntity.created(URI.create("/api/v1/listings/" + listing.id())).body(listing);
    }
}
