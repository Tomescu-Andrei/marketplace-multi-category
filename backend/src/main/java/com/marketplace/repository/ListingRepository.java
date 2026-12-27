package com.marketplace.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketplace.dto.CreateListingRequest;
import com.marketplace.dto.ListingResponse;
import com.marketplace.dto.ListingImage;
import com.marketplace.dto.ListingType;
import com.marketplace.dto.ListingSort;
import com.marketplace.dto.SpecificationFilter;
import com.marketplace.model.ListingSimilarity;
import com.marketplace.model.LocalPricing;
import org.jooq.impl.DSL;
import com.marketplace.jooq.tables.records.ListingsRecord;
import org.jooq.DSLContext;
import org.jooq.Condition;
import org.jooq.JSONB;
import org.jooq.SortField;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.time.OffsetDateTime;
import java.math.BigDecimal;

import static com.marketplace.jooq.Tables.LISTINGS;
import static com.marketplace.jooq.Tables.CATEGORIES;
import static com.marketplace.jooq.Tables.LISTING_DAILY_VIEWS;
import static com.marketplace.jooq.Tables.LOCAL_FORECASTS;
import static com.marketplace.jooq.Tables.FAVORITES;
import static com.marketplace.jooq.Tables.VIEW_HISTORY;
import static com.marketplace.jooq.Tables.USERS;
import static com.marketplace.jooq.Tables.LISTING_IMAGES;
import static com.marketplace.jooq.Tables.AUCTIONS;
import static org.jooq.impl.DSL.noCondition;

@Repository
public class ListingRepository {
    private final DSLContext dsl;
    private final ObjectMapper objectMapper;

    public ListingRepository(DSLContext dsl, ObjectMapper objectMapper) {
        this.dsl = dsl;
        this.objectMapper = objectMapper;
    }

    public List<ListingResponse> search(int limit, int offset, Long categoryId, String title,
                                        BigDecimal minPrice, BigDecimal maxPrice, ListingSort sort,
                                        List<SpecificationFilter> specifications) {
        Condition filter = LISTINGS.STATUS.eq("ACTIVE");
        for (var spec : specifications) {
            var value = DSL.field("{0} ->> {1}", String.class, LISTINGS.ATTRIBUTES, DSL.val(spec.code()));
            if (spec.text() != null) {
                var match = spec.code().endsWith("_condition") || spec.code().equals("isbn")
                        ? value.equalIgnoreCase(spec.text()) : value.containsIgnoreCase(spec.text());
                filter = filter.and(match);
            } else if (spec.flag() != null) {
                filter = filter.and(value.eq(spec.flag().toString()));
            } else {
                // Guard the cast even if PostgreSQL evaluates this before the category condition.
                var number = DSL.field("case when jsonb_typeof({0} -> {1}) = 'number' then ({0} ->> {1})::numeric end",
                        BigDecimal.class, LISTINGS.ATTRIBUTES, DSL.val(spec.code()));
                if (spec.minimum() != null) filter = filter.and(number.ge(spec.minimum()));
                if (spec.maximum() != null) filter = filter.and(number.le(spec.maximum()));
            }
        }
        if (categoryId != null) {
            filter = filter.and(LISTINGS.CATEGORY_ID.in(dsl.select(CATEGORIES.ID).from(CATEGORIES)
                    .where(CATEGORIES.ID.eq(categoryId).or(CATEGORIES.PARENT_ID.eq(categoryId)))));
        }
        if (title != null && !title.isBlank()) filter = filter.and(LISTINGS.TITLE.containsIgnoreCase(title.strip()));
        if (minPrice != null) filter = filter.and(LISTINGS.PRICE.ge(minPrice));
        if (maxPrice != null) filter = filter.and(LISTINGS.PRICE.le(maxPrice));
        if (minPrice != null || maxPrice != null || sort == ListingSort.PRICE_ASC || sort == ListingSort.PRICE_DESC) {
            filter = filter.and(LISTINGS.CURRENCY.eq("RON")).and(LISTINGS.PRICE.isNotNull());
        }
        var order = switch (sort) {
            case NEWEST -> List.of(LISTINGS.CREATED_AT.desc(), LISTINGS.ID.desc());
            case OLDEST -> List.of(LISTINGS.CREATED_AT.asc(), LISTINGS.ID.asc());
            case PRICE_ASC -> List.of(LISTINGS.PRICE.asc(), LISTINGS.ID.desc());
            case PRICE_DESC -> List.of(LISTINGS.PRICE.desc(), LISTINGS.ID.desc());
        };
        return findAll(limit, offset, filter, order);
    }

