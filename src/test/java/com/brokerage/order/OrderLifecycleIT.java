package com.brokerage.order;

import static com.brokerage.support.TestData.asAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.brokerage.support.IntegrationTest;
import com.brokerage.support.TestData;
import com.brokerage.support.TestData.TestCustomer;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The acceptance criteria end to end: HTTP, security, transactions and the real schema. */
@IntegrationTest
class OrderLifecycleIT {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private TestData testData;

    private TestCustomer alice;

    @BeforeEach
    void setUp() {
        alice = testData.customer(Map.of("TRY", "1000"));
    }

    private ResultActions place(TestCustomer customer, String assetName, String side, String size, String price)
            throws Exception {
        return mockMvc.perform(orderRequest(customer, assetName, side, size, price));
    }

    private ResultActions placeWithKey(TestCustomer customer, String key, String assetName, String side, String size,
            String price) throws Exception {
        return mockMvc.perform(orderRequest(customer, assetName, side, size, price).header("Idempotency-Key", key));
    }

    private static MockHttpServletRequestBuilder orderRequest(TestCustomer customer, String assetName, String side,
            String size, String price) {
        return post(customer.path() + "/orders").with(customer.auth())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"assetName": "%s", "orderSide": "%s", "size": %s, "price": %s}"""
                        .formatted(assetName, side, size, price));
    }

    private static long idOf(ResultActions response) throws Exception {
        return ((Number) JsonPath.read(response.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }

    private ResultActions listAll(TestCustomer customer) throws Exception {
        Instant now = Instant.now();
        return mockMvc.perform(get(customer.path() + "/orders").with(customer.auth())
                .param("from", now.minus(1, ChronoUnit.HOURS).toString())
                .param("to", now.plus(1, ChronoUnit.HOURS).toString()));
    }

    private long placed(TestCustomer customer, String assetName, String side, String size, String price)
            throws Exception {
        String body = place(customer, assetName, side, size, price)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private ResultActions match(long... orderIds) throws Exception {
        StringBuilder ids = new StringBuilder();
        for (long id : orderIds) {
            ids.append(ids.isEmpty() ? "" : ",").append(id);
        }
        return mockMvc.perform(post("/api/v1/admin/orders/match").with(asAdmin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"orderIds\": [" + ids + "]}"));
    }

    /** Checks a holding through the public API: size and usableSize. */
    private void expectHolding(TestCustomer customer, String assetName, double size, double usableSize)
            throws Exception {
        mockMvc.perform(get(customer.path() + "/assets").param("assetName", assetName).with(customer.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].size").value(size))
                .andExpect(jsonPath("$[0].usableSize").value(usableSize));
    }

    @Test
    @DisplayName("AC-1, AC-7: a BUY reserves TRY, canceling releases it, and the order is kept as CANCELED")
    void placeAndCancel() throws Exception {
        long orderId = placed(alice, "THYAO", "BUY", "5", "100");
        expectHolding(alice, "TRY", 1000, 500);

        mockMvc.perform(delete(alice.path() + "/orders/" + orderId).with(alice.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELED"));
        expectHolding(alice, "TRY", 1000, 1000);
        mockMvc.perform(get(alice.path() + "/orders/" + orderId).with(alice.auth()))
                .andExpect(jsonPath("$.status").value("CANCELED"));
    }

    @Test
    @DisplayName("AC-2, AC-4, AC-5: rejected orders return 422 and leave no trace")
    void rejectedOrders() throws Exception {
        place(alice, "THYAO", "BUY", "11", "100")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_BALANCE"));
        place(alice, "GARAN", "SELL", "1", "50")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_BALANCE"));
        place(alice, "TRY", "BUY", "1", "1")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ASSET"));

        expectHolding(alice, "TRY", 1000, 1000);
        Instant now = Instant.now();
        mockMvc.perform(get(alice.path() + "/orders").with(alice.auth())
                        .param("from", now.minus(1, ChronoUnit.HOURS).toString())
                        .param("to", now.plus(1, ChronoUnit.HOURS).toString()))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    @DisplayName("AC-9, AC-10, AC-3: buy, match, sell, match; balances settle at each step")
    void fullLifecycle() throws Exception {
        long buy = placed(alice, "THYAO", "BUY", "5", "100");
        match(buy).andExpect(status().isOk()).andExpect(jsonPath("$.matchedOrders[0].status").value("MATCHED"));
        expectHolding(alice, "TRY", 500, 500);
        expectHolding(alice, "THYAO", 5, 5);

        long sell = placed(alice, "thyao", "SELL", "4", "120");
        expectHolding(alice, "THYAO", 5, 1);

        match(sell).andExpect(status().isOk());
        expectHolding(alice, "THYAO", 1, 1);
        expectHolding(alice, "TRY", 980, 980);
    }

    @Test
    @DisplayName("AC-11, AC-8: a non-pending order is rejected while the others are matched; matched orders cannot be canceled")
    void nonPendingOrderIsRejected() throws Exception {
        long matched = placed(alice, "THYAO", "BUY", "1", "100");
        match(matched).andExpect(status().isOk());
        long pending = placed(alice, "THYAO", "BUY", "2", "100");
        expectHolding(alice, "TRY", 900, 700);

        match(pending, matched)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchedOrders.length()").value(1))
                .andExpect(jsonPath("$.matchedOrders[0].id").value(pending))
                .andExpect(jsonPath("$.matchedOrders[0].status").value("MATCHED"))
                .andExpect(jsonPath("$.rejectedOrders.length()").value(1))
                .andExpect(jsonPath("$.rejectedOrders[0].orderId").value(matched))
                .andExpect(jsonPath("$.rejectedOrders[0].code").value("ORDER_NOT_PENDING"));
        expectHolding(alice, "TRY", 700, 700);
        expectHolding(alice, "THYAO", 3, 3);

        mockMvc.perform(delete(alice.path() + "/orders/" + matched).with(alice.auth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_PENDING"));
    }

    @Test
    @DisplayName("AC-24 (BR-12, BR-28): a missing order is rejected with ORDER_NOT_FOUND and the others are matched")
    void missingOrderIsRejected() throws Exception {
        long pending = placed(alice, "THYAO", "BUY", "5", "100");

        match(pending, Long.MAX_VALUE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchedOrders[0].id").value(pending))
                .andExpect(jsonPath("$.rejectedOrders.length()").value(1))
                .andExpect(jsonPath("$.rejectedOrders[0].orderId").value(Long.MAX_VALUE))
                .andExpect(jsonPath("$.rejectedOrders[0].code").value("ORDER_NOT_FOUND"));
        expectHolding(alice, "TRY", 500, 500);
        expectHolding(alice, "THYAO", 5, 5);
    }

    @Test
    @DisplayName("AC-25 (BR-12, BR-28): resending a match changes nothing and rejects every order as not pending")
    void resentMatchChangesNothing() throws Exception {
        long first = placed(alice, "THYAO", "BUY", "1", "100");
        long second = placed(alice, "GARAN", "BUY", "2", "50");
        match(first, second).andExpect(status().isOk()).andExpect(jsonPath("$.matchedOrders.length()").value(2));

        match(first, second)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchedOrders").isEmpty())
                .andExpect(jsonPath("$.rejectedOrders[0].orderId").value(first))
                .andExpect(jsonPath("$.rejectedOrders[0].code").value("ORDER_NOT_PENDING"))
                .andExpect(jsonPath("$.rejectedOrders[1].orderId").value(second))
                .andExpect(jsonPath("$.rejectedOrders[1].code").value("ORDER_NOT_PENDING"));
        expectHolding(alice, "TRY", 800, 800);
        expectHolding(alice, "THYAO", 1, 1);
        expectHolding(alice, "GARAN", 2, 2);
    }

    @Test
    @DisplayName("BR-15: lists the customer's orders newest first, with filters")
    void listing() throws Exception {
        long first = placed(alice, "THYAO", "BUY", "1", "10");
        long second = placed(alice, "GARAN", "BUY", "1", "10");
        Instant now = Instant.now();

        mockMvc.perform(get(alice.path() + "/orders").with(alice.auth())
                        .param("from", now.minus(1, ChronoUnit.HOURS).toString())
                        .param("to", now.plus(1, ChronoUnit.HOURS).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").value(second))
                .andExpect(jsonPath("$.content[1].id").value(first));
        mockMvc.perform(get(alice.path() + "/orders").with(alice.auth())
                        .param("from", now.minus(1, ChronoUnit.HOURS).toString())
                        .param("to", now.plus(1, ChronoUnit.HOURS).toString())
                        .param("assetName", "garan"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(second));
    }

    @Test
    @DisplayName("AC-18 (BR-23, BR-24): a retry with the same key returns the same order and reserves once")
    void retryWithSameKey() throws Exception {
        ResultActions first = placeWithKey(alice, "key-18", "THYAO", "BUY", "5", "100").andExpect(status().isCreated());
        long orderId = idOf(first);
        String location = first.andReturn().getResponse().getHeader("Location");

        // Formatted differently, but the same order (BR-23).
        placeWithKey(alice, "key-18", "thyao", "BUY", "5", "100.00")
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", location))
                .andExpect(jsonPath("$.id").value(orderId))
                .andExpect(jsonPath("$.status").value("PENDING"));

        expectHolding(alice, "TRY", 1000, 500);
        listAll(alice).andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    @DisplayName("AC-19 (BR-25): the same key with a different order is rejected and changes nothing")
    void sameKeyDifferentOrder() throws Exception {
        placeWithKey(alice, "key-19", "THYAO", "BUY", "5", "100").andExpect(status().isCreated());

        placeWithKey(alice, "key-19", "THYAO", "BUY", "6", "100")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        expectHolding(alice, "TRY", 1000, 500);
        listAll(alice).andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    @DisplayName("AC-21 (BR-22): keys belong to the customer, so another customer can use the same key")
    void keysBelongToTheCustomer() throws Exception {
        TestCustomer bob = testData.customer(Map.of("TRY", "1000"));

        long alicesOrder = idOf(placeWithKey(alice, "shared-key", "THYAO", "BUY", "5", "100")
                .andExpect(status().isCreated()));
        long bobsOrder = idOf(placeWithKey(bob, "shared-key", "THYAO", "BUY", "5", "100")
                .andExpect(status().isCreated()));

        assertThat(bobsOrder).isNotEqualTo(alicesOrder);
        expectHolding(bob, "TRY", 1000, 500);
    }

    @Test
    @DisplayName("AC-22 (BR-27): a rejected request stores no key, so its retry is evaluated again")
    void rejectedThenRetried() throws Exception {
        long blocking = placed(alice, "GARAN", "BUY", "7", "100");

        placeWithKey(alice, "key-22", "THYAO", "BUY", "5", "100")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_BALANCE"));
        mockMvc.perform(delete(alice.path() + "/orders/" + blocking).with(alice.auth()))
                .andExpect(status().isOk());

        placeWithKey(alice, "key-22", "THYAO", "BUY", "5", "100").andExpect(status().isCreated());
        expectHolding(alice, "TRY", 1000, 500);
    }
}
