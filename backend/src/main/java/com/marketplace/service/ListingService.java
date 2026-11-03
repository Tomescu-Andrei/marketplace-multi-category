package com.marketplace.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.marketplace.dto.CreateListingRequest;
import com.marketplace.dto.ListingResponse;
import com.marketplace.dto.ListingImage;
import com.marketplace.dto.ListingType;
import com.marketplace.dto.ListingSort;
import com.marketplace.exception.InvalidListingException;
import com.marketplace.exception.ResourceNotFoundException;
import com.marketplace.repository.ListingRepository;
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

    public ListingService(ListingRepository repository, CategoryService categoryService,
                          CurrentUserService currentUser) {
        this.repository = repository;
        this.categoryService = categoryService;
        this.currentUser = currentUser;
    }

    public List<ListingResponse> search(int limit, int offset, Long categoryId, String title,
                                        BigDecimal minPrice, BigDecimal maxPrice, ListingSort sort) {
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new InvalidListingException("maxPrice", "Prețul maxim trebuie să fie cel puțin egal cu prețul minim.");
        }
        return repository.search(limit, offset, categoryId, title, minPrice, maxPrice, sort);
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
        return repository.create(request, currentUser.requireUser().id(), attributes, readImages(photos));
    }

    @Transactional
    public ListingResponse update(long id, CreateListingRequest request, List<Integer> order, List<MultipartFile> photos) {
        if (!repository.lockOwned(id, currentUser.requireUser().id())) throw unavailableListing();
        var attributes = validateAttributes(request);
        return repository.update(id, request, attributes, order == null ? null : replacementImages(id, order, photos));
    }

    @Transactional
    public void delete(long id) {
        if (!repository.deleteOwned(id, currentUser.requireUser().id())) throw unavailableListing();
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
        try {
            Currency.getInstance(request.currency());
        } catch (IllegalArgumentException exception) {
            throw new InvalidListingException("currency", "Currency must be a supported ISO 4217 code");
        }
        var category = categoryService.findById(request.categoryId());
        Map<String, JsonNode> attributes = request.attributes() == null ? Map.of() : request.attributes();
        Set<String> allowedCodes = category.attributes().stream().map(attribute -> attribute.code()).collect(Collectors.toSet());
        for (String code : attributes.keySet()) {
            if (!allowedCodes.contains(code)) {
                throw new InvalidListingException("attributes." + code, "Unknown category attribute: " + code);
            }
        }
        for (var definition : category.attributes()) {
            var value = attributes.get(definition.code());
            if (value == null || value.isNull()) {
                if (definition.required()) {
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
            if (!valid) {
                throw new InvalidListingException("attributes." + definition.code(), "Invalid value for " + definition.code() + "; expected " + definition.dataType());
            }
        }
        return attributes;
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
