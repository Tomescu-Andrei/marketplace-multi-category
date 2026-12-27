package com.marketplace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static com.marketplace.jooq.Tables.CATEGORIES;
import static com.marketplace.jooq.Tables.LISTINGS;
import static com.marketplace.jooq.Tables.USERS;
import static com.marketplace.jooq.Tables.LOCAL_FORECASTS;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
@AutoConfigureMockMvc
@DirtiesContext
@Testcontainers
@WithMockUser(username = "seller@marketplace.test")
class ValuationPreviewTests {
    @Container
    static final PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", database::getJdbcUrl);
        registry.add("spring.datasource.username", database::getUsername);
        registry.add("spring.datasource.password", database::getPassword);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired DSLContext dsl;

    @Test
    @org.springframework.transaction.annotation.Transactional
    void calibratesHddInRonAgainstActualSalesAcrossConfigurations() throws Exception {
        var disk = draft("hdds");
        var specs = disk.putObject("attributes").put("brand", "Western Digital").put("part_model", "Blue")
                .put("part_condition", "Bună").put("capacity_gb", 2000).put("drive_format", "3.5")
                .put("drive_interface", "SATA 6.0 Gb/s").put("rpm", 5400);
        for (int i = 0; i < 5; i++) {
            long seller = dsl.insertInto(USERS).set(USERS.USERNAME, "disks" + i).set(USERS.EMAIL, "disks" + i + "@marketplace.test")
                    .set(USERS.DISPLAY_NAME, "Test").returning().fetchSingle().getId();
            long id = publish(disk, 230);
            dsl.update(LISTINGS).set(LISTINGS.SELLER_ID, seller).set(LISTINGS.STATUS, "SOLD")
                    .set(LISTINGS.FINAL_PRICE, java.math.BigDecimal.valueOf(200))
                    .set(LISTINGS.SOLD_AT, java.time.OffsetDateTime.now().minusDays(7))
                    .where(LISTINGS.ID.eq(id)).execute();
        }
        specs.put("part_model", "Caviar Black").put("rpm", 7200);
        var request = mapper.createObjectNode().put("title", "Test").put("listingType", "FIXED_PRICE");
        request.set("draft", disk);
        // 200 RON × exp(log(7200 / 5400) × 0.17192932721639273 / 0.15382959452103767).
        preview("local", request).andExpect(status().isOk()).andExpect(jsonPath("$.basis").value("CALIBRATED_SALES"))
                .andExpect(jsonPath("$.amount").value(275.85)).andExpect(jsonPath("$.sellerCount").value(5));
        long id = publish(disk, 350);
        var saved = dsl.selectFrom(LOCAL_FORECASTS).where(LOCAL_FORECASTS.LISTING_ID.eq(id)).fetchSingle();
        assertThat(saved.getModelVersion()).isEqualTo("pc-ron-ratio-v1");
        assertThat(saved.getPrediction()).isEqualByComparingTo("275.85");
        specs.put("part_condition", "Uzată");
        preview("local", request).andExpect(jsonPath("$.amount").doesNotExist());
        disk.put("currency", "EUR");
        specs.put("part_condition", "Bună");
        preview("local", request).andExpect(jsonPath("$.amount").doesNotExist());
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void priceInLeiExcludesOtherCurrenciesAndDoesNotPoolSellersAcrossSources() throws Exception {
        var phone = draft("smartphones");
        phone.putObject("attributes").put("brand", "Samsung").put("model", "S23")
                .put("item_condition", "Bună").put("storage_gb", 256);
        var request = mapper.createObjectNode().put("title", "Test").put("listingType", "FIXED_PRICE");
        request.set("draft", phone);
        for (int i = 0; i < 4; i++) {
            long seller = dsl.insertInto(USERS).set(USERS.USERNAME, "test" + i).set(USERS.EMAIL, "test" + i + "@marketplace.test")
                    .set(USERS.DISPLAY_NAME, "Test").returning().fetchSingle().getId();
            long id = publish(phone, i == 0 ? 10000 : 1500);
            dsl.update(LISTINGS).set(LISTINGS.SELLER_ID, seller).set(LISTINGS.CURRENCY, i == 0 ? "EUR" : "RON")
                    .where(LISTINGS.ID.eq(id)).execute();
            if (i == 2) preview("local", request).andExpect(jsonPath("$.basis").value("INSUFFICIENT_DATA"))
                    .andExpect(jsonPath("$.sellerCount").value(2));
        }
        int before = dsl.fetchCount(LOCAL_FORECASTS);
        preview("local", request).andExpect(status().isOk()).andExpect(jsonPath("$.basis").value("ASKING"))
                .andExpect(jsonPath("$.amount").value(1500)).andExpect(jsonPath("$.lowerQuartile").value(1500))
                .andExpect(jsonPath("$.matchingAttributes").isNotEmpty());
        assertThat(dsl.fetchCount(LOCAL_FORECASTS)).isEqualTo(before);
        request.put("listingType", "AUCTION");
        preview("local", request).andExpect(jsonPath("$.amount").doesNotExist());
        request.put("listingType", "FIXED_PRICE");
        long mine = publish(phone, 1420);
        mvc.perform(post("/api/v1/listings/" + mine + "/sold").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"finalPrice\":1400}"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/admin/ai")).andExpect(status().isForbidden());
        dsl.update(USERS).set(USERS.AI_ADMIN, true).where(USERS.EMAIL.eq("seller@marketplace.test")).execute();
        mvc.perform(get("/api/v1/admin/ai")).andExpect(status().isOk())
                .andExpect(jsonPath("$.experiments").isNotEmpty())
                .andExpect(jsonPath("$.segments[0].version").value("asking-knn-v2"))
                .andExpect(jsonPath("$.segments[0].mae").value(100))
                .andExpect(jsonPath("$.segments[0].p95Micros").isNumber())
                .andExpect(jsonPath("$.recent[0].actual").value(1400));
    }

    private ObjectNode draft(String slug) {
        var category = dsl.select(CATEGORIES.ID).from(CATEGORIES)
                .where(CATEGORIES.SLUG.eq(slug)).fetchSingle().value1();
        return mapper.createObjectNode().put("categoryId", category).put("currency", "RON");
    }

    private long publish(ObjectNode draft, int price) throws Exception {
        var body = draft.deepCopy().put("title", "Test").put("description", "Details")
                .put("listingType", "FIXED_PRICE").put("price", price);
        var response = mvc.perform(post("/api/v1/listings").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isCreated()).andReturn().getResponse();
        return mapper.readTree(response.getContentAsByteArray()).get("id").asLong();
    }

    private ResultActions preview(String type, ObjectNode draft) throws Exception {
        return mvc.perform(post("/api/v1/valuations/" + type + "/preview").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(draft.toString()));
    }

    @Test
    void bookPreviewMatchesIsbn10To13AndExcludesTheEditedListingWithoutSaving() throws Exception {
        var book = draft("books");
        var attributes = book.putObject("attributes").put("isbn", "9789735050597")
                .put("book_condition", "Bună").put("author", "Autor");
        for (int price : new int[]{20, 30, 40}) publish(book, price);
        long edited = publish(book, 900);
        int before = dsl.fetchCount(LISTINGS);
        book.put("listingId", edited);
        attributes.remove("author");
        attributes.put("isbn", "973-50-5059-5");
        preview("book", book).andExpect(status().isOk())
                .andExpect(jsonPath("$.comparableCount").value(3))
                .andExpect(jsonPath("$.amount").value(30))
                .andExpect(jsonPath("$.status").value("LOCAL_ASKING_PRICES"));
        attributes.put("isbn", "9789735050598");
        preview("book", book).andExpect(status().isBadRequest());
        assertThat(dsl.fetchCount(LISTINGS)).isEqualTo(before);
        assertThat(dsl.select(LISTINGS.PRICE).from(LISTINGS).where(LISTINGS.ID.eq(edited)).fetchSingle().value1())
                .isEqualByComparingTo("900");
    }

    @Test
    void consoleUsesTheGuideUntilThreeLocalComparablesAreAvailable() throws Exception {
        var console = draft("game-consoles");
        var attributes = console.putObject("attributes").put("console_model", "PS5 Disc")
                .put("console_condition", "Bună").put("original_packaging", false).put("controller_count", 0);
        preview("console", console).andExpect(status().isOk())
                .andExpect(jsonPath("$.basis").value("US_LOOSE_GUIDE"))
                .andExpect(jsonPath("$.currency").value("USD"));
        for (int price : new int[]{1000, 1200, 1400}) publish(console, price);
        long edited = publish(console, 9900);
        int before = dsl.fetchCount(LISTINGS);
        console.put("listingId", edited);
        preview("console", console).andExpect(status().isOk())
                .andExpect(jsonPath("$.basis").value("LOCAL_ASKING_PRICES"))
                .andExpect(jsonPath("$.currency").value("RON"))
                .andExpect(jsonPath("$.amount").value(1200))
                .andExpect(jsonPath("$.comparableCount").value(3));
        preview("book", console).andExpect(status().isNotFound());
        attributes.put("controller_count", 17);
        preview("console", console).andExpect(status().isBadRequest());
        assertThat(dsl.fetchCount(LISTINGS)).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(strings = {"book", "console"})
    @WithAnonymousUser
    void previewsArePrivate(String type) throws Exception {
        preview(type, mapper.createObjectNode()).andExpect(status().isUnauthorized());
    }
}
