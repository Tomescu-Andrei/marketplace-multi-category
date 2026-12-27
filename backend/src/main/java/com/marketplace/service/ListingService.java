package com.marketplace.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.marketplace.dto.CreateListingRequest;
import com.marketplace.dto.CategoryDetailsResponse;
import com.marketplace.dto.ListingResponse;
import com.marketplace.dto.ListingImage;
import com.marketplace.dto.ListingType;
import com.marketplace.dto.ListingSort;
import com.marketplace.dto.RecommendationResponse;
import com.marketplace.dto.SpecificationFilter;
import com.marketplace.model.ListingSimilarity;
import com.marketplace.exception.InvalidListingException;
import com.marketplace.exception.ResourceNotFoundException;
import com.marketplace.model.Isbn;
import com.marketplace.repository.ListingRepository;
import com.marketplace.repository.AuctionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class ListingService {
    private final ListingRepository repository;
    private final CategoryService categoryService;
    private final CurrentUserService currentUser;
    private final AuctionRepository auctions;
    private final LocalValuationService pricing;

    public ListingService(ListingRepository repository, CategoryService categoryService,
                          CurrentUserService currentUser, AuctionRepository auctions, LocalValuationService pricing) {
        this.pricing = pricing;
        this.repository = repository;
        this.categoryService = categoryService;
        this.currentUser = currentUser;
        this.auctions = auctions;
    }

    public List<ListingResponse> search(int limit, int offset, Long categoryId, String title,
                                        BigDecimal minPrice, BigDecimal maxPrice, ListingSort sort,
                                        Map<String, List<String>> parameters) {
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new InvalidListingException("maxPrice", "Prețul maxim trebuie să fie cel puțin egal cu prețul minim.");
        }
        List<SpecificationFilter> filters = List.of();
        if (parameters.keySet().stream().anyMatch(SpecificationFilters::isFilter)) {
            if (categoryId == null) throw new InvalidListingException("categoryId", "Alege o categorie pentru specificații.");
            filters = SpecificationFilters.parse(categoryService.findById(categoryId), parameters);
        }
        return repository.search(limit, offset, categoryId, title, minPrice, maxPrice, sort, filters);
    }

    public List<RecommendationResponse> similar(long id, int limit) {
        var source = findById(id);
        var matches = ListingSimilarity.rank(new ListingSimilarity.Item(id, source.title(), source.attributes()),
                repository.candidates(source, 500), limit);
        var listings = repository.activeByIds(matches.stream().map(ListingSimilarity.Match::id).toList());
        return matches.stream().filter(match -> listings.containsKey(match.id()))
                .map(match -> new RecommendationResponse(listings.get(match.id()), match.attributes())).toList();
    }

    public List<ListingResponse> findMine(int limit, int offset) {
        return repository.findBySeller(currentUser.requireUser().id(), limit, offset);
    }

    public ListingResponse findById(long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Listing " + id + " was not found"));
    }

    @Transactional
    public ListingResponse create(CreateListingRequest request) {
        return create(request, List.of());
    }

    @Transactional
    public ListingResponse create(CreateListingRequest request, List<MultipartFile> photos) {
        var attributes = validateAttributes(request);
        var sellerId = currentUser.requireUser().id();
        var listing = repository.create(request, sellerId, attributes, readImages(photos));
        recordForecast(listing);
        if (request.listingType() == ListingType.AUCTION) {
            var now = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
            auctions.create(listing.id(), sellerId, request.startsAt(), request.endsAt(), request.startingPrice(),
                    request.reservePrice(), request.minimumIncrement(), request.startsAt().isAfter(now) ? "SCHEDULED" : "OPEN");
            return repository.findById(listing.id()).orElse(listing);
        }
        return listing;
    }

    @Transactional
    public ListingResponse update(long id, CreateListingRequest request, List<Integer> order, List<MultipartFile> photos) {
        if (!repository.lockOwned(id, currentUser.requireUser().id())) throw unavailableListing();
        if (auctions.exists(id)) throw new InvalidListingException("listingType", "Auction listings cannot be edited after publication.");
        if (request.listingType() == ListingType.AUCTION) {
            throw new InvalidListingException("listingType", "Publish a new listing to create an auction.");
        }
        var attributes = validateAttributes(request);
        var listing = repository.update(id, request, attributes, order == null ? null : replacementImages(id, order, photos));
        recordForecast(listing);
        return listing;
    }

    private void recordForecast(ListingResponse listing) {
        var target = new ListingSimilarity.Item(listing.id(), listing.title(), listing.attributes());
        var forecast = pricing.evaluate(target, listing.categoryId(), listing.listingType(), listing.currency(), listing.sellerId());
        repository.saveForecast(listing.id(), forecast.result(), forecast.version(), forecast.inferenceMicros());
    }

    @Transactional
    public void sell(long id, BigDecimal price) {
        if (!repository.lockOwned(id, currentUser.requireUser().id())) throw unavailableListing();
        if (findById(id).listingType() != ListingType.FIXED_PRICE) {
            throw new InvalidListingException("listingId", "Licitațiile se închid automat.");
        }
        if (!repository.recordSale(id, price)) throw unavailableListing();
    }

    @Transactional
    public void delete(long id) {
        long sellerId = currentUser.requireUser().id();
        if (!repository.lockOwned(id, sellerId)) throw unavailableListing();
        if (auctions.exists(id)) {
            throw new InvalidListingException("listingId", "An auction listing cannot be deleted.");
        }
        if (!repository.deleteOwned(id, sellerId)) throw unavailableListing();
    }

    private ResourceNotFoundException unavailableListing() {
        return new ResourceNotFoundException("Anunțul nu există sau nu îți aparține.");
    }

    private List<ListingImage> replacementImages(long id, List<Integer> order, List<MultipartFile> photos) {
        if (order.size() > 5) throw invalidPhotoOrder();
        var uploaded = readImages(photos).iterator();
        var retained = new HashSet<Integer>();
        var images = new ArrayList<ListingImage>();
        for (Integer position : order) {
            if (position == null) {
                if (!uploaded.hasNext()) throw invalidPhotoOrder();
                images.add(uploaded.next());
            } else {
                if (!retained.add(position)) throw invalidPhotoOrder();
                images.add(repository.findImage(id, position).orElseThrow(this::invalidPhotoOrder));
            }
        }
        if (uploaded.hasNext()) throw invalidPhotoOrder();
        return images;
    }

    private InvalidListingException invalidPhotoOrder() {
        return new InvalidListingException("images", "Ordinea pozelor nu este validă. Reîncarcă anunțul și încearcă din nou.");
    }

    private Map<String, JsonNode> validateAttributes(CreateListingRequest request) {
        if (request.listingType() == ListingType.FIXED_PRICE && request.price() == null) {
            throw new InvalidListingException("price", "A fixed-price listing requires a price");
        }
        if (request.listingType() == ListingType.AUCTION) {
            var startsAt = request.startsAt();
            var endsAt = request.endsAt();
            if (startsAt == null || endsAt == null || request.startingPrice() == null || request.minimumIncrement() == null) {
                throw new InvalidListingException("startsAt", "Auction start, end, starting price and minimum increment are required.");
            }
            var now = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
            if (!endsAt.isAfter(now) || !endsAt.isAfter(startsAt) || startsAt.isBefore(now.minusSeconds(5))) {
                throw new InvalidListingException("endsAt", "Auction times must be valid and end in the future.");
            }
            if (java.time.Duration.between(now, startsAt).compareTo(java.time.Duration.ofDays(30)) > 0
                    || java.time.Duration.between(startsAt, endsAt).compareTo(java.time.Duration.ofDays(30)) > 0) {
                throw new InvalidListingException("endsAt", "Auction start and duration must be within 30 days.");
            }
            if (request.reservePrice() != null && request.reservePrice().compareTo(request.startingPrice()) < 0) {
                throw new InvalidListingException("reservePrice", "Reserve price must be at least the starting price.");
            }
        } else if (request.startsAt() != null || request.endsAt() != null || request.startingPrice() != null
                || request.reservePrice() != null || request.minimumIncrement() != null) {
            throw new InvalidListingException("listingType", "Auction terms can only be used with an AUCTION listing.");
        }
        var attributes = request.attributes() == null ? Map.<String, JsonNode>of() : request.attributes();
        return validateDetails(categoryService.findById(request.categoryId()), request.currency(), attributes);
    }

    static Map<String, JsonNode> validateDetails(CategoryDetailsResponse category, String currency,
                                                 Map<String, JsonNode> attributes) {
        return validateDetails(category, currency, attributes, Set.of());
    }

    static Map<String, JsonNode> validateDetails(CategoryDetailsResponse category, String currency,
                                                 Map<String, JsonNode> attributes, Set<String> optionalFields) {
        if (category.parentId() == null) {
            throw new InvalidListingException("categoryId", "Alege o subcategorie pentru produs.");
        }
        try {
            Currency.getInstance(currency);
        } catch (IllegalArgumentException exception) {
            throw new InvalidListingException("currency", "Currency must be a supported ISO 4217 code");
        }
        Set<String> allowedCodes = category.attributes().stream().map(attribute -> attribute.code()).collect(Collectors.toSet());
        for (String code : attributes.keySet()) {
            if (!allowedCodes.contains(code)) {
                throw new InvalidListingException("attributes." + code, "Unknown category attribute: " + code);
            }
        }
        for (var definition : category.attributes()) {
            var value = attributes.get(definition.code());
            if (value == null || value.isNull()) {
                if (definition.required() && !optionalFields.contains(definition.code())) {
                    throw new InvalidListingException("attributes." + definition.code(), "Required attribute is missing: " + definition.code());
                }
                continue;
            }
            boolean valid = switch (definition.dataType()) {
                case "TEXT" -> value.isTextual() && !value.textValue().isBlank() && value.textValue().length() <= 1000;
                case "NUMBER" -> value.isNumber() && value.asText().length() <= 100;
                case "BOOLEAN" -> value.isBoolean();
                default -> false;
            };
            if ("controller_count".equals(definition.code()) && (!value.isIntegralNumber()
                    || !value.canConvertToInt() || value.intValue() < 0 || value.intValue() > 16)) {
                throw new InvalidListingException("attributes.controller_count", "Expected an integer between 0 and 16");
            }
            if (!valid) {
                throw new InvalidListingException("attributes." + definition.code(), "Invalid value for " + definition.code() + "; expected " + definition.dataType());
            }
        }
        if (allowedCodes.contains("part_condition")) {
            return validatePcPart(attributes);
        }
        if (allowedCodes.contains("item_condition")) {
            return validateProduct(attributes);
        }
        if ("books".equals(category.slug())) {
            var result = new HashMap<>(attributes);
            var isbn = result.get("isbn");
            if (isbn != null && !isbn.isNull()) result.put("isbn",
                    TextNode.valueOf(Isbn.normalize(isbn.asText()).orElseThrow(() ->
                            new InvalidListingException("attributes.isbn", "ISBN invalid"))));
            for (String code : List.of("publication_year", "page_count")) {
                var number = result.get(code);
                int max = code.equals("publication_year") ? 9999 : Integer.MAX_VALUE;
                if (number != null && !number.isNull() && (!number.isIntegralNumber() || !number.canConvertToInt()
                        || number.intValue() < 1 || number.intValue() > max)) {
                    throw new InvalidListingException("attributes." + code, "Introdu un număr întreg între 1 și " + max + ".");
                }
            }
            var condition = result.get("book_condition");
            if (condition != null && !condition.isNull() && !BookValuationService.CONDITIONS.contains(condition.asText()))
                throw new InvalidListingException("attributes.book_condition", "Unknown book condition");
            return result;
        }
        return attributes;
    }

    private static Map<String, JsonNode> validateProduct(Map<String, JsonNode> attributes) {
        var result = new HashMap<String, JsonNode>();
        attributes.forEach((code, value) -> {
            if (value == null || value.isNull()) return;
            if (value.isTextual()) {
                var text = value.textValue().strip();
                if (text.length() > 150) {
                    throw new InvalidListingException("attributes." + code, "Introdu cel mult 150 de caractere.");
                }
                if (code.equals("item_condition") && !CategoryService.CONDITIONS.contains(text)) {
                    throw new InvalidListingException("attributes.item_condition", "Starea produsului nu este validă.");
                }
                result.put(code, TextNode.valueOf(text));
                return;
            }
            if (value.isNumber()) validateProductNumber(code, value);
            result.put(code, value);
        });
        return result;
    }

    private static void validateProductNumber(String code, JsonNode value) {
        boolean whole = switch (code) {
            case "year", "age_months", "warranty_months", "battery_health", "battery_mah", "days_used",
                    "fan_count", "rpm", "dpi", "shutter_count", "string_count", "key_count", "piece_count" -> true;
            default -> false;
        };
        if (whole && !value.isIntegralNumber()) {
            throw new InvalidListingException("attributes." + code, "Introdu un număr întreg.");
        }
        double min = switch (code) {
            case "year" -> 1000;
            case "age_months", "warranty_months", "battery_health", "days_used", "shutter_count",
                    "rear_camera_mp", "front_camera_mp", "fan_count" -> 0;
            default -> whole ? 1 : 0.000001;
        };
        int max = switch (code) {
            case "year" -> java.time.Year.now().getValue() + 1;
            case "age_months", "warranty_months" -> 600;
            case "battery_health" -> 100;
            case "screen_inches", "screen_size_cm" -> 500;
            case "days_used" -> 36525;
            case "ram_gb", "storage_gb" -> 1048576;
            default -> 10000000;
        };
        double number = value.doubleValue();
        if (!Double.isFinite(number) || number < min || number > max) {
            throw new InvalidListingException("attributes." + code,
                    "Introdu o valoare între " + BigDecimal.valueOf(min).stripTrailingZeros().toPlainString()
                            + " și " + max + ".");
        }
    }

    private static Map<String, JsonNode> validatePcPart(Map<String, JsonNode> attributes) {
        var result = new HashMap<>(attributes);
        attributes.forEach((code, value) -> {
            if (code.equals("age_months")) {
                if (value == null || value.isNull()) result.remove(code);
                else if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() < 0 || value.asInt() > 600) {
                    throw new InvalidListingException("attributes.age_months", "Introdu o vechime între 0 și 600 de luni întregi.");
                }
                return;
            }
            if (value.isTextual()) {
                String label = value.textValue().strip();
                if (label.length() > 100) {
                    throw new InvalidListingException("attributes." + code, "Introdu cel mult 100 de caractere.");
                }
                result.put(code, TextNode.valueOf(label));
                return;
            }
            int max = switch (code) {
                case "screen_inches" -> 200;
                case "width_px", "height_px" -> 32768;
                case "refresh_hz" -> 2000;
                case "modules" -> 64;
                case "module_gb" -> 2048;
                case "speed_mts" -> 50000;
                case "core_count" -> 512;
                case "base_clock_ghz" -> 15;
                case "tdp_w" -> 1000;
                case "memory_slots" -> 64;
                case "max_memory_gb" -> 65536;
                case "capacity_gb" -> 262144;
                case "rpm" -> 20000;
                default -> throw new InvalidListingException("attributes." + code, "Specificație necunoscută.");
            };
            double number = value.doubleValue();
            double min = code.equals("base_clock_ghz") ? 0.1 : 1;
            if (!Double.isFinite(number) || number < min || number > max) {
                String lowerBound = min == 1 ? "1" : "0,1";
                throw new InvalidListingException("attributes." + code, "Introdu o valoare între " + lowerBound + " și " + max + ".");
            }
            if (!code.equals("screen_inches") && !code.equals("base_clock_ghz") && !value.isIntegralNumber()) {
                throw new InvalidListingException("attributes." + code, "Introdu un număr întreg.");
            }
        });
        if (!CategoryService.CONDITIONS.contains(result.get("part_condition").asText())) {
            throw new InvalidListingException("attributes.part_condition", "Starea componentei nu este validă.");
        }
        return result;
    }

    private List<ListingImage> readImages(List<MultipartFile> photos) {
        if (photos.size() > 5) {
            throw new InvalidListingException("images", "Poți încărca cel mult 5 poze.");
        }
        return photos.stream().map(this::readImage).toList();
    }

    public ListingImage findImage(long id, int position) {
        return repository.findImage(id, position)
                .orElseThrow(() -> new ResourceNotFoundException("Listing image was not found"));
    }

    private ListingImage readImage(MultipartFile photo) {
        if (photo.isEmpty() || photo.getSize() > 5 * 1024 * 1024) {
            throw new InvalidListingException("images", "Fiecare poză trebuie să aibă între 1 octet și 5 MB.");
        }
        try {
            byte[] content = photo.getBytes();
            try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(content))) {
                var readers = ImageIO.getImageReaders(input);
                if (readers.hasNext()) {
                    var reader = readers.next();
                    try {
                        String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                        if (format.equals("jpeg") || format.equals("png")) {
                            reader.setInput(input, true, true);
                            if ((long) reader.getWidth(0) * reader.getHeight(0) <= 20_000_000
                                    && reader.read(0) != null) {
                                return new ListingImage("image/" + format, content);
                            }
                        }
                    } finally {
                        reader.dispose();
                    }
                }
            }
        } catch (IOException | IllegalArgumentException exception) {
            throw new InvalidListingException("images", "Una dintre poze nu poate fi citită.");
        }
        throw new InvalidListingException("images", "Folosește poze JPEG sau PNG de cel mult 20 megapixeli.");
    }
}
