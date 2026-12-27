package com.marketplace;

import com.marketplace.client.OpenLibraryClient;
import com.marketplace.controller.BookMetadataController;
import com.marketplace.exception.GlobalExceptionHandler;
import com.marketplace.service.BookMetadataService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class BookMetadataTests {
    private static final String PATH = "/api/v1/products/books/";
    private static final String SEARCH = """
            {"docs":[{"author_name":["First","Second"],"editions":{"docs":[
              {"isbn":["9789735050597"],"title":"Wrong edition"},
              {"isbn":["0140328726"],"title":"Matching edition","key":"/books/OL7353617M",
               "language":["rum"],"publisher":["Puffin"],"publish_date":["October 1, 1988"]}
            ]}}]}
            """;

    private MockRestServiceServer server;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        var builder = RestClient.builder().baseUrl("https://openlibrary.org");
        server = MockRestServiceServer.bindTo(builder).build();
        var service = new BookMetadataService(new OpenLibraryClient(builder.build()));
        mvc = MockMvcBuilders.standaloneSetup(new BookMetadataController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void matchesExactEditionAndCachesByNormalizedIsbn() throws Exception {
        server.expect(requestTo(containsString("9780140328721")))
                .andRespond(withSuccess(SEARCH, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://openlibrary.org/books/OL7353617M.json"))
                .andRespond(withSuccess("{\"key\":\"/books/OL7353617M\",\"number_of_pages\":96}", MediaType.APPLICATION_JSON));
        for (String id : new String[]{"0-14-032872-6", "9780140328721"}) {
            mvc.perform(get(PATH + id)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.isbn").value("9780140328721"))
                    .andExpect(jsonPath("$.title").value("Matching edition"))
                    .andExpect(jsonPath("$.author").value("First, Second"))
                    .andExpect(jsonPath("$.language").value("Română"))
                    .andExpect(jsonPath("$.publisher").value("Puffin"))
                    .andExpect(jsonPath("$.publicationYear").value(1988))
                    .andExpect(jsonPath("$.pageCount").value(96));
        }
        server.verify();
    }

    @Test
    void retainsMetadataIfEditionDetailsFail() throws Exception {
        server.expect(requestTo(containsString("search.json"))).andRespond(withSuccess(SEARCH, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("OL7353617M.json"))).andRespond(withServerError());
        mvc.perform(get(PATH + "9780140328721")).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Matching edition")).andExpect(jsonPath("$.pageCount").isEmpty());
        server.verify();
    }

    @Test
    void rejectsOtherEditionsAndCachesMisses() throws Exception {
        server.expect(requestTo(containsString("9780306406157"))).andRespond(withSuccess(SEARCH, MediaType.APPLICATION_JSON));
        for (String id : new String[]{"0306406152", "9780306406157"}) {
            mvc.perform(get(PATH + id)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
        server.verify();
    }

    @Test
    void handlesProviderLimitsAndThrottlesFurtherRequests() throws Exception {
        server.expect(requestTo(containsString("9780306406157"))).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        for (String id : new String[]{"0306406152", "9780140328721"}) {
            mvc.perform(get(PATH + id)).andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("BOOK_LOOKUP_UNAVAILABLE"));
        }
        server.verify();
    }
}
