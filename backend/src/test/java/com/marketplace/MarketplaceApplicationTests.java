package com.marketplace;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.jooq.DSLContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.util.List;
import java.sql.SQLException;
import java.math.BigDecimal;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static com.marketplace.jooq.Tables.LISTINGS;
import static com.marketplace.jooq.Tables.CATEGORIES;
import static com.marketplace.jooq.Tables.USERS;
import static com.marketplace.jooq.Tables.AUCTIONS;
import static com.marketplace.jooq.Tables.BIDS;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@AutoConfigureMockMvc
@ActiveProfiles("local")
@WithMockUser(username = "seller@marketplace.test")
class MarketplaceApplicationTests {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("marketplace_test");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private DataSource dataSource;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private Flyway flyway;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private com.marketplace.service.AuctionService auctionService;

    @BeforeEach
    void clearListings() {
        dsl.deleteFrom(AUCTIONS).execute();
        dsl.deleteFrom(LISTINGS).execute();
    }

    private static final String VALID_LISTING = """
            {"categoryId":1,"title":"Used laptop","description":"Working laptop",
             "listingType":"FIXED_PRICE","price":1250.50,"currency":"RON",
             "attributes":{"brand":"Lenovo","year":2022,"original_packaging":false}}
            """;

    @Test
    void healthChecksDatabaseWithoutExposingDetails() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void applicationConnectsToPostgres() throws SQLException {
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT current_database()")) {
            assertThat(connection.isValid(5)).isTrue();
            assertThat(result.next()).isTrue();
            assertThat(result.getString(1)).isEqualTo("marketplace_test");
        }
    }

    @Test
    void migrationsRunOnCleanPostgresAndCanBeValidatedAgain() {
        flyway.validate();
        assertThat(flyway.info().applied()).hasSize(18);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }

    @Test
    void consoleUsesGuideThenThreeLocalComparablesExcludingItsOwnPrice() throws Exception {
        long category = dsl.select(com.marketplace.jooq.Tables.CATEGORIES.ID)
                .from(com.marketplace.jooq.Tables.CATEGORIES)
                .where(com.marketplace.jooq.Tables.CATEGORIES.SLUG.eq("game-consoles")).fetchSingle().value1();
        var body = (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(VALID_LISTING);
        body.put("categoryId", category).put("price", 9000);
        body.putObject("attributes").put("console_model", "PS5 Disc").put("console_condition", "Bună")
                .put("controller_count", 1).put("original_packaging", true);
        var result = mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString())).andExpect(status().isCreated()).andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
        String path = "/api/v1/valuations/console/" + id;
        mvc.perform(post(path).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.basis").value("US_LOOSE_GUIDE")).andExpect(jsonPath("$.currency").value("USD"));
        for (int price : List.of(1800, 2000, 2200)) {
            body.put("price", price);
            mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(body.toString())).andExpect(status().isCreated());
        }
        mvc.perform(post(path).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("RON")).andExpect(jsonPath("$.amount").value(2000.0))
                .andExpect(jsonPath("$.comparableCount").value(3));
    }

    @Test
    @WithAnonymousUser
    void bookLookupRequiresAuthentication() throws Exception {
        mvc.perform(get("/api/v1/products/books/9789735050597")).andExpect(status().isUnauthorized());
    }

    @Test
    void bookLookupRejectsInvalidChecksumBeforeCallingProvider() throws Exception {
        mvc.perform(get("/api/v1/products/books/9789735050598")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("isbn"));
    }

    @Test
    void bookMetadataIsValidatedAndSavedWithoutCallingProvider() throws Exception {
        var body = (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(VALID_LISTING);
        body.put("categoryId", 2).put("title", "Solenoid");
        var attrs = body.putObject("attributes").put("author", "Mircea Cărtărescu")
                .put("isbn", "9735050595").put("publisher", "Humanitas").put("publication_year", 2015)
                .put("language", "Română").put("page_count", 840);
        var result = mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body.toString())).andExpect(status().isCreated()).andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(get("/api/v1/listings/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.attributes.isbn").value("9789735050597"))
                .andExpect(jsonPath("$.attributes.publication_year").value(2015))
                .andExpect(jsonPath("$.attributes.publisher").value("Humanitas"))
                .andExpect(jsonPath("$.attributes.language").value("Română"))
                .andExpect(jsonPath("$.attributes.page_count").value(840));
        attrs.put("page_count", 12.5);
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("attributes.page_count"));
    }

    @Test
    void bookEstimateMatchesEditionsAndExcludesTheSubjectPrice() throws Exception {
        var body = (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(VALID_LISTING);
        body.put("categoryId", 2).put("title", "Test book").put("price", 999);
        var attrs = body.putObject("attributes").put("author", "Author");
        var created = mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body.toString())).andExpect(status().isCreated()).andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();
        String path = "/api/v1/valuations/book/" + id;
        mvc.perform(post(path).with(csrf())).andExpect(jsonPath("$.status").value("MISSING_ATTRIBUTES"));
        attrs.put("isbn","0-306-40615-2").put("book_condition","Bună");
        mvc.perform(put("/api/v1/listings/" + id).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.attributes.isbn").value("9780306406157"));
        mvc.perform(post(path).with(csrf())).andExpect(jsonPath("$.comparableCount").value(0));
        for (int price : List.of(20,30,40)) {
            body.put("price",price);
            attrs.put("isbn","9780306406157");
            mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(body.toString())).andExpect(status().isCreated());
        }
        mvc.perform(post(path).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(30.0)).andExpect(jsonPath("$.currency").value("RON"));
    }

    @Test
    void catalogLookupReturnsDistinctSpecificationsWithoutPrices() throws Exception {
        mvc.perform(get("/api/v1/products/pc-parts/processors").param("q", "7800x3d"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].attributes.part_model").value("Ryzen 7 7800X3D"))
                .andExpect(jsonPath("$[0].attributes.base_clock_ghz").value(4.2))
                .andExpect(jsonPath("$[0].attributes.price").doesNotExist());
        mvc.perform(get("/api/v1/products/pc-parts/ssds").param("q", "P3 Plus"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[1].attributes.capacity_gb").isNumber());
        mvc.perform(get("/api/v1/products/pc-parts/ssds").param("q", " "))
                .andExpect(status().isBadRequest());
    }

    @Test
    void previewsBeforePublicationAndFiltersByConditionAndAgeWithoutWriting() throws Exception {
        var gpu = pcPart("graphics-cards");
        var attrs = gpu.putObject("attributes").put("brand", "Sapphire")
                .put("gpu_model", "RX 9060 XT 16 GB").put("part_condition", "Bună");
        var draft = objectMapper.createObjectNode().put("categoryId", gpu.get("categoryId").asLong())
                .put("currency", "RON");
        draft.set("attributes", attrs);
        var path = "/api/v1/valuations/pc-part/preview";
        mvc.perform(post(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(draft.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.catalogRon").value(1820.58))
                .andExpect(jsonPath("$.exchangeRateDate").value("2025-07-23"))
                .andExpect(jsonPath("$.catalogLowRon").value(org.hamcrest.Matchers.lessThan(1820.58)))
                .andExpect(jsonPath("$.catalogHighRon").value(org.hamcrest.Matchers.greaterThan(1820.58)))
                .andExpect(jsonPath("$.localLow").doesNotExist());
        assertThat(dsl.fetchCount(LISTINGS)).isZero();
        publishPart(gpu);
        for (int months : List.of(6, 12, 18, 19)) {
            attrs.put("age_months", months);
            publishPart(gpu.put("price", months * 100));
        }
        for (int months : List.of(24, 25)) {
            attrs.put("age_months", months);
            publishPart(gpu.put("price", 750));
        }
        attrs.put("age_months", 12);
        attrs.put("part_condition", "Ca nouă");
        for (int price : List.of(1400, 1500, 1600)) publishPart(gpu.put("price", price));
        attrs.put("part_condition", "Bună");
        draft.put("listingId", publishPart(gpu.put("price", 9000)));
        mvc.perform(post(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(draft.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.comparableCount").value(3))
                .andExpect(jsonPath("$.localLow").value(900.0)).andExpect(jsonPath("$.localMedian").value(1200.0))
                .andExpect(jsonPath("$.localHigh").value(1500.0))
                .andExpect(jsonPath("$.otherCondition.condition").value("Ca nouă"))
                .andExpect(jsonPath("$.otherCondition.median").value(1500.0))
                .andExpect(jsonPath("$.older.ageMonths").value(24))
                .andExpect(jsonPath("$.older.comparableCount").value(3))
                .andExpect(jsonPath("$.older.median").value(750.0));
        attrs.put("part_condition", "Uzată");
        mvc.perform(post(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(draft.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.comparableCount").value(0));
        attrs.put("age_months", -1);
        mvc.perform(post(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(draft.toString()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("attributes.age_months"));
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(draft.toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    void pcPartCatalogMatchesPythonAndKeepsLocalComparisonsSeparate() throws Exception {
        var gpu = pcPart("graphics-cards");
        var attrs = gpu.putObject("attributes").put("brand", "Sapphire")
                .put("gpu_model", "RX 9060 XT 16 GB").put("part_condition", "Bună");
        mvc.perform(get("/api/v1/categories/" + gpu.get("categoryId").asLong()))
                .andExpect(jsonPath("$.suggestions.gpu_model").value(org.hamcrest.Matchers.hasItem("RX 9060 XT 16 GB")));
        String path = "/api/v1/valuations/pc-part/" + publishPart(gpu);
        mvc.perform(post(path).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.catalogUsd").value(421.15))
                .andExpect(jsonPath("$.baseUsd").isNumber())
                .andExpect(jsonPath("$.factors.length()").value(2))
                .andExpect(jsonPath("$.factors[*].code").value(org.hamcrest.Matchers.containsInAnyOrder("brand", "gpu_model")))
                .andExpect(jsonPath("$.localMedian").doesNotExist())
                .andExpect(jsonPath("$.comparableCount").value(0));
        publishPart(gpu.put("currency", "EUR"));
        gpu.put("currency", "RON");
        attrs.put("part_condition", "Uzată");
        publishPart(gpu);
        attrs.put("part_condition", "Bună").put("brand", " sapphire ");
        for (int price : List.of(1000, 1100)) publishPart(gpu.put("price", price));
        mvc.perform(post(path).with(csrf())).andExpect(jsonPath("$.comparableCount").value(2))
                .andExpect(jsonPath("$.localMedian").doesNotExist());
        for (int price : List.of(1200, 9000)) publishPart(gpu.put("price", price));
        mvc.perform(post(path).with(csrf())).andExpect(jsonPath("$.catalogUsd").value(421.15))
                .andExpect(jsonPath("$.currency").value("RON")).andExpect(jsonPath("$.localMedian").value(1150.0))
                .andExpect(jsonPath("$.comparableCount").value(4));
        for (int price : List.of(1300, 1400)) publishPart(gpu.put("price", price));
        mvc.perform(post(path).with(csrf())).andExpect(jsonPath("$.comparableCount").value(5))
                .andExpect(jsonPath("$.localMedian").value(1300.0));
        attrs.put("gpu_model", "Model necunoscut");
        mvc.perform(post("/api/v1/valuations/pc-part/" + publishPart(gpu)).with(csrf()))
                .andExpect(jsonPath("$.baseUsd").doesNotExist()).andExpect(jsonPath("$.factors").isEmpty())
                .andExpect(jsonPath("$.catalogUsd").doesNotExist()).andExpect(jsonPath("$.comparableCount").value(0));
    }

    @Test
    void monitorAndRamPredictionsMatchPythonAndRejectInvalidInputs() throws Exception {
        var monitor = pcPart("monitors");
        monitor.putObject("attributes").put("brand", "KOORUI").put("screen_inches", 24)
                .put("width_px", 1920).put("height_px", 1080).put("refresh_hz", 165)
                .put("panel_type", "IPS").put("part_condition", "Ca nouă");
        mvc.perform(post("/api/v1/valuations/pc-part/" + publishPart(monitor)).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.catalogUsd").value(154.78));
        var ram = pcPart("ram");
        var attrs = ram.putObject("attributes").put("brand", "G.Skill").put("ddr_type", "DDR5")
                .put("speed_mts", 6000).put("modules", 2).put("module_gb", 16).put("part_condition", "Nouă");
        mvc.perform(post("/api/v1/valuations/pc-part/" + publishPart(ram)).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.catalogUsd").value(126.53))
                .andExpect(jsonPath("$.modelVersion").value("ram-xgb-v1"));
        for (double invalid : List.of(0.0, -1.0, 1.5)) {
            attrs.put("modules", invalid);
            mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(ram.toString())).andExpect(status().isBadRequest());
        }
        attrs.put("modules", 2).put("part_condition", "invalid");
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(ram.toString())).andExpect(status().isBadRequest());
        var laptop = (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(VALID_LISTING);
        mvc.perform(post("/api/v1/valuations/pc-part/" + publishPart(laptop)).with(csrf()))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @CsvSource({"processors,275.95,core_count", "motherboards,178.00,memory_slots",
            "ssds,106.34,capacity_gb", "hdds,123.41,rpm"})
    void newPartListingsUseSpecificationsForAiAndExactModelForLocalPrices(
            String slug, double catalogUsd, String integerField) throws Exception {
        var body = pcPart(slug);
        var attrs = body.putObject("attributes").put("part_condition", "Bună");
        switch (slug) {
            case "processors" -> attrs.put("brand", "AMD").put("part_model", "Ryzen 7 7800X3D")
                    .put("microarchitecture", "Zen 4").put("core_count", 8).put("base_clock_ghz", 4.2).put("tdp_w", 120);
            case "motherboards" -> attrs.put("brand", "Asus").put("part_model", "PRIME B550M-A WIFI II")
                    .put("socket", "AM4").put("chipset", "B550").put("board_format", "Micro ATX")
                    .put("memory_slots", 4).put("max_memory_gb", 128);
            case "ssds" -> attrs.put("brand", "Crucial").put("part_model", "P3 Plus")
                    .put("capacity_gb", 2000).put("drive_format", "M.2-2280").put("drive_interface", "M.2 PCIe 4.0 X4");
            case "hdds" -> attrs.put("brand", "Western Digital").put("part_model", "Caviar Black")
                    .put("capacity_gb", 2000).put("drive_format", "3.5").put("drive_interface", "SATA 6.0 Gb/s")
                    .put("rpm", 7200);
        }
        String path = "/api/v1/valuations/pc-part/" + publishPart(body);
        for (int price : List.of(400, 500, 600)) publishPart(body.put("price", price));
        attrs.put("part_model", "Alt model");
        publishPart(body.put("price", 9000));
        mvc.perform(post(path).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.catalogUsd").value(catalogUsd))
                .andExpect(jsonPath("$.localMedian").value(500.0))
                .andExpect(jsonPath("$.comparableCount").value(3));
        attrs.put(integerField, 1.5);
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("attributes." + integerField));
    }

    private com.fasterxml.jackson.databind.node.ObjectNode pcPart(String slug) throws Exception {
        var body = (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(VALID_LISTING);
        return body.put("categoryId", dsl.select(CATEGORIES.ID).from(CATEGORIES)
                .where(CATEGORIES.SLUG.eq(slug)).fetchSingle().value1()).put("title", slug);
    }

    private long publishPart(com.fasterxml.jackson.databind.node.ObjectNode body) throws Exception {
        var result = mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body.toString())).andExpect(status().isCreated()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsByteArray()).get("id").asLong();
    }

    @Test
    void filtersTypedSpecificationsBeforePagination() throws Exception {
        long id = publishTestListing(VALID_LISTING);
        publishTestListing(VALID_LISTING.replace("2022", "2017"));
        publishTestListing(VALID_LISTING.replace("false", "true"));
        publishTestListing(VALID_LISTING.replace("Lenovo", "Acer"));
        mvc.perform(get("/api/v1/listings?categoryId=1&spec.brand=NoVo&minSpec.year=2022&maxSpec.year=2022"
                + "&spec.original_packaging=false&q=laptop&minPrice=20&sort=PRICE_ASC&limit=1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(get("/api/v1/listings?categoryId=1&spec.year=2022&spec.original_packaging=true"))
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/v1/listings?categoryId=1&spec.brand=Len_vo"))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"spec.brand=X", "categoryId=1&spec.author=X", "categoryId=1&minSpec.brand=3",
            "categoryId=1&minSpec.year=2025&maxSpec.year=2019", "categoryId=1&spec.year=bad",
            "categoryId=1&spec.original_packaging=no", "categoryId=1&spec.brand=A&spec.brand=B"})
    void rejectsUnsupportedFilters(String query) throws Exception {
        mvc.perform(get("/api/v1/listings?" + query)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_LISTING"));
    }

    @Test
    void ranksRelatedActiveListingsByContentAndNormalizesIsbnSearch() throws Exception {
        String book = """
                {"categoryId":2,"title":"Solenoid","description":"Carte","listingType":"FIXED_PRICE",
                 "price":35,"currency":"RON","attributes":{"isbn":"9789735050597","author":"Mircea Cărtărescu"}}
                """;
        long source = publishTestListing(book);
        long match = publishTestListing(book.replace("Solenoid", "Solenoid Humanitas"));
        long other = publishTestListing(book.replace("Solenoid", "Altă carte").replace("\"isbn\":\"9789735050597\",", ""));
        long closed = publishTestListing(book);
        dsl.update(LISTINGS).set(LISTINGS.STATUS, "CLOSED").where(LISTINGS.ID.eq(closed)).execute();
        publishTestListing(VALID_LISTING.replace("Used laptop", "Solenoid"));
        mvc.perform(get("/api/v1/listings/" + source + "/similar")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].listing.id").value(match))
                .andExpect(jsonPath("$[0].matchingAttributes[0]").value("isbn"))
                .andExpect(jsonPath("$[1].listing.id").value(other));
        mvc.perform(get("/api/v1/listings?categoryId=2&spec.isbn=9735050595"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[*].id").value(org.hamcrest.Matchers.containsInAnyOrder((int)source, (int)match)));
        mvc.perform(get("/api/v1/listings/999999999/similar")).andExpect(status().isNotFound());
    }

    @Test
    void newestVisitEvictsOnlyTheOldestOfOneHundredPreviousViews() throws Exception {
        long newest = publishTestListing(VALID_LISTING);
        dsl.execute("""
                with copies as (
                    insert into listings (seller_id, category_id, title, description, listing_type, price, currency, attributes)
                    select seller_id, category_id, 'Copy ' || n, description, listing_type, price, currency, attributes
                    from listings cross join generate_series(1, 100) n where id = ?
                    returning id, seller_id, title
                )
                insert into view_history (user_id, listing_id, viewed_at)
                select seller_id, id, now() - substring(title from 6)::int * interval '1 minute' from copies
                """, newest);
        mvc.perform(put("/api/v1/history/" + newest).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/history?limit=100")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(100)).andExpect(jsonPath("$[0].id").value(newest))
                .andExpect(jsonPath("$[99].title").value("Copy 99"));
        mvc.perform(get("/api/v1/history?offset=100")).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void recordsRecentViewsPrivatelyAndSupportsIndividualAndBulkRemoval() throws Exception {
        String path = "/api/v1/history";
        String viewer = newBidder();
        long first = publishTestListing(VALID_LISTING);
        long second = publishTestListing(VALID_LISTING);
        mvc.perform(get("/api/v1/listings/" + first).with(user(viewer))).andExpect(status().isOk());
        mvc.perform(get(path).with(user(viewer))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(put(path + "/" + first).with(user(viewer))).andExpect(status().isForbidden());
        for (long id : List.of(first, second, first)) {
            mvc.perform(put(path + "/" + id).with(user(viewer)).with(csrf())).andExpect(status().isNoContent());
        }
        mvc.perform(get(path)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(delete(path).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(path).with(user(viewer))).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(first)).andExpect(jsonPath("$[1].id").value(second));
        mvc.perform(delete(path + "/" + first).with(user(viewer)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(path).with(user(viewer))).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(delete(path).with(user(viewer)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(path).with(user(viewer))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/listings/" + second)).andExpect(status().isOk());
        mvc.perform(put(path + "/999999999").with(csrf())).andExpect(status().isNotFound());
    }

    private long publishTestListing(String json) throws Exception {
        var result = mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json)).andExpect(status().isCreated()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsByteArray()).get("id").asLong();
    }

    @Test
    void categoriesContainTheirAttributeDefinitions() throws Exception {
        mvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(73))
                .andExpect(jsonPath("$[0].slug").value("electronics"));
        mvc.perform(get("/api/v1/categories/1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.attributes.length()").value(3))
                .andExpect(jsonPath("$.attributes[0].code").value("brand"))
                .andExpect(jsonPath("$.attributes[0].required").value(true));
    }

    private long categoryId(String slug) {
        return dsl.select(CATEGORIES.ID).from(CATEGORIES).where(CATEGORIES.SLUG.eq(slug)).fetchSingle().value1();
    }

    @Test
    void catalogGroupsAggregateOnlyTheirChildrenAndExposeSharedFilters() throws Exception {
        var groups = dsl.select(CATEGORIES.ID).from(CATEGORIES).where(CATEGORIES.PARENT_ID.isNull()).fetch(CATEGORIES.ID);
        assertThat(groups).hasSize(12);
        assertThat(dsl.fetchCount(CATEGORIES, CATEGORIES.PARENT_ID.in(groups))).isEqualTo(61);

        long mobile = categoryId("mobile");
        long phone = categoryId("smartphones");
        mvc.perform(get("/api/v1/categories/" + phone))
                .andExpect(jsonPath("$.parentId").value(mobile))
                .andExpect(jsonPath("$.suggestions.item_condition").value(org.hamcrest.Matchers.hasItem("Bună")));
        var body = (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(VALID_LISTING);
        body.put("categoryId", phone);
        body.putObject("attributes").put("brand", " Samsung ").put("model", "S23").put("item_condition", "Bună")
                .put("storage_gb", 256).put("supports_5g", true).put("battery_health", 95);
        long id = publishTestListing(body.toString());
        publishTestListing(body.put("categoryId", categoryId("tablets")).toString());
        publishTestListing(VALID_LISTING);
        body.put("categoryId", categoryId("laptops"));
        body.putObject("attributes").put("brand", "Samsung").put("model", "Book").put("item_condition", "Bună");
        publishTestListing(body.toString());

        mvc.perform(get("/api/v1/listings?categoryId=" + mobile + "&spec.brand=samsung"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/v1/listings?categoryId=" + mobile + "&spec.supports_5g=true"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/listings?categoryId=" + phone + "&spec.supports_5g=true&minSpec.storage_gb=256"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].attributes.brand").value("Samsung"))
                .andExpect(jsonPath("$[0].attributes.battery_health").value(95));
        mvc.perform(get("/api/v1/home"))
                .andExpect(jsonPath("$.categories[?(@.slug == 'mobile')].active").value(org.hamcrest.Matchers.contains(3)))
                .andExpect(jsonPath("$.categories[?(@.slug == 'smartphones')].active").value(org.hamcrest.Matchers.contains(1)));
    }

    @Test
    void rejectsPublishingUnderGroupOrWithInvalidDeviceAttributes() throws Exception {
        var body = (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(VALID_LISTING);
        body.put("categoryId", categoryId("mobile"));
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("categoryId"));
        body.put("categoryId", categoryId("smartphones"));
        var attrs = body.putObject("attributes").put("brand", "Samsung").put("item_condition", "Bună");
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("attributes.model"));
        attrs.put("model", "S23").put("battery_health", 101);
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("attributes.battery_health"));
        attrs.put("battery_health", 90).put("item_condition", "other");
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("attributes.item_condition"));
        assertThat(dsl.fetchCount(LISTINGS)).isZero();
    }

    @Test
    void createsPersistsAndRetrievesListing() throws Exception {
        var response = mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(VALID_LISTING))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sellerId").value(1))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.price").value(1250.50))
                .andExpect(jsonPath("$.attributes.brand").value("Lenovo"))
                .andExpect(jsonPath("$.attributes.original_packaging").value(false))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andReturn().getResponse();
        long id = objectMapper.readTree(response.getContentAsString()).get("id").longValue();
        assertThat(response.getHeader("Location")).isEqualTo("/api/v1/listings/" + id);
        assertThat(dsl.fetchCount(LISTINGS)).isEqualTo(1);
        mvc.perform(get(response.getHeader("Location")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.attributes.year").value(2022));
        mvc.perform(get("/api/v1/listings"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(get("/api/v1/listings?limit=1&offset=1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void publishesImagesInCoverOrderAndServesThemPublicly() throws Exception {
        var cover = new ByteArrayOutputStream();
        var second = new ByteArrayOutputStream();
        var image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        ImageIO.write(image, "png", cover);
        ImageIO.write(image, "jpeg", second);
        var response = mvc.perform(multipart("/api/v1/listings/with-images").file(listingPart())
                        .file(new MockMultipartFile("images", "cover.png", "image/png", cover.toByteArray()))
                        .file(new MockMultipartFile("images", "second.jpg", "image/jpeg", second.toByteArray()))
                        .with(csrf()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.imageUrls.length()").value(2))
                .andReturn().getResponse();
        String path = response.getHeader("Location");
        mvc.perform(get("/api/v1/listings"))
                .andExpect(jsonPath("$[0].imageUrls[0]").value(path + "/images/0"));
        mvc.perform(get(path))
                .andExpect(jsonPath("$.imageUrls[1]").value(path + "/images/1"));
        mvc.perform(get(path + "/images/0").with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous()))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(cover.toByteArray()));
        mvc.perform(get(path + "/images/1"))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(content().bytes(second.toByteArray()));
    }

    @Test
    void rejectsDisguisedFilesWithoutCreatingAListing() throws Exception {
        mvc.perform(multipart("/api/v1/listings/with-images").file(listingPart())
                        .file(new MockMultipartFile("images", "fake.png", "image/png", new byte[]{1, 2, 3}))
                        .with(csrf()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("images"));
        assertThat(dsl.fetchCount(LISTINGS)).isZero();
    }

    private MockMultipartFile listingPart() {
        return new MockMultipartFile("listing", "listing.json", "application/json",
                VALID_LISTING.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    void combinesTitleCategoryAndPriceBeforeSortingAndPaginating() throws Exception {
        for (String title : java.util.List.of("Laptop low", "LAPTOP high", "Laptop EUR", "Other item")) {
            var body = (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(VALID_LISTING);
            body.put("title", title);
            body.put("price", title.endsWith("low") ? 100 : 200);
            if (title.endsWith("EUR")) body.put("currency", "EUR");
            mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsBytes(body)))
                    .andExpect(status().isCreated());
        }
        mvc.perform(get("/api/v1/listings?q=laptop&categoryId=1&minPrice=100&maxPrice=200&sort=PRICE_DESC&limit=1&offset=1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].title").value("Laptop low"));
        mvc.perform(get("/api/v1/listings?q=laptop&categoryId=2&sort=PRICE_ASC"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/listings").param("q", "%"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/listings?minPrice=200&maxPrice=100")).andExpect(status().isBadRequest());
    }

    @Test
    void ownerCanEditPhotosAndDeleteButAnotherSellerCannot() throws Exception {
        var cover = new ByteArrayOutputStream();
        var second = new ByteArrayOutputStream();
        var image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        ImageIO.write(image, "png", cover);
        ImageIO.write(image, "jpeg", second);
        String path = mvc.perform(multipart("/api/v1/listings/with-images").file(listingPart())
                        .file(new MockMultipartFile("images", "cover.png", "image/png", cover.toByteArray()))
                        .file(new MockMultipartFile("images", "second.jpg", "image/jpeg", second.toByteArray())).with(csrf()))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
        String updated = VALID_LISTING.replace("Used laptop", "Updated laptop");
        var other = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("other@example.test");
        dsl.insertInto(USERS).set(USERS.EMAIL, "other@example.test").set(USERS.USERNAME, "other_crud")
                .set(USERS.DISPLAY_NAME, "Other").execute();
        mvc.perform(get("/api/v1/listings/mine").with(other))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(put(path).with(other).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(updated))
                .andExpect(status().isNotFound());
        mvc.perform(delete(path).with(other).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/listings?categoryId=2")).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/listings?categoryId=1")).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(updated))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Updated laptop"))
                .andExpect(jsonPath("$.imageUrls.length()").value(2));
        mvc.perform(multipart(org.springframework.http.HttpMethod.PUT, path + "/with-images")
                        .file(new MockMultipartFile("listing", "listing.json", "application/json",
                                updated.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                        .file(new MockMultipartFile("imageOrder", "order.json", "application/json", "[1]".getBytes()))
                        .with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.imageUrls.length()").value(1));
        mvc.perform(get(path + "/images/0")).andExpect(content().contentType(MediaType.IMAGE_JPEG));
        mvc.perform(get("/api/v1/listings/mine")).andExpect(jsonPath("$[0].title").value("Updated laptop"));
        mvc.perform(delete(path).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(path)).andExpect(status().isNotFound());
        mvc.perform(get(path + "/images/0")).andExpect(status().isNotFound());
    }

    @Test
    void auctionListingStoresTermsAndStartsWithNoBids() throws Exception {
        var body = auctionListingBody(100, null, 5);
        var response = mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.listingType").value("AUCTION"))
                .andExpect(jsonPath("$.price").doesNotExist()).andReturn().getResponse().getContentAsString();
        long listingId = objectMapper.readTree(response).get("id").longValue();
        mvc.perform(get("/api/v1/listings/" + listingId + "/auction"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.startingPrice").value(100))
                .andExpect(jsonPath("$.status").value("OPEN"));
    }

    @Test
    void auctionAcceptsValidBidsEnforcesIncrementAndDeterminesWinnerAtClose() throws Exception {
        long listingId = createAuctionListing();
        mvc.perform(get("/api/v1/listings/" + listingId + "/auction"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN"));

        String bidderEmail = "bidder-" + java.util.UUID.randomUUID() + "@example.com";
        long bidderId = dsl.insertInto(USERS).set(USERS.USERNAME, "bidder_" + java.util.UUID.randomUUID().toString().substring(0, 8))
                .set(USERS.EMAIL, bidderEmail).set(USERS.DISPLAY_NAME, "Bidder").returning(USERS.ID).fetchSingle().getId();
        String bidsPath = "/api/v1/listings/" + listingId + "/auction/bids";
        mvc.perform(post(bidsPath).with(user(bidderEmail)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":100}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.bidderId").value(bidderId));
        mvc.perform(post(bidsPath).with(user(bidderEmail)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":109.99}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AUCTION_CONFLICT"));
        mvc.perform(post(bidsPath).with(user(bidderEmail)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":150}"))
                .andExpect(status().isCreated());
        mvc.perform(get(bidsPath)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));

        var closedAt = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(1);
        dsl.update(AUCTIONS).set(AUCTIONS.STARTS_AT, closedAt.minusMinutes(1)).set(AUCTIONS.ENDS_AT, closedAt)
                .where(AUCTIONS.LISTING_ID.eq(listingId)).execute();
        mvc.perform(get("/api/v1/listings/" + listingId + "/auction"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ENDED"))
                .andExpect(jsonPath("$.winnerId").value(bidderId)).andExpect(jsonPath("$.currentPrice").value(150));
        mvc.perform(get("/api/v1/listings/" + listingId)).andExpect(jsonPath("$.status").value("SOLD"));
    }

    @Test
    void auctionRejectsInvalidReserveAndSellerBids() throws Exception {
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(auctionListingBody(100, 90, 5)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_LISTING"));
        long listingId = createAuctionListing();
        mvc.perform(post("/api/v1/listings/" + listingId + "/auction/bids").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":100}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AUCTION_CONFLICT"));
    }

    @Test
    void updatingAFixedPriceListingCannotCreateAnAuctionWithoutTermsStored() throws Exception {
        var created = mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_LISTING))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long listingId = objectMapper.readTree(created).get("id").asLong();
        String path = "/api/v1/listings/" + listingId;
        mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(auctionListingBody(100, null, 5)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("listingType"));
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(jsonPath("$.listingType").value("FIXED_PRICE"));
    }

    @Test
    void sellerCannotCancelAnAuctionAfterItsStartTime() throws Exception {
        long listingId = createAuctionListing();
        dsl.update(AUCTIONS).set(AUCTIONS.STATUS, "SCHEDULED")
                .set(AUCTIONS.STARTS_AT, java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC).minusMinutes(1))
                .where(AUCTIONS.LISTING_ID.eq(listingId)).execute();
        mvc.perform(post("/api/v1/listings/" + listingId + "/auction/cancel").with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AUCTION_CONFLICT"));
    }

    @Test
    void sellerCanCancelAScheduledAuctionBeforeItOpens() throws Exception {
        var body = (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(auctionListingBody(100, null, 5));
        var now = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
        body.put("startsAt", now.plusMinutes(5).toString());
        body.put("endsAt", now.plusMinutes(10).toString());
        var response = mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long listingId = objectMapper.readTree(response).get("id").longValue();
        mvc.perform(get("/api/v1/listings/" + listingId + "/auction"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SCHEDULED"));
        mvc.perform(post("/api/v1/listings/" + listingId + "/auction/cancel").with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/listings/" + listingId + "/auction"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(get("/api/v1/listings/" + listingId)).andExpect(jsonPath("$.status").value("CLOSED"));
    }

    @Test
    void simultaneousBidsAreCheckedSeriallyAgainstTheLatestBid() throws Exception {
        long listingId = createAuctionListing();
        String firstEmail = "first-" + java.util.UUID.randomUUID() + "@example.com";
        String secondEmail = "second-" + java.util.UUID.randomUUID() + "@example.com";
        dsl.insertInto(USERS).set(USERS.USERNAME, "first_" + java.util.UUID.randomUUID().toString().substring(0, 8))
                .set(USERS.EMAIL, firstEmail).set(USERS.DISPLAY_NAME, "First bidder").execute();
        dsl.insertInto(USERS).set(USERS.USERNAME, "second_" + java.util.UUID.randomUUID().toString().substring(0, 8))
                .set(USERS.EMAIL, secondEmail).set(USERS.DISPLAY_NAME, "Second bidder").execute();
        var ready = new java.util.concurrent.CountDownLatch(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> tryConcurrentBid(firstEmail, listingId, ready, start));
            var second = executor.submit(() -> tryConcurrentBid(secondEmail, listingId, ready, start));
            ready.await();
            start.countDown();
            assertThat(first.get()).isNotEqualTo(second.get());
            assertThat(dsl.fetchCount(BIDS)).isEqualTo(1);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private boolean tryConcurrentBid(String email, long listingId, java.util.concurrent.CountDownLatch ready,
            java.util.concurrent.CountDownLatch start) {
        var context = org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
        context.setAuthentication(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(
                email, "test", java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_USER"))));
        org.springframework.security.core.context.SecurityContextHolder.setContext(context);
        try {
            ready.countDown();
            start.await();
            auctionService.placeBid(listingId, new BigDecimal("110.00"));
            return true;
        } catch (com.marketplace.exception.AuctionConflictException expected) {
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @ParameterizedTest
    @WithAnonymousUser
    @ValueSource(strings = {"/api/v1/recommendations", "/api/v1/conversations", "/api/v1/conversations/1",
            "/api/v1/history", "/api/v1/favorites", "/api/v1/favorites/ids?listingIds=1", "/api/v1/auctions/mine",
            "/api/v1/notifications", "/api/v1/notifications/unread-count"})
    void personalActivityRequiresLogin(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
    }

    @Test
    void favoritesArePrivateIdempotentAndRemovedWithTheListing() throws Exception {
        String buyer = newBidder();
        var response = mvc.perform(post("/api/v1/listings").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(VALID_LISTING)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long id = objectMapper.readTree(response).get("id").asLong();
        String path = "/api/v1/favorites/" + id;
        mvc.perform(put(path).with(user(buyer))).andExpect(status().isForbidden());
        for (int i = 0; i < 2; i++) {
            mvc.perform(put(path).with(user(buyer)).with(csrf())).andExpect(status().isNoContent());
        }
        mvc.perform(get("/api/v1/favorites")).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(delete(path).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/favorites").with(user(buyer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].title").value("Used laptop"));
        mvc.perform(get("/api/v1/favorites/ids?listingIds=" + id + ",999999").with(user(buyer)))
                .andExpect(jsonPath("$[0]").value(id));
        mvc.perform(delete(path).with(user(buyer)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/favorites").with(user(buyer))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(put(path).with(user(buyer)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/listings/" + id).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/favorites").with(user(buyer))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(put(path).with(user(buyer)).with(csrf())).andExpect(status().isNotFound());
    }

    @Test
    void personalAuctionsAndNotificationsFollowBiddingAndClosure() throws Exception {
        long id = createAuctionListing();
        String first = newBidder();
        String second = newBidder();
        String mine = "/api/v1/auctions/mine";
        String inbox = "/api/v1/notifications";
        String count = inbox + "/unread-count";
        mvc.perform(get(mine + "?role=SELLER")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].listingId").value(id)).andExpect(jsonPath("$[0].bidCount").value(0));
        mvc.perform(get(mine).with(user(first))).andExpect(jsonPath("$.length()").value(0));
        sendBid(id, first, 100);
        sendBid(id, first, 110);
        mvc.perform(get(count).with(user(first))).andExpect(content().string("0"));
        sendBid(id, second, 150);
        mvc.perform(get(mine + "?role=BIDDER").with(user(first)))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].myBid").value(110))
                .andExpect(jsonPath("$[0].currentPrice").value(150)).andExpect(jsonPath("$[0].bidCount").value(3));
        mvc.perform(get(mine + "?role=SELLER").with(user(first))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(mine + "?role=BIDDER")).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(count).with(user(first))).andExpect(content().string("1"));
        var alert = mvc.perform(get(inbox).with(user(first))).andExpect(jsonPath("$[0].type").value("OUTBID"))
                .andExpect(jsonPath("$[0].amount").value(150)).andExpect(jsonPath("$[0].readAt").isEmpty())
                .andReturn().getResponse().getContentAsString();
        String read = inbox + "/" + objectMapper.readTree(alert).get(0).get("id").asLong() + "/read";
        mvc.perform(put(read).with(user(second)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(count).with(user(first))).andExpect(content().string("1"));
        mvc.perform(put(read).with(user(first))).andExpect(status().isForbidden());
        mvc.perform(put(read).with(user(first)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(count).with(user(first))).andExpect(content().string("0"));
        closeAuction(id);
        auctionService.advanceLifecycle(id);
        mvc.perform(get(inbox).with(user(second))).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].type").value("WON")).andExpect(jsonPath("$[0].listingId").value(id));
        mvc.perform(get(mine).with(user(second))).andExpect(jsonPath("$[0].status").value("ENDED"))
                .andExpect(jsonPath("$[0].winnerId").isNumber());
        mvc.perform(put(inbox + "/read-all").with(user(second)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(count).with(user(second))).andExpect(content().string("0"));
        mvc.perform(get(inbox)).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void noWinNotificationWhenReserveIsNotMet() throws Exception {
        long id = createAuctionListing();
        String bidder = newBidder();
        sendBid(id, bidder, 100);
        closeAuction(id);
        mvc.perform(get("/api/v1/notifications").with(user(bidder))).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void conversationsArePrivateAndProfilesDoNotDiscloseContactDetails() throws Exception {
        long id = publishTestListing(VALID_LISTING);
        String customer = newBidder(), intruder = newBidder();
        long seller = dsl.select(LISTINGS.SELLER_ID).from(LISTINGS).where(LISTINGS.ID.eq(id)).fetchSingle().value1();
        mvc.perform(get("/api/v1/sellers/" + seller).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.seller.email").doesNotExist())
                .andExpect(jsonPath("$.seller.passwordHash").doesNotExist()).andExpect(jsonPath("$.listings[0].id").value(id));
        String contact = "/api/v1/listings/" + id + "/messages";
        String text = "{\"body\":\"  Salut  \"}";
        mvc.perform(post(contact).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(text)).andExpect(status().isNotFound());
        mvc.perform(post(contact).with(user(customer)).contentType(MediaType.APPLICATION_JSON).content(text))
                .andExpect(status().isForbidden());
        mvc.perform(post(contact).with(user(customer)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"body\":\" \"}"))
                .andExpect(status().isBadRequest());
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(contact).with(user(customer)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(text))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.body").value("Salut"));
        }
        String inbox = "/api/v1/conversations";
        var result = mvc.perform(get(inbox)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].unread").value(2)).andReturn();
        String thread = inbox + "/" + objectMapper.readTree(result.getResponse().getContentAsByteArray()).get(0).get("id").asLong();
        mvc.perform(get(thread).with(user(intruder))).andExpect(status().isNotFound());
        mvc.perform(post(thread).with(user(intruder)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(text))
                .andExpect(status().isNotFound());
        mvc.perform(put(thread + "/read?through=9999").with(user(intruder)).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(put(thread + "/read?through=9999").with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(inbox)).andExpect(jsonPath("$[0].unread").value(0));
        mvc.perform(post(thread).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(text)).andExpect(status().isCreated());
        mvc.perform(get(thread).with(user(customer))).andExpect(jsonPath("$.messages.length()").value(3))
                .andExpect(jsonPath("$.conversation.unread").value(1));
    }

    @Test
    void saleFreezesListingAndUsesOnlyDistinctSellersForLocalInference() throws Exception {
        long id = publishTestListing(VALID_LISTING);
        String path = "/api/v1/listings/" + id, estimate = "/api/v1/valuations/local/" + id;
        var a = newBidder();
        mvc.perform(post(path + "/sold").with(user(a)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"finalPrice\":980}")).andExpect(status().isNotFound());
        mvc.perform(post(path + "/sold").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"finalPrice\":0}")).andExpect(status().isBadRequest());
        int n = 0;
        for (String seller : List.of(a, a, newBidder(), newBidder())) {
            var response = mvc.perform(post("/api/v1/listings").with(user(seller)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(VALID_LISTING)).andExpect(status().isCreated()).andReturn();
            long other = objectMapper.readTree(response.getResponse().getContentAsByteArray()).get("id").asLong();
            String sale = "/api/v1/listings/" + other + "/sold";
            mvc.perform(post(sale).with(user(seller)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"finalPrice\":980}")).andExpect(status().isNoContent());
            if (++n == 3) mvc.perform(post(estimate).with(csrf())).andExpect(jsonPath("$.amount").doesNotExist())
                    .andExpect(jsonPath("$.sellerCount").value(2));
        }
        mvc.perform(post(estimate).with(csrf())).andExpect(jsonPath("$.amount").value(980))
                .andExpect(jsonPath("$.sellerCount").value(3));
        mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(VALID_LISTING))
                .andExpect(status().isOk());
        mvc.perform(post(path + "/sold").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"finalPrice\":850}")).andExpect(status().isNoContent());
        mvc.perform(get(path)).andExpect(jsonPath("$.status").value("SOLD")).andExpect(jsonPath("$.finalPrice").doesNotExist());
        var metrics = dsl.fetchSingle("select * from local_forecast_metrics");
        assertThat(metrics.get("predicted", Long.class)).isEqualTo(1);
        assertThat(metrics.get("mae", BigDecimal.class)).isEqualByComparingTo("130");
        assertThat(metrics.get("rmse", BigDecimal.class)).isEqualByComparingTo("130");
        assertThat(metrics.get("r_squared")).isNull();
        mvc.perform(get("/api/v1/listings")).andExpect(jsonPath("$").isEmpty());
        mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(VALID_LISTING)).andExpect(status().isNotFound());
        mvc.perform(post(path + "/sold").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"finalPrice\":900}")).andExpect(status().isNotFound());
    }

    @Test
    void recommendationsFollowPrivateSignalsAndExcludeOwnSeenAndSavedListings() throws Exception {
        long first = publishTestListing(VALID_LISTING);
        long second = publishTestListing(VALID_LISTING);
        String viewer = newBidder();
        mvc.perform(post("/api/v1/listings").with(user(viewer)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(VALID_LISTING)).andExpect(status().isCreated());
        String path = "/api/v1/recommendations";
        mvc.perform(get(path).with(user(viewer))).andExpect(jsonPath("$").isEmpty());
        mvc.perform(put("/api/v1/history/" + first).with(user(viewer)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(path).with(user(viewer))).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].listing.id").value(second)).andExpect(jsonPath("$[0].favorite").value(false));
        mvc.perform(put("/api/v1/favorites/" + first).with(user(viewer)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(path).with(user(viewer))).andExpect(jsonPath("$[0].favorite").value(true));
        mvc.perform(get(path)).andExpect(jsonPath("$").isEmpty());
        mvc.perform(put("/api/v1/history/" + second).with(user(viewer)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(path).with(user(viewer))).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void automaticBidsRespectPrivateLimitsEarlierTiesAndOneExtensionPerAction() throws Exception {
        long id = createAuctionListing();
        var first = newBidder();
        var second = newBidder();
        String path = "/api/v1/listings/" + id + "/auction";
        mvc.perform(put(path + "/limit").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":200}")).andExpect(status().isConflict());
        setLimit(id, first, 190);
        mvc.perform(get(path)).andExpect(jsonPath("$.currentPrice").value(100)).andExpect(jsonPath("$.maximum").doesNotExist());
        mvc.perform(get(path + "/limit").with(user(second))).andExpect(jsonPath("$.maximum").doesNotExist());
        mvc.perform(get(path + "/limit").with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous()))
                .andExpect(status().isUnauthorized());
        var end = java.time.OffsetDateTime.now().plusSeconds(25);
        dsl.update(AUCTIONS).set(AUCTIONS.ENDS_AT, end).where(AUCTIONS.LISTING_ID.eq(id)).execute();
        setLimit(id, first, 200);
        mvc.perform(get(path)).andExpect(jsonPath("$.extensions").value(0)).andExpect(jsonPath("$.currentPrice").value(100));
        sendBid(id, second, 120);
        mvc.perform(get(path)).andExpect(jsonPath("$.extensions").value(1)).andExpect(jsonPath("$.currentPrice").value(130));
        assertThat(dsl.select(AUCTIONS.ENDS_AT).from(AUCTIONS).where(AUCTIONS.LISTING_ID.eq(id)).fetchSingle().value1()
                .toEpochSecond()).isEqualTo(end.plusSeconds(60).toEpochSecond());
        setLimit(id, second, 200);
        long firstId = dsl.select(USERS.ID).from(USERS).where(USERS.EMAIL.eq(first)).fetchSingle().value1();
        mvc.perform(get(path)).andExpect(jsonPath("$.currentPrice").value(200)).andExpect(jsonPath("$.highestBidderId").value(firstId));
        dsl.update(AUCTIONS).set(AUCTIONS.ENDS_AT, end).set(AUCTIONS.EXTENSIONS, 10).where(AUCTIONS.LISTING_ID.eq(id)).execute();
        setLimit(id, second, 350);
        mvc.perform(get(path)).andExpect(jsonPath("$.extensions").value(10)).andExpect(jsonPath("$.currentPrice").value(210));
        mvc.perform(get(path + "/limit").with(user(second))).andExpect(jsonPath("$.maximum").value(350));
        mvc.perform(put(path + "/limit").with(user(second)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":300}")).andExpect(status().isConflict());
        closeAuction(id);
        assertThat(dsl.select(LISTINGS.FINAL_PRICE).from(LISTINGS).where(LISTINGS.ID.eq(id)).fetchSingle().value1())
                .isEqualByComparingTo("210");
        mvc.perform(post("/api/v1/listings/" + id + "/messages").with(user(second)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"Livrare?\"}")).andExpect(status().isCreated());
    }

    @Test
    void largeSellerIdCannotBidAndCompetingCeilingsSettleAtTheMinimumRequiredPrice() throws Exception {
        var seller = "large-" + java.util.UUID.randomUUID() + "@example.test";
        dsl.insertInto(USERS).set(USERS.ID, 420042L).set(USERS.USERNAME, "seller420042")
                .set(USERS.EMAIL, seller).set(USERS.DISPLAY_NAME, "Seller").execute();
        var response = mvc.perform(post("/api/v1/listings").with(user(seller)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(auctionListingBody(100, null, 10)))
                .andExpect(status().isCreated()).andReturn();
        long id = objectMapper.readTree(response.getResponse().getContentAsByteArray()).get("id").asLong();
        var path = "/api/v1/listings/" + id + "/auction";
        mvc.perform(put(path + "/limit").with(user(seller)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":200}")).andExpect(status().isConflict());
        var first = newBidder();
        var second = newBidder();
        setLimit(id, first, 205);
        setLimit(id, second, 180);
        mvc.perform(get(path)).andExpect(jsonPath("$.currentPrice").value(190));
        setLimit(id, second, 280);
        mvc.perform(get(path)).andExpect(jsonPath("$.currentPrice").value(215));
        mvc.perform(get(path + "/bids")).andExpect(jsonPath("$[*].amount")
                .value(org.hamcrest.Matchers.contains(215.0, 190.0, 100.0)));
        mvc.perform(get("/api/v1/notifications").with(user(first))).andExpect(jsonPath("$[0].type").value("OUTBID"));
    }

    private void setLimit(long id, String bidder, int maximum) throws Exception {
        mvc.perform(put("/api/v1/listings/" + id + "/auction/limit").with(user(bidder)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":" + maximum + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.maximum").value(maximum));
    }

    @Test
    void publicHomeRanksLiveAuctionsAndIncludesOnlyActiveInventory() throws Exception {
        long fixed = publishTestListing(VALID_LISTING);
        long popular = createAuctionListing();
        createAuctionListing();
        long ended = createAuctionListing();
        sendBid(popular, newBidder(), 110);
        closeAuction(ended);
        mvc.perform(get("/api/v1/home").with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.categories.length()").value(73))
                .andExpect(jsonPath("$.categories[0].active").value(3))
                .andExpect(jsonPath("$.auctions.length()").value(2))
                .andExpect(jsonPath("$.auctions[0].listing.id").value(popular))
                .andExpect(jsonPath("$.auctions[0].currentPrice").value(110))
                .andExpect(jsonPath("$.auctions[0].bids").value(1))
                .andExpect(jsonPath("$.latest.length()").value(1)).andExpect(jsonPath("$.latest[0].id").value(fixed));
    }

    @Test
    void dashboardCountsVisitsAndActivityOnlyForCurrentSeller() throws Exception {
        long id = publishTestListing(VALID_LISTING);
        long auction = createAuctionListing();
        String customer = newBidder();
        String second = newBidder();
        mvc.perform(put("/api/v1/history/" + id).with(csrf())).andExpect(status().isNoContent());
        for (String viewer : List.of(customer, second, customer)) {
            mvc.perform(put("/api/v1/history/" + id).with(user(viewer)).with(csrf())).andExpect(status().isNoContent());
            mvc.perform(put("/api/v1/favorites/" + id).with(user(viewer)).with(csrf())).andExpect(status().isNoContent());
        }
        mvc.perform(post("/api/v1/listings/" + id + "/messages").with(user(customer)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"Salut\"}")).andExpect(status().isCreated());
        sendBid(auction, customer, 100);
        String url = "/api/v1/dashboard?days=7";
        mvc.perform(get(url).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/dashboard?days=91")).andExpect(status().isBadRequest());
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(2))
                .andExpect(jsonPath("$.saved").value(2)).andExpect(jsonPath("$.personal.unreadMessages").value(1))
                .andExpect(jsonPath("$.days.length()").value(7)).andExpect(jsonPath("$.days[6].views").value(2))
                .andExpect(jsonPath("$.listings[0].id").value(id)).andExpect(jsonPath("$.listings[0].views").value(2))
                .andExpect(jsonPath("$.listings[0].favorites").value(2)).andExpect(jsonPath("$.listings[0].conversations").value(1))
                .andExpect(jsonPath("$.listings[1].bids").value(1));
        mvc.perform(get(url + "&sellerId=1").with(user(customer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.listings").isEmpty()).andExpect(jsonPath("$.days[6].views").value(0))
                .andExpect(jsonPath("$.personal.favorites").value(1)).andExpect(jsonPath("$.personal.participating").value(1));
    }

    @Test
    void dashboardSeparatesSoldCurrenciesAndWindowsAndPaginates() throws Exception {
        for (String currency : List.of("RON", "EUR", "USD")) {
            long id = publishTestListing(VALID_LISTING.replace("RON", currency));
            mvc.perform(post("/api/v1/listings/" + id + "/sold").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"finalPrice\":125.75}")).andExpect(status().isNoContent());
            if ("USD".equals(currency)) dsl.update(LISTINGS).set(LISTINGS.SOLD_AT, java.time.OffsetDateTime.now().minusDays(12))
                    .where(LISTINGS.ID.eq(id)).execute();
        }
        for (int i = 0; i < 6; i++) publishTestListing(VALID_LISTING);
        mvc.perform(get("/api/v1/dashboard?days=7")).andExpect(status().isOk())
                .andExpect(jsonPath("$.days[6].sales").value(2)).andExpect(jsonPath("$.revenue.length()").value(2))
                .andExpect(jsonPath("$.revenue[0].currency").value("EUR")).andExpect(jsonPath("$.revenue[0].total").value(125.75))
                .andExpect(jsonPath("$.revenue[1].currency").value("RON")).andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.listings.length()").value(8));
        mvc.perform(get("/api/v1/dashboard?days=30&offset=8")).andExpect(jsonPath("$.revenue.length()").value(3))
                .andExpect(jsonPath("$.listings.length()").value(1)).andExpect(jsonPath("$.hasMore").value(false));
    }

    private String newBidder() {
        String name = "buyer_" + java.util.UUID.randomUUID().toString().substring(0, 12);
        String email = name + "@example.test";
        dsl.insertInto(USERS).set(USERS.USERNAME, name).set(USERS.EMAIL, email)
                .set(USERS.DISPLAY_NAME, "Buyer").execute();
        return email;
    }

    private void sendBid(long listingId, String email, int amount) throws Exception {
        mvc.perform(post("/api/v1/listings/" + listingId + "/auction/bids").with(user(email)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":" + amount + "}"))
                .andExpect(status().isCreated());
    }

    private void closeAuction(long listingId) {
        var end = java.time.OffsetDateTime.now().minusSeconds(1);
        dsl.update(AUCTIONS).set(AUCTIONS.STARTS_AT, end.minusMinutes(1)).set(AUCTIONS.ENDS_AT, end)
                .where(AUCTIONS.LISTING_ID.eq(listingId)).execute();
        auctionService.advanceLifecycle(listingId);
    }

    private long createAuctionListing() throws Exception {
        var response = mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(auctionListingBody(100, 150, 10)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("id").longValue();
    }

    private String auctionListingBody(int startingPrice, Integer reservePrice, int increment) throws Exception {
        var body = (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(
                VALID_LISTING.replace("FIXED_PRICE", "AUCTION").replace("1250.50", "null"));
        var now = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
        body.put("startsAt", now.toString());
        body.put("endsAt", now.plusMinutes(10).toString());
        body.put("startingPrice", startingPrice);
        body.put("minimumIncrement", increment);
        if (reservePrice != null) body.put("reservePrice", reservePrice);
        return objectMapper.writeValueAsString(body);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/categories/999999", "/api/v1/listings/999999"})
    void missingResourcesReturn404(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/listings?limit=101", "/api/v1/listings?limit=0",
            "/api/v1/listings?offset=-1", "/api/v1/listings/0", "/api/v1/categories/-1"})
    void invalidParametersReturn400(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"))
                .andExpect(jsonPath("$.errors[0].field").isNotEmpty())
                .andExpect(jsonPath("$.instance").value(path.split("\\?")[0]));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{", "{\"listingType\":\"INVALID\"}"})
    void malformedOrIncompleteRequestsReturn400(String body) throws Exception {
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        assertThat(dsl.fetchCount(LISTINGS)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"blankTitle", "negativePrice", "fractionalPrice", "missingPrice",
            "missingBrand", "wrongAttributeType", "unknownAttribute", "unknownCurrency", "blankBrand"})
    void invalidListingCannotBePersisted(String scenario) throws Exception {
        var body = objectMapper.readTree(VALID_LISTING).deepCopy();
        var listing = (com.fasterxml.jackson.databind.node.ObjectNode) body;
        var attributes = (com.fasterxml.jackson.databind.node.ObjectNode) listing.get("attributes");
        switch (scenario) {
            case "blankTitle" -> listing.put("title", "  ");
            case "negativePrice" -> listing.put("price", -1);
            case "fractionalPrice" -> listing.put("price", new java.math.BigDecimal("1.001"));
            case "missingPrice" -> listing.remove("price");
            case "missingBrand" -> attributes.remove("brand");
            case "wrongAttributeType" -> attributes.put("year", "2022");
            case "unknownAttribute" -> attributes.put("unknown", true);
            case "unknownCurrency" -> listing.put("currency", "ZZZ");
            case "blankBrand" -> attributes.put("brand", " ");
            default -> throw new IllegalArgumentException(scenario);
        }
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        assertThat(dsl.fetchCount(LISTINGS)).isZero();
    }

    @Test
    void unknownCategoryDoesNotCreateListing() throws Exception {
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_LISTING.replace("\"categoryId\":1", "\"categoryId\":999999")))
                .andExpect(status().isNotFound());
        assertThat(dsl.fetchCount(LISTINGS)).isZero();
    }

    @Test
    void validationErrorsIdentifyFieldsWithoutExposingRejectedValues() throws Exception {
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.instance").value("/api/v1/listings"))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("categoryId"))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty())
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    void businessErrorsIdentifyTheAttribute() throws Exception {
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_LISTING.replace("\"year\":2022", "\"year\":\"2022\"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_LISTING"))
                .andExpect(jsonPath("$.errors[0].field").value("attributes.year"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"fractionalId", "numericEnum", "unknownField", "trailingJson", "duplicateKey"})
    void ambiguousJsonIsRejected(String scenario) throws Exception {
        String body = switch (scenario) {
            case "fractionalId" -> VALID_LISTING.replace("\"categoryId\":1", "\"categoryId\":1.5");
            case "numericEnum" -> VALID_LISTING.replace("\"FIXED_PRICE\"", "0");
            case "unknownField" -> VALID_LISTING.replace("\"categoryId\":1", "\"sellerId\":123,\"categoryId\":1");
            case "trailingJson" -> VALID_LISTING + "{}";
            case "duplicateKey" -> VALID_LISTING.replace("\"categoryId\":1", "\"categoryId\":2,\"categoryId\":1");
            default -> throw new IllegalArgumentException(scenario);
        };
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_JSON"))
                .andExpect(jsonPath("$.errors").isArray());
        assertThat(dsl.fetchCount(LISTINGS)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/categories/abc", "/api/v1/listings?limit=abc"})
    void invalidParameterTypesHaveConsistentErrors(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty());
    }

    @Test
    void unsupportedMethodsAndContentTypesKeepHttpSemantics() throws Exception {
        mvc.perform(patch("/api/v1/listings/1").with(csrf()))
                .andExpect(status().isMethodNotAllowed()).andExpect(header().exists("Allow"))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.errors").isArray());
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.TEXT_PLAIN).content(VALID_LISTING))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
        mvc.perform(get("/api/v1/missing"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"nullBrand", "nestedBrand", "textBoolean", "longTitle", "longDescription",
            "longBrand", "priceOverflow", "tooManyAttributes"})
    void rejectsBoundaryAndAttributeViolations(String scenario) throws Exception {
        var body = (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(VALID_LISTING);
        var attributes = (com.fasterxml.jackson.databind.node.ObjectNode) body.get("attributes");
        switch (scenario) {
            case "nullBrand" -> attributes.putNull("brand");
            case "nestedBrand" -> attributes.putObject("brand").put("name", "Lenovo");
            case "textBoolean" -> attributes.put("original_packaging", "false");
            case "longTitle" -> body.put("title", "x".repeat(201));
            case "longDescription" -> body.put("description", "x".repeat(10001));
            case "longBrand" -> attributes.put("brand", "x".repeat(1001));
            case "priceOverflow" -> body.put("price", new BigDecimal("1000000000000.00"));
            case "tooManyAttributes" -> {
                for (int index = 0; index < 101; index++) { attributes.put("extra_" + index, true); }
            }
            default -> throw new IllegalArgumentException(scenario);
        }
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").isNotEmpty());
        assertThat(dsl.fetchCount(LISTINGS)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.01", "999999999999.99"})
    void acceptsMoneyBoundariesWithoutPrecisionLoss(String price) throws Exception {
        var body = (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(VALID_LISTING);
        body.put("price", new BigDecimal(price));
        var response = mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isCreated()).andReturn().getResponse();
        long id = objectMapper.readTree(response.getContentAsString()).get("id").longValue();
        assertThat(dsl.select(LISTINGS.PRICE).from(LISTINGS).where(LISTINGS.ID.eq(id)).fetchSingle(LISTINGS.PRICE))
                .isEqualByComparingTo(price);
    }

    @Test
    void categorySpecificDefinitionsAndOptionalAttributesAreRespected() throws Exception {
        String book = """
                {"categoryId":2,"title":"Book","description":"Used book","listingType":"FIXED_PRICE",
                 "price":15,"currency":"EUR","attributes":{"author":"Test author"}}
                """;
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(book))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.attributes.author").value("Test author"));
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(book.replace("\"author\":\"Test author\"", "\"brand\":\"Lenovo\"")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_LISTING"));
        var electronics = (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(VALID_LISTING);
        var attributes = (com.fasterxml.jackson.databind.node.ObjectNode) electronics.get("attributes");
        attributes.remove("year");
        attributes.putNull("original_packaging");
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(electronics.toString()))
                .andExpect(status().isCreated());
        assertThat(dsl.fetchCount(LISTINGS)).isEqualTo(2);
    }

    @Test
    void paginationIsStableWhenCreationTimestampsMatch() throws Exception {
        for (int index = 0; index < 3; index++) {
            mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(VALID_LISTING.replace("Used laptop", "Laptop " + index))).andExpect(status().isCreated());
        }
        dsl.update(LISTINGS).set(LISTINGS.CREATED_AT, java.time.OffsetDateTime.parse("2026-11-01T00:00:00Z")).execute();
        mvc.perform(get("/api/v1/listings?limit=2&offset=0"))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].title").value("Laptop 2"))
                .andExpect(jsonPath("$[1].title").value("Laptop 1"));
        mvc.perform(get("/api/v1/listings?limit=2&offset=2"))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].title").value("Laptop 0"));
    }

    @ParameterizedTest
    @CsvSource(value = {"null|1|23514", "-1|1|23514", "10|999999|23503"}, delimiter = '|', nullValues = "null")
    void databaseEnforcesPriceAndSellerConstraints(String price, long sellerId, String sqlState) throws SQLException {
        try (var connection = dataSource.getConnection(); var statement = connection.prepareStatement("""
                INSERT INTO listings (seller_id, category_id, title, description, listing_type, price, currency)
                VALUES (?, 1, 'Constraint test', 'Test', 'FIXED_PRICE', ?, 'RON')
                """)) {
            statement.setLong(1, sellerId);
            statement.setBigDecimal(2, price == null ? null : new BigDecimal(price));
            assertThatExceptionOfType(SQLException.class).isThrownBy(statement::executeUpdate)
                    .satisfies(exception -> assertThat(exception.getSQLState()).isEqualTo(sqlState));
        }
        assertThat(dsl.fetchCount(LISTINGS)).isZero();
    }

    @Test
    void openApiDescribesAllOperationsAndCreationExample() throws Exception {
        var response = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var api = objectMapper.readTree(response);
        assertThat(api.at("/info/title").asText()).isEqualTo("Multi-Category Marketplace API");
        var paths = api.get("paths");
        assertThat(paths.get("/api/v1/categories").has("get")).isTrue();
        assertThat(paths.at("/~1api~1v1~1products~1books~1{isbn}/get/responses/503").isMissingNode()).isFalse();
        assertThat(paths.get("/api/v1/categories/{id}").has("get")).isTrue();
        assertThat(paths.get("/api/v1/listings/{id}").has("get")).isTrue();
        assertThat(paths.get("/api/v1/listings").has("get")).isTrue();
        assertThat(paths.path("/api/v1/listings/{listingId}/auction").has("get")).isTrue();
        assertThat(paths.path("/api/v1/listings/{listingId}/auction/bids").has("get")).isTrue();
        assertThat(paths.path("/api/v1/listings/{listingId}/auction/bids").has("post")).isTrue();
        assertThat(paths.path("/api/v1/listings/{listingId}/auction/cancel").has("post")).isTrue();
        assertThat(paths.path("/api/v1/valuations/console/{listingId}").has("post")).isTrue();
        assertThat(paths.path("/api/v1/valuations/pc-part/{listingId}").has("post")).isTrue();
        assertThat(paths.path("/api/v1/valuations/handheld").has("post")).isTrue();
        assertThat(paths.path("/api/v1/valuations/laptop").has("post")).isTrue();
        var create = paths.get("/api/v1/listings").get("post");
        assertThat(create.at("/responses/201/headers/Location").isMissingNode()).isFalse();
        assertThat(create.at("/responses/400/$ref").asText()).isEqualTo("#/components/responses/BadRequest");
        assertThat(create.at("/responses/404/$ref").asText()).isEqualTo("#/components/responses/NotFound");
        assertThat(create.at("/requestBody/content/application~1json/examples").isEmpty()).isFalse();
        assertThat(api.at("/components/schemas/ApiProblem/properties/errors/type").asText()).isEqualTo("array");
        assertThat(api.at("/components/responses/InternalError/content/application~1problem+json/example/status").asInt()).isEqualTo(500);
        assertThat(paths.get("/api/v1/auth/register").at("/post/responses/201").isMissingNode()).isFalse();
        assertThat(paths.get("/api/v1/auth/logout").at("/post/responses/204").isMissingNode()).isFalse();
        assertThat(paths.get("/api/v1/auth/me").at("/get/responses/401/$ref").asText()).isEqualTo("#/components/responses/Unauthorized");
    }

    @Test
    void swaggerUiAndItsAssetsAreServed() throws Exception {
        mvc.perform(get("/swagger-ui.html")).andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "/swagger-ui/index.html"));
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("swagger-ui")));
        mvc.perform(get("/swagger-ui/swagger-ui-bundle.js")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs/swagger-config")).andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("/v3/api-docs"));
    }

    @Test
    @WithAnonymousUser
    void registrationLoginOwnershipAndLogoutWorkWithRealCsrfTokens() throws Exception {
        // This flow exercises the real saved session, not the class-level mock security context.
        org.springframework.security.test.context.TestSecurityContextHolder.clearContext();
        var csrfResult = mvc.perform(get("/api/v1/auth/csrf")).andExpect(status().isOk()).andReturn();
        var session = (MockHttpSession) csrfResult.getRequest().getSession(false);
        String previousSessionId = session.getId();
        var token = objectMapper.readTree(csrfResult.getResponse().getContentAsString());
        String email = "seller-" + java.util.UUID.randomUUID() + "@example.com";
        String password = "A-long-password-2026!";
        String username = "seller_" + java.util.UUID.randomUUID().toString().substring(0, 8);
        String registration = objectMapper.writeValueAsString(java.util.Map.of("email", email.toUpperCase(),
                "username", username, "password", password, "displayName", " New Seller "));
        var register = mvc.perform(post("/api/v1/auth/register").session(session)
                        .header(token.get("headerName").asText(), token.get("token").asText())
                        .contentType(MediaType.APPLICATION_JSON).content(registration))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.displayName").value("New Seller"))
                .andExpect(jsonPath("$.password").doesNotExist()).andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andReturn();
        long userId = objectMapper.readTree(register.getResponse().getContentAsString()).get("id").longValue();
        String hash = dsl.select(USERS.PASSWORD_HASH).from(USERS).where(USERS.ID.eq(userId)).fetchSingle(USERS.PASSWORD_HASH);
        assertThat(hash).isNotEqualTo(password).startsWith("$2a$12$");
        assertThat(passwordEncoder.matches(password, hash)).isTrue();
        String login = objectMapper.writeValueAsString(java.util.Map.of("email", email, "password", password));
        mvc.perform(post("/api/v1/auth/login").session(session)
                        .header(token.get("headerName").asText(), token.get("token").asText())
                        .contentType(MediaType.APPLICATION_JSON).content(login))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(userId));
        assertThat(session.getId()).isNotEqualTo(previousSessionId);
        mvc.perform(get("/api/v1/auth/me").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(userId));
        var listingRequest = post("/api/v1/listings").session(session).contentType(MediaType.APPLICATION_JSON).content(VALID_LISTING);
        mvc.perform(listingRequest.header(token.get("headerName").asText(), token.get("token").asText()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("INVALID_CSRF_TOKEN"));
        var renewed = mvc.perform(get("/api/v1/auth/csrf").session(session)).andExpect(status().isOk()).andReturn();
        token = objectMapper.readTree(renewed.getResponse().getContentAsString());
        mvc.perform(post("/api/v1/listings").session(session)
                        .header(token.get("headerName").asText(), token.get("token").asText())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_LISTING))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.sellerId").value(userId));
        mvc.perform(post("/api/v1/auth/logout").session(session)
                        .header(token.get("headerName").asText(), token.get("token").asText()))
                .andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithAnonymousUser
    void publicReadsRemainAvailableButCreationRequiresAuthenticationAndCsrf() throws Exception {
        mvc.perform(get("/api/v1/categories")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/listings")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(post("/api/v1/listings").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(VALID_LISTING))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/listings").contentType(MediaType.APPLICATION_JSON).content(VALID_LISTING))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("INVALID_CSRF_TOKEN"));
        assertThat(dsl.fetchCount(LISTINGS)).isZero();
    }

    @Test
    @WithAnonymousUser
    void duplicateEmailIsCaseInsensitiveAndPasswordsAreNotReturned() throws Exception {
        String email = "duplicate-" + java.util.UUID.randomUUID() + "@example.com";
        String username = "duplicate_" + java.util.UUID.randomUUID().toString().substring(0, 8);
        var body = objectMapper.writeValueAsString(java.util.Map.of("email", email,
                "username", username, "password", "Another-long-password!", "displayName", "Seller"));
        mvc.perform(post("/api/v1/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace(email, email.toUpperCase()).replace(username, username + "x")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
    }

    @ParameterizedTest
    @WithAnonymousUser
    @ValueSource(strings = {"unknown", "legacy", "wrongPassword", "tooManyPasswordBytes"})
    void loginFailuresUseGeneric401(String scenario) throws Exception {
        String email = "absent@example.com";
        String password = "Incorrect-password!";
        if (scenario.equals("legacy")) {
            email = "seller@marketplace.test";
        }
        if (scenario.equals("tooManyPasswordBytes")) {
            password = "é".repeat(50);
        }
        if (scenario.equals("wrongPassword")) {
            email = "wrong-password-" + java.util.UUID.randomUUID() + "@example.com";
            var registration = objectMapper.writeValueAsString(java.util.Map.of("email", email,
                    "username", "wrong_" + java.util.UUID.randomUUID().toString().substring(0, 8),
                    "password", "Correct-password-2026!", "displayName", "Seller"));
            mvc.perform(post("/api/v1/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(registration))
                    .andExpect(status().isCreated());
        }
        var body = objectMapper.writeValueAsString(java.util.Map.of("email", email, "password", password));
        mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.detail").value("Invalid credentials or authentication required"));
    }

    @ParameterizedTest
    @WithAnonymousUser
    @ValueSource(strings = {"invalidEmail", "shortPassword", "unicodePassword", "blankName", "extraRole", "invalidUsername", "missingUsername"})
    void invalidRegistrationDoesNotCreateAnAccount(String scenario) throws Exception {
        String email = "invalid-" + java.util.UUID.randomUUID() + "@example.com";
        var body = objectMapper.createObjectNode().put("email", email).put("password", "A-valid-password-2026!")
                .put("displayName", "Seller").put("username", "invalid_" + java.util.UUID.randomUUID().toString().substring(0, 8));
        switch (scenario) {
            case "invalidEmail" -> body.put("email", "not-an-email");
            case "shortPassword" -> body.put("password", "short");
            case "unicodePassword" -> body.put("password", "é".repeat(50));
            case "blankName" -> body.put("displayName", " ");
            case "extraRole" -> body.put("role", "ADMIN");
            case "invalidUsername" -> body.put("username", "someone@example.com");
            case "missingUsername" -> body.remove("username");
            default -> throw new IllegalArgumentException(scenario);
        }
        int count = dsl.fetchCount(USERS);
        mvc.perform(post("/api/v1/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isBadRequest());
        assertThat(dsl.fetchCount(USERS)).isEqualTo(count);
    }

    @Test
    @WithAnonymousUser
    void tokensCannotBeReusedInAnotherSession() throws Exception {
        var response = mvc.perform(get("/api/v1/auth/csrf")).andExpect(status().isOk()).andReturn();
        var token = objectMapper.readTree(response.getResponse().getContentAsString());
        mvc.perform(post("/api/v1/auth/login").session(new MockHttpSession())
                        .header(token.get("headerName").asText(), token.get("token").asText())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"user@example.com\",\"password\":\"password\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("INVALID_CSRF_TOKEN"));
    }

    @ParameterizedTest
    @WithAnonymousUser
    @ValueSource(strings = {"username", "email", "uppercaseUsername", "spacedUsername"})
    void logsInWithUsernameOrEmail(String mode) throws Exception {
        String username = "login_" + java.util.UUID.randomUUID().toString().substring(0, 8);
        String email = username + "@example.test";
        String password = "Username-password-2026!";
        var registration = objectMapper.writeValueAsString(java.util.Map.of("username", username.toUpperCase(),
                "email", email, "password", password, "displayName", "Username Test"));
        mvc.perform(post("/api/v1/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(registration))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.username").value(username));
        String identifier = switch (mode) {
            case "email" -> email.toUpperCase();
            case "uppercaseUsername" -> username.toUpperCase();
            case "spacedUsername" -> "  " + username + "  ";
            default -> username;
        };
        var login = objectMapper.writeValueAsString(java.util.Map.of("identifier", identifier, "password", password));
        mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(login))
                .andExpect(status().isOk()).andExpect(jsonPath("$.username").value(username))
                .andExpect(jsonPath("$.email").value(email)).andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    @WithAnonymousUser
    void usernameIsUniqueIgnoringCaseEvenForDifferentEmails() throws Exception {
        String username = "unique_" + java.util.UUID.randomUUID().toString().substring(0, 8);
        var registration = objectMapper.createObjectNode().put("username", username).put("email", username + "@example.test")
                .put("password", "Username-password-2026!").put("displayName", "Seller");
        mvc.perform(post("/api/v1/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(registration.toString()))
                .andExpect(status().isCreated());
        registration.put("username", username.toUpperCase()).put("email", username + "-other@example.test");
        mvc.perform(post("/api/v1/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(registration.toString()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
    }

    @Test
    void migrationAssignsUsernameToExistingM1Seller() {
        assertThat(dsl.select(USERS.USERNAME).from(USERS).where(USERS.EMAIL.eq("seller@marketplace.test"))
                .fetchSingle(USERS.USERNAME)).isEqualTo("user_1");
    }
}