    public List<ListingSimilarity.Item> candidates(ListingResponse source, int limit) {
        Condition sameIdentifier = DSL.falseCondition();
        for (String code : ListingSimilarity.IDENTIFIERS) {
            var value = source.attributes().get(code);
            if (value != null && value.isTextual()) {
                var stored = DSL.field("{0} ->> {1}", String.class, LISTINGS.ATTRIBUTES, DSL.val(code));
                sameIdentifier = sameIdentifier.or(stored.equalIgnoreCase(value.asText()));
            }
        }
        return dsl.select(LISTINGS.ID, LISTINGS.TITLE, LISTINGS.ATTRIBUTES).from(LISTINGS)
                .where(LISTINGS.ID.ne(source.id()), LISTINGS.CATEGORY_ID.eq(source.categoryId()),
                        LISTINGS.STATUS.eq("ACTIVE"))
                .orderBy(DSL.when(sameIdentifier, 1).otherwise(0).desc(), LISTINGS.CREATED_AT.desc(), LISTINGS.ID.desc())
                .limit(limit).fetch(row -> new ListingSimilarity.Item(row.value1(), row.value2(), attributes(row.value3())));
    }

    public Map<Long, ListingResponse> activeByIds(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        var rows = dsl.selectFrom(LISTINGS).where(LISTINGS.ID.in(ids), LISTINGS.STATUS.eq("ACTIVE")).fetch();
        return withDetails(rows).stream().collect(java.util.stream.Collectors.toMap(ListingResponse::id, row -> row));
    }

    public List<ListingSimilarity.Item> unseen(long user, long category) {
        return dsl.select(LISTINGS.ID, LISTINGS.TITLE, LISTINGS.ATTRIBUTES).from(LISTINGS)
                .where(LISTINGS.CATEGORY_ID.eq(category), LISTINGS.STATUS.eq("ACTIVE"), LISTINGS.SELLER_ID.ne(user),
                        LISTINGS.ID.notIn(dsl.select(FAVORITES.LISTING_ID).from(FAVORITES).where(FAVORITES.USER_ID.eq(user))),
                        LISTINGS.ID.notIn(dsl.select(VIEW_HISTORY.LISTING_ID).from(VIEW_HISTORY).where(VIEW_HISTORY.USER_ID.eq(user))))
                .orderBy(LISTINGS.CREATED_AT.desc(), LISTINGS.ID.desc()).limit(250)
                .fetch(row -> new ListingSimilarity.Item(row.value1(), row.value2(), attributes(row.value3())));
    }

    public void saveForecast(long listingId, LocalPricing.Result forecast, String version, long inferenceMicros) {
        dsl.insertInto(LOCAL_FORECASTS).set(LOCAL_FORECASTS.LISTING_ID, listingId)
                .set(LOCAL_FORECASTS.MODEL_VERSION, version)
                .set(LOCAL_FORECASTS.INFERENCE_US, inferenceMicros)
                .set(LOCAL_FORECASTS.SELLER_COUNT, forecast.sellers())
                .set(LOCAL_FORECASTS.PREDICTION, forecast.amount())
                .onConflict(LOCAL_FORECASTS.LISTING_ID).doUpdate()
                .set(LOCAL_FORECASTS.MODEL_VERSION, version)
                .set(LOCAL_FORECASTS.INFERENCE_US, inferenceMicros)
                .set(LOCAL_FORECASTS.SELLER_COUNT, forecast.sellers())
                .set(LOCAL_FORECASTS.PREDICTION, forecast.amount())
                .set(LOCAL_FORECASTS.PREDICTED_AT, OffsetDateTime.now()).execute();
    }

