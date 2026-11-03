package com.marketplace.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketplace.dto.CreateListingRequest;
import com.marketplace.dto.ListingResponse;
import com.marketplace.dto.ListingImage;
import com.marketplace.dto.ListingType;
import com.marketplace.jooq.tables.records.ListingsRecord;
import org.jooq.DSLContext;
import org.jooq.Condition;
import org.jooq.JSONB;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.time.OffsetDateTime;

import static com.marketplace.jooq.Tables.LISTINGS;
import static com.marketplace.jooq.Tables.LISTING_IMAGES;

@Repository
public class ListingRepository {
    private final DSLContext dsl;
    private final ObjectMapper objectMapper;

    public ListingRepository(DSLContext dsl, ObjectMapper objectMapper) {
        this.dsl = dsl;
        this.objectMapper = objectMapper;
    }

    public List<ListingResponse> findAll(int limit, int offset) {
        return findAll(limit, offset, org.jooq.impl.DSL.noCondition());
    }

    public List<ListingResponse> findByCategory(long categoryId, int limit, int offset) {
        return findAll(limit, offset, LISTINGS.CATEGORY_ID.eq(categoryId));
    }

    public List<ListingResponse> findBySeller(long sellerId, int limit, int offset) {
        return findAll(limit, offset, LISTINGS.SELLER_ID.eq(sellerId));
    }

    private List<ListingResponse> findAll(int limit, int offset, Condition filter) {
        var rows = dsl.selectFrom(LISTINGS).where(filter).orderBy(LISTINGS.CREATED_AT.desc(), LISTINGS.ID.desc())
                .limit(limit).offset(offset).fetch();
        if (rows.isEmpty()) return List.of();
        var positions = dsl.select(LISTING_IMAGES.LISTING_ID, LISTING_IMAGES.POSITION)
                .from(LISTING_IMAGES).where(LISTING_IMAGES.LISTING_ID.in(rows.getValues(LISTINGS.ID)))
                .orderBy(LISTING_IMAGES.POSITION).fetchGroups(LISTING_IMAGES.LISTING_ID, LISTING_IMAGES.POSITION);
        return rows.map(row -> toResponse(row, positions.getOrDefault(row.getId(), List.of())));
    }

    public Optional<ListingResponse> findById(long id) {
        return dsl.selectFrom(LISTINGS).where(LISTINGS.ID.eq(id))
                .fetchOptional(row -> toResponse(row, imagePositions(id)));
    }

    public ListingResponse create(CreateListingRequest request, long sellerId, Map<String, JsonNode> attributes,
                                  List<ListingImage> images) {
            var row = dsl.insertInto(LISTINGS)
                    .set(LISTINGS.SELLER_ID, sellerId)
                    .set(LISTINGS.CATEGORY_ID, request.categoryId())
                    .set(LISTINGS.TITLE, request.title().strip())
                    .set(LISTINGS.DESCRIPTION, request.description().strip())
                    .set(LISTINGS.LISTING_TYPE, request.listingType().name())
                    .set(LISTINGS.PRICE, request.price())
                    .set(LISTINGS.CURRENCY, request.currency())
                    .set(LISTINGS.ATTRIBUTES, serialize(attributes))
                    .returning().fetchSingle();
            return saveImages(row, images);
    }

    public boolean lockOwned(long id, long sellerId) {
        return dsl.select(LISTINGS.ID).from(LISTINGS)
                .where(LISTINGS.ID.eq(id).and(LISTINGS.SELLER_ID.eq(sellerId)))
                .forUpdate().fetchOptional().isPresent();
    }

    public boolean deleteOwned(long id, long sellerId) {
        return dsl.deleteFrom(LISTINGS).where(LISTINGS.ID.eq(id).and(LISTINGS.SELLER_ID.eq(sellerId))).execute() == 1;
    }

    public ListingResponse update(long id, CreateListingRequest request, Map<String, JsonNode> attributes,
                                  List<ListingImage> replacement) {
        var row = dsl.update(LISTINGS)
                .set(LISTINGS.CATEGORY_ID, request.categoryId())
                .set(LISTINGS.TITLE, request.title().strip())
                .set(LISTINGS.DESCRIPTION, request.description().strip())
                .set(LISTINGS.LISTING_TYPE, request.listingType().name())
                .set(LISTINGS.PRICE, request.price())
                .set(LISTINGS.CURRENCY, request.currency())
                .set(LISTINGS.ATTRIBUTES, serialize(attributes))
                .set(LISTINGS.UPDATED_AT, OffsetDateTime.now())
                .where(LISTINGS.ID.eq(id)).returning().fetchSingle();
        if (replacement == null) return toResponse(row, imagePositions(id));
        dsl.deleteFrom(LISTING_IMAGES).where(LISTING_IMAGES.LISTING_ID.eq(id)).execute();
        return saveImages(row, replacement);
    }

    private ListingResponse saveImages(ListingsRecord row, List<ListingImage> images) {
            for (int position = 0; position < images.size(); position++) {
                var image = images.get(position);
                dsl.insertInto(LISTING_IMAGES)
                        .columns(LISTING_IMAGES.LISTING_ID, LISTING_IMAGES.POSITION, LISTING_IMAGES.CONTENT_TYPE, LISTING_IMAGES.CONTENT)
                        .values(row.getId(), position, image.contentType(), image.content()).execute();
            }
            return toResponse(row, java.util.stream.IntStream.range(0, images.size()).boxed().toList());
    }

    private JSONB serialize(Map<String, JsonNode> attributes) {
        try {
            return JSONB.valueOf(objectMapper.writeValueAsString(attributes));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize listing attributes", exception);
        }
    }

    public Optional<ListingImage> findImage(long id, int position) {
        return dsl.select(LISTING_IMAGES.CONTENT_TYPE, LISTING_IMAGES.CONTENT).from(LISTING_IMAGES)
                .where(LISTING_IMAGES.LISTING_ID.eq(id).and(LISTING_IMAGES.POSITION.eq(position)))
                .fetchOptional(record -> new ListingImage(record.value1(), record.value2()));
    }

    private List<Integer> imagePositions(long id) {
        return dsl.select(LISTING_IMAGES.POSITION).from(LISTING_IMAGES)
                .where(LISTING_IMAGES.LISTING_ID.eq(id)).orderBy(LISTING_IMAGES.POSITION)
                .fetch(LISTING_IMAGES.POSITION);
    }

    private ListingResponse toResponse(ListingsRecord row, List<Integer> positions) {
        try {
            Map<String, JsonNode> attributes = objectMapper.readValue(row.getAttributes().data(), new TypeReference<>() {});
            return new ListingResponse(row.getId(), row.getSellerId(), row.getCategoryId(), row.getTitle(),
                    row.getDescription(), ListingType.valueOf(row.getListingType()), row.getPrice(), row.getCurrency(),
                    row.getStatus(), attributes, row.getCreatedAt(), row.getUpdatedAt(),
                    positions.stream().map(position -> "/api/v1/listings/" + row.getId() + "/images/" + position).toList());
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not read listing attributes", exception);
        }
    }
}