    public List<LocalPricing.Sale> sales(long category, ListingType type, String currency, long excludedSeller) {
        return dsl.select(LISTINGS.ID, LISTINGS.TITLE, LISTINGS.ATTRIBUTES, LISTINGS.FINAL_PRICE,
                        LISTINGS.SELLER_ID, LISTINGS.SOLD_AT).from(LISTINGS)
                .where(LISTINGS.CATEGORY_ID.eq(category), LISTINGS.CURRENCY.eq(currency), LISTINGS.LISTING_TYPE.eq(type.name()),
                        LISTINGS.FINAL_PRICE.isNotNull(), LISTINGS.SELLER_ID.ne(excludedSeller))
                .orderBy(LISTINGS.SOLD_AT.desc(), LISTINGS.ID.desc()).limit(500)
                .fetch(row -> new LocalPricing.Sale(
                        new ListingSimilarity.Item(row.value1(), row.value2(), attributes(row.value3())),
                        row.value4(), row.value5(), row.value6()));
    }

    public List<LocalPricing.Sale> askingPrices(long category, String currency, long excludedSeller) {
        return dsl.select(LISTINGS.ID, LISTINGS.TITLE, LISTINGS.ATTRIBUTES, LISTINGS.PRICE,
                        LISTINGS.SELLER_ID, LISTINGS.UPDATED_AT).from(LISTINGS)
                .where(LISTINGS.CATEGORY_ID.eq(category), LISTINGS.CURRENCY.eq(currency), LISTINGS.LISTING_TYPE.eq("FIXED_PRICE"),
                        LISTINGS.STATUS.eq("ACTIVE"), LISTINGS.SELLER_ID.ne(excludedSeller))
                .orderBy(LISTINGS.UPDATED_AT.desc(), LISTINGS.ID.desc()).limit(500)
                .fetch(row -> new LocalPricing.Sale(
                        new ListingSimilarity.Item(row.value1(), row.value2(), attributes(row.value3())),
                        row.value4(), row.value5(), row.value6()));
    }

    public List<ListingResponse> findBySeller(long sellerId, int limit, int offset) {
        return findAll(limit, offset, LISTINGS.SELLER_ID.eq(sellerId), List.of(LISTINGS.CREATED_AT.desc(), LISTINGS.ID.desc()));
    }

    public List<ListingResponse> sellerOffers(long sellerId, int limit, int offset) {
        return findAll(limit, offset, LISTINGS.SELLER_ID.eq(sellerId).and(LISTINGS.STATUS.eq("ACTIVE")),
                List.of(LISTINGS.CREATED_AT.desc(), LISTINGS.ID.desc()));
    }

    public boolean recordSale(long listingId, BigDecimal price) {
        return dsl.update(LISTINGS).set(LISTINGS.STATUS, "SOLD").set(LISTINGS.FINAL_PRICE, price)
                .set(LISTINGS.SOLD_AT, OffsetDateTime.now()).set(LISTINGS.UPDATED_AT, OffsetDateTime.now())
                .where(LISTINGS.ID.eq(listingId), LISTINGS.STATUS.eq("ACTIVE")).execute() == 1;
    }

    public List<ListingResponse> favorites(long userId, int limit, int offset) {
        var rows = dsl.select(LISTINGS.fields()).from(FAVORITES)
                .join(LISTINGS).on(LISTINGS.ID.eq(FAVORITES.LISTING_ID))
                .where(FAVORITES.USER_ID.eq(userId))
                .orderBy(FAVORITES.CREATED_AT.desc(), FAVORITES.LISTING_ID.desc())
                .limit(limit).offset(offset).fetchInto(LISTINGS);
        return withDetails(rows);
    }

    public List<Long> favoriteIds(long userId, List<Long> ids) {
        return dsl.select(FAVORITES.LISTING_ID).from(FAVORITES)
                .where(FAVORITES.USER_ID.eq(userId).and(FAVORITES.LISTING_ID.in(ids)))
                .fetch(FAVORITES.LISTING_ID);
    }

    public List<ListingResponse> history(long userId, int limit, int offset) {
        var rows = dsl.select(LISTINGS.fields()).from(VIEW_HISTORY)
                .join(LISTINGS).on(LISTINGS.ID.eq(VIEW_HISTORY.LISTING_ID))
                .where(VIEW_HISTORY.USER_ID.eq(userId))
                .orderBy(VIEW_HISTORY.VIEWED_AT.desc(), VIEW_HISTORY.LISTING_ID.desc())
                .limit(limit).offset(offset).fetchInto(LISTINGS);
        return withDetails(rows);
    }

    public void remember(long userId, long listingId, int capacity, java.time.ZoneId zone) {
        // Serialize simultaneous visits in different tabs for the same account.
        dsl.select(USERS.ID).from(USERS).where(USERS.ID.eq(userId)).forUpdate().fetchSingle();
        var now = OffsetDateTime.now(zone);
        var day = now.toLocalDate();
        var previous = dsl.select(VIEW_HISTORY.VIEWED_AT).from(VIEW_HISTORY)
                .where(VIEW_HISTORY.USER_ID.eq(userId), VIEW_HISTORY.LISTING_ID.eq(listingId))
                .fetchOne(VIEW_HISTORY.VIEWED_AT);
        if (previous == null || previous.isBefore(day.atStartOfDay(zone).toOffsetDateTime())) {
            dsl.insertInto(LISTING_DAILY_VIEWS, LISTING_DAILY_VIEWS.LISTING_ID,
                            LISTING_DAILY_VIEWS.VIEW_DATE, LISTING_DAILY_VIEWS.VIEWS)
                    .select(dsl.select(LISTINGS.ID, DSL.val(day), DSL.val(1)).from(LISTINGS)
                            .where(LISTINGS.ID.eq(listingId), LISTINGS.STATUS.eq("ACTIVE"), LISTINGS.SELLER_ID.ne(userId)))
                    .onConflict(LISTING_DAILY_VIEWS.LISTING_ID, LISTING_DAILY_VIEWS.VIEW_DATE).doUpdate()
                    .set(LISTING_DAILY_VIEWS.VIEWS, LISTING_DAILY_VIEWS.VIEWS.plus(1)).execute();
        }
        dsl.insertInto(VIEW_HISTORY).set(VIEW_HISTORY.USER_ID, userId).set(VIEW_HISTORY.LISTING_ID, listingId)
                .set(VIEW_HISTORY.VIEWED_AT, now)
                .onConflict(VIEW_HISTORY.USER_ID, VIEW_HISTORY.LISTING_ID).doUpdate()
                .set(VIEW_HISTORY.VIEWED_AT, DSL.excluded(VIEW_HISTORY.VIEWED_AT)).execute();
        var older = dsl.select(VIEW_HISTORY.LISTING_ID).from(VIEW_HISTORY).where(VIEW_HISTORY.USER_ID.eq(userId))
                .orderBy(VIEW_HISTORY.VIEWED_AT.desc(), VIEW_HISTORY.LISTING_ID.desc()).offset(capacity);
        dsl.deleteFrom(VIEW_HISTORY).where(VIEW_HISTORY.USER_ID.eq(userId)
                .and(VIEW_HISTORY.LISTING_ID.in(older))).execute();
    }

    public void forget(long userId, Long listingId) {
        var condition = VIEW_HISTORY.USER_ID.eq(userId);
        if (listingId != null) condition = condition.and(VIEW_HISTORY.LISTING_ID.eq(listingId));
        dsl.deleteFrom(VIEW_HISTORY).where(condition).execute();
    }

    public boolean lockForActivity(long listingId) {
        return dsl.select(LISTINGS.ID).from(LISTINGS).where(LISTINGS.ID.eq(listingId))
                .forShare().fetchOptional().isPresent();
    }

    public void saveFavorite(long userId, long listingId) {
        dsl.insertInto(FAVORITES).set(FAVORITES.USER_ID, userId).set(FAVORITES.LISTING_ID, listingId)
                .onConflictDoNothing().execute();
    }

    public void removeFavorite(long userId, long listingId) {
        dsl.deleteFrom(FAVORITES).where(FAVORITES.USER_ID.eq(userId)
                .and(FAVORITES.LISTING_ID.eq(listingId))).execute();
    }

    private List<ListingResponse> findAll(int limit, int offset, Condition filter, List<? extends SortField<?>> order) {
        var rows = dsl.selectFrom(LISTINGS).where(filter).orderBy(order)
                .limit(limit).offset(offset).fetch();
        return withDetails(rows);
    }

    private List<ListingResponse> withDetails(org.jooq.Result<ListingsRecord> rows) {
        if (rows.isEmpty()) return List.of();
        var positions = dsl.select(LISTING_IMAGES.LISTING_ID, LISTING_IMAGES.POSITION)
                .from(LISTING_IMAGES).where(LISTING_IMAGES.LISTING_ID.in(rows.getValues(LISTINGS.ID)))
                .orderBy(LISTING_IMAGES.POSITION).fetchGroups(LISTING_IMAGES.LISTING_ID, LISTING_IMAGES.POSITION);
        var startingPrices = dsl.select(AUCTIONS.LISTING_ID, AUCTIONS.STARTING_PRICE).from(AUCTIONS)
                .where(AUCTIONS.LISTING_ID.in(rows.getValues(LISTINGS.ID)))
                .fetchMap(AUCTIONS.LISTING_ID, AUCTIONS.STARTING_PRICE);
        return rows.map(row -> toResponse(row, positions.getOrDefault(row.getId(), List.of()), startingPrices.get(row.getId())));
    }

    public Optional<ListingResponse> findById(long id) {
        return dsl.selectFrom(LISTINGS).where(LISTINGS.ID.eq(id))
                .fetchOptional(row -> toResponse(row, imagePositions(id), dsl.select(AUCTIONS.STARTING_PRICE)
                        .from(AUCTIONS).where(AUCTIONS.LISTING_ID.eq(id)).fetchOne(AUCTIONS.STARTING_PRICE)));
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
                .where(LISTINGS.ID.eq(id).and(LISTINGS.SELLER_ID.eq(sellerId)), LISTINGS.STATUS.eq("ACTIVE"))
                .forUpdate().fetchOptional().isPresent();
    }

    public boolean deleteOwned(long id, long sellerId) {
        return dsl.deleteFrom(LISTINGS).where(LISTINGS.ID.eq(id), LISTINGS.SELLER_ID.eq(sellerId),
                LISTINGS.STATUS.eq("ACTIVE")).execute() == 1;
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
        if (replacement == null) return toResponse(row, imagePositions(id), null);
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
            return toResponse(row, java.util.stream.IntStream.range(0, images.size()).boxed().toList(), null);
    }

    private JSONB serialize(Map<String, JsonNode> attributes) {
        try {
            return JSONB.valueOf(objectMapper.writeValueAsString(attributes));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize listing attributes", exception);
        }
    }

    public record ConsoleComparable(Map<String, JsonNode> attributes, BigDecimal price) {}

    public List<BigDecimal> pcPartPrices(long categoryId, Long excludeId, String currency,
                                         Map<String, JsonNode> specs, int ageTolerance, int limit) {
        var required = new java.util.HashMap<>(specs);
        var age = required.remove("age_months");
        var attributes = org.jooq.impl.DSL.field("lower(({0} - 'age_months')::text)::jsonb", JSONB.class, LISTINGS.ATTRIBUTES);
        var expected = org.jooq.impl.DSL.field("lower({0}::text)::jsonb", JSONB.class,
                org.jooq.impl.DSL.val(serialize(required)));
        var ageMonths = org.jooq.impl.DSL.field("({0}->>'age_months')::int", Integer.class, LISTINGS.ATTRIBUTES);
        return dsl.select(LISTINGS.PRICE).from(LISTINGS)
                .where(LISTINGS.CATEGORY_ID.eq(categoryId), excludeId == null ? noCondition() : LISTINGS.ID.ne(excludeId),
                        LISTINGS.LISTING_TYPE.eq("FIXED_PRICE"), LISTINGS.STATUS.eq("ACTIVE"),
                        LISTINGS.CURRENCY.eq(currency), attributes.eq(expected),
                        age == null ? noCondition() : ageMonths.between(age.asInt() - ageTolerance, age.asInt() + ageTolerance))
                .orderBy(LISTINGS.CREATED_AT.desc(), LISTINGS.ID.desc()).limit(limit)
                .fetch(LISTINGS.PRICE);
    }

    public record BookComparable(String condition, BigDecimal price) {}
    public List<BookComparable> bookComparables(long categoryId, Long excludeId, String currency, String isbn) {
        var condition = org.jooq.impl.DSL.field("{0}->>'book_condition'", String.class, LISTINGS.ATTRIBUTES);
        var edition = org.jooq.impl.DSL.field("{0}->>'isbn'", String.class, LISTINGS.ATTRIBUTES);
        return dsl.select(condition, LISTINGS.PRICE).from(LISTINGS)
                .where(LISTINGS.CATEGORY_ID.eq(categoryId), excludeId == null ? noCondition() : LISTINGS.ID.ne(excludeId),
                        LISTINGS.LISTING_TYPE.eq("FIXED_PRICE"), LISTINGS.STATUS.eq("ACTIVE"),
                        LISTINGS.CURRENCY.eq(currency), edition.eq(isbn), condition.isNotNull())
                .orderBy(LISTINGS.CREATED_AT.desc(), LISTINGS.ID.desc())
                .fetch(row -> new BookComparable(row.value1(), row.value2()));
    }

    public List<ConsoleComparable> consoleComparables(long categoryId, Long excludeId, String currency, String model) {
        return dsl.select(LISTINGS.ATTRIBUTES, LISTINGS.PRICE).from(LISTINGS)
                .where(LISTINGS.CATEGORY_ID.eq(categoryId), excludeId == null ? noCondition() : LISTINGS.ID.ne(excludeId),
                        LISTINGS.LISTING_TYPE.eq("FIXED_PRICE"), LISTINGS.STATUS.eq("ACTIVE"),
                        LISTINGS.CURRENCY.eq(currency),
                        org.jooq.impl.DSL.field("trim({0}->>'console_model')", String.class, LISTINGS.ATTRIBUTES).equalIgnoreCase(model))
                .orderBy(LISTINGS.CREATED_AT.desc(), LISTINGS.ID.desc()).fetch(row -> {
                    try {
                        return new ConsoleComparable(objectMapper.readValue(row.value1().data(), new TypeReference<>() {}), row.value2());
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("Invalid stored console attributes", e);
                    }
                });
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

    private Map<String, JsonNode> attributes(JSONB stored) {
        try {
            return objectMapper.readValue(stored.data(), new TypeReference<>() {});
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not read listing attributes", exception);
        }
    }

    private ListingResponse toResponse(ListingsRecord row, List<Integer> positions, BigDecimal auctionStartingPrice) {
        return new ListingResponse(row.getId(), row.getSellerId(), row.getCategoryId(), row.getTitle(),
                row.getDescription(), ListingType.valueOf(row.getListingType()), row.getPrice(), auctionStartingPrice, row.getCurrency(),
                row.getStatus(), attributes(row.getAttributes()), row.getCreatedAt(), row.getUpdatedAt(),
                positions.stream().map(position -> "/api/v1/listings/" + row.getId() + "/images/" + position).toList());
    }
}
