package com.brokerage.order.api;

import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.brokerage.asset.domain.Asset;
import com.brokerage.asset.domain.InsufficientBalanceException;
import com.brokerage.customer.domain.CustomerNotFoundException;
import com.brokerage.order.application.OrderService;
import com.brokerage.order.application.PlaceOrderCommand;
import com.brokerage.order.domain.IdempotencyKeyReusedException;
import com.brokerage.order.domain.Order;
import com.brokerage.order.domain.OrderNotFoundException;
import com.brokerage.order.domain.OrderNotPendingException;
import com.brokerage.order.domain.OrderSearchCriteria;
import com.brokerage.order.domain.OrderSide;
import com.brokerage.order.domain.OrderStatus;
import com.brokerage.order.domain.UnsupportedAssetException;
import com.brokerage.support.TestData;
import com.brokerage.support.WithApiSecurity;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(OrderController.class)
@WithApiSecurity
class OrderControllerTest {

    private static final long CUSTOMER_ID = 7L;
    private static final String ORDERS = "/api/v1/customers/7/orders";
    private static final Instant CREATED = Instant.parse("2026-01-01T01:01:01Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrderService orderService;

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.with(TestData.adminPrincipal()));
    }

    private static Order order(long id, OrderStatus status) {
        Asset tryAsset = Asset.holding(CUSTOMER_ID, "TRY", new BigDecimal("10000"));
        Order order = Order.place(CUSTOMER_ID, "THYAO", OrderSide.BUY, new BigDecimal("5"), new BigDecimal("312.2500"),
                tryAsset, CREATED);
        if (status == OrderStatus.CANCELED) {
            order.cancel(tryAsset);
        }
        ReflectionTestUtils.setField(order, "id", id);
        return order;
    }

    private static String body(String assetName, String side, String size, String price) {
        return """
                {"assetName": %s, "orderSide": %s, "size": %s, "price": %s}"""
                .formatted(assetName, side, size, price);
    }

    @Nested
    @DisplayName("POST /orders")
    class PlaceOrder {

        @Test
        @DisplayName("201 with Location and the PENDING order; amounts without trailing zeros")
        void created() throws Exception {
            when(orderService.placeOrder(eq(CUSTOMER_ID), any(), any())).thenReturn(order(42, OrderStatus.PENDING));

            perform(post(ORDERS).contentType(APPLICATION_JSON).content(body("\"THYAO\"", "\"BUY\"", "5", "312.25")))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", endsWith("/api/v1/customers/7/orders/42")))
                    .andExpect(jsonPath("$.id").value(42))
                    .andExpect(jsonPath("$.customerId").value(7))
                    .andExpect(jsonPath("$.assetName").value("THYAO"))
                    .andExpect(jsonPath("$.orderSide").value("BUY"))
                    .andExpect(jsonPath("$.size").value(5))
                    .andExpect(jsonPath("$.price").value(312.25))
                    .andExpect(jsonPath("$.status").value("PENDING"))
                    .andExpect(jsonPath("$.createDate").value("2026-01-01T01:01:01Z"));

            verify(orderService).placeOrder(CUSTOMER_ID,
                    new PlaceOrderCommand("THYAO", OrderSide.BUY, new BigDecimal("5"), new BigDecimal("312.25")), null);
        }

        @Test
        @DisplayName("BR-22: passes the Idempotency-Key header to the service")
        void idempotencyKey() throws Exception {
            String key = "3f6c1e9a-5b7d-4c2e-9f10-2a8b4d6e8c01";
            when(orderService.placeOrder(eq(CUSTOMER_ID), any(), any())).thenReturn(order(42, OrderStatus.PENDING));

            perform(post(ORDERS).header("Idempotency-Key", key)
                    .contentType(APPLICATION_JSON).content(body("\"THYAO\"", "\"BUY\"", "5", "312.25")))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", endsWith("/api/v1/customers/7/orders/42")));

            verify(orderService).placeOrder(eq(CUSTOMER_ID), any(), eq(key));
        }

        static Stream<Arguments> invalidKeys() {
            return Stream.of(
                    Arguments.of("65 characters", "k".repeat(65)),
                    Arguments.of("a space", "two words"),
                    Arguments.of("non-ASCII", "key-ğ"));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("invalidKeys")
        @DisplayName("AC-23 (BR-22): an invalid Idempotency-Key is a 400 that names the header")
        void invalidIdempotencyKey(String description, String key) throws Exception {
            perform(post(ORDERS).header("Idempotency-Key", key)
                    .contentType(APPLICATION_JSON).content(body("\"THYAO\"", "\"BUY\"", "5", "312.25")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"));
            verifyNoInteractions(orderService);
        }

        static Stream<Arguments> invalidBodies() {
            return Stream.of(
                    Arguments.of("AC-6: fractional shares", body("\"THYAO\"", "\"BUY\"", "1.5", "10"), "size"),
                    Arguments.of("AC-6: zero price", body("\"THYAO\"", "\"BUY\"", "1", "0"), "price"),
                    Arguments.of("AC-6: 5 decimals", body("\"THYAO\"", "\"BUY\"", "1", "1.23456"), "price"),
                    Arguments.of("negative size", body("\"THYAO\"", "\"BUY\"", "-1", "10"), "size"),
                    Arguments.of("missing side", body("\"THYAO\"", "null", "1", "10"), "orderSide"),
                    Arguments.of("malformed ticker", body("\"TH YAO\"", "\"BUY\"", "1", "10"), "assetName"),
                    Arguments.of("blank ticker", body("\"\"", "\"BUY\"", "1", "10"), "assetName"));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("invalidBodies")
        @DisplayName("BR-3: 400 VALIDATION_FAILED names the invalid field")
        void validation(String description, String json, String field) throws Exception {
            perform(post(ORDERS).contentType(APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentType(APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors[*].field", hasItem(field)));
            verifyNoInteractions(orderService);
        }

        @Test
        @DisplayName("400 MALFORMED_REQUEST for unreadable JSON or an unknown side")
        void malformed() throws Exception {
            perform(post(ORDERS).contentType(APPLICATION_JSON).content("{not json"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
            perform(post(ORDERS).contentType(APPLICATION_JSON).content(body("\"THYAO\"", "\"HOLD\"", "1", "1")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        }

        static Stream<Arguments> businessFailures() {
            return Stream.of(
                    Arguments.of(new InsufficientBalanceException("TRY", BigDecimal.TEN, BigDecimal.ONE), 422,
                            "INSUFFICIENT_BALANCE"),
                    Arguments.of(new UnsupportedAssetException("TRY"), 422, "UNSUPPORTED_ASSET"),
                    Arguments.of(new IdempotencyKeyReusedException("key-1"), 422, "IDEMPOTENCY_KEY_REUSED"),
                    Arguments.of(new CustomerNotFoundException(CUSTOMER_ID), 404, "CUSTOMER_NOT_FOUND"));
        }

        @ParameterizedTest(name = "{2} -> {1}")
        @MethodSource("businessFailures")
        @DisplayName("domain errors map to status and code, with the domain message as detail")
        void businessFailure(RuntimeException failure, int httpStatus, String code) throws Exception {
            when(orderService.placeOrder(eq(CUSTOMER_ID), any(), any())).thenThrow(failure);

            perform(post(ORDERS).contentType(APPLICATION_JSON).content(body("\"THYAO\"", "\"BUY\"", "1", "1")))
                    .andExpect(status().is(httpStatus))
                    .andExpect(content().contentType(APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value(code))
                    .andExpect(jsonPath("$.detail").value(failure.getMessage()))
                    .andExpect(jsonPath("$.instance").value(ORDERS));
        }
    }

    @Nested
    @DisplayName("GET /orders")
    class ListOrders {

        private static final String FROM = "2026-03-01T00:00:00Z";
        private static final String TO = "2026-03-02T00:00:00Z";

        @Test
        @DisplayName("BR-15: forwards range, filters and paging; returns a page")
        void lists() throws Exception {
            when(orderService.searchOrders(any(), eq(1), eq(5)))
                    .thenReturn(new PageImpl<>(List.of(order(42, OrderStatus.PENDING)), PageRequest.of(1, 5), 6));

            perform(get(ORDERS).param("from", FROM).param("to", TO).param("status", "PENDING")
                    .param("orderSide", "BUY").param("assetName", "thyao").param("page", "1").param("size", "5"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].id").value(42))
                    .andExpect(jsonPath("$.page").value(1))
                    .andExpect(jsonPath("$.size").value(5))
                    .andExpect(jsonPath("$.totalElements").value(6))
                    .andExpect(jsonPath("$.totalPages").value(2));

            verify(orderService).searchOrders(new OrderSearchCriteria(CUSTOMER_ID, Instant.parse(FROM),
                    Instant.parse(TO), OrderStatus.PENDING, OrderSide.BUY, "THYAO"), 1, 5);
        }

        @Test
        @DisplayName("BR-15: defaults to the first page of 20")
        void defaultPaging() throws Exception {
            when(orderService.searchOrders(any(), anyInt(), anyInt())).thenReturn(new PageImpl<>(List.of()));

            perform(get(ORDERS).param("from", FROM).param("to", TO)).andExpect(status().isOk());

            verify(orderService).searchOrders(any(), eq(0), eq(20));
        }

        @Test
        @DisplayName("400 VALIDATION_FAILED for a missing range, a bad enum or an oversized page")
        void invalidParameters() throws Exception {
            perform(get(ORDERS).param("to", TO))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
            perform(get(ORDERS).param("from", FROM).param("to", TO).param("orderSide", "HOLD"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
            perform(get(ORDERS).param("from", FROM).param("to", TO).param("size", "101"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors[0].field").value("size"));
            verifyNoInteractions(orderService);
        }

        @Test
        @DisplayName("BR-15: 400 INVALID_DATE_RANGE when from is not before to")
        void invalidRange() throws Exception {
            perform(get(ORDERS).param("from", TO).param("to", FROM))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
        }
    }

    @Test
    @DisplayName("GET /orders/{id}: 404 ORDER_NOT_FOUND as Problem Details")
    void getNotFound() throws Exception {
        when(orderService.getOrder(CUSTOMER_ID, 99L)).thenThrow(new OrderNotFoundException(99L));

        perform(get(ORDERS + "/99"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.instance").value(ORDERS + "/99"));
    }

    @Test
    @DisplayName("DELETE /orders/{id}: 200 with the CANCELED order")
    void cancel() throws Exception {
        when(orderService.cancelOrder(CUSTOMER_ID, 42L)).thenReturn(order(42, OrderStatus.CANCELED));

        perform(delete(ORDERS + "/42"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELED"));
    }

    @Test
    @DisplayName("AC-8: DELETE on a non-pending order is 409 ORDER_NOT_PENDING")
    void cancelNotPending() throws Exception {
        when(orderService.cancelOrder(CUSTOMER_ID, 42L))
                .thenThrow(new OrderNotPendingException(42L, OrderStatus.MATCHED));

        perform(delete(ORDERS + "/42"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_PENDING"));
    }

    @Test
    @DisplayName("ADR-0003: a lock timeout is 409 CONCURRENT_UPDATE, safe to retry")
    void lockTimeout() throws Exception {
        when(orderService.cancelOrder(CUSTOMER_ID, 42L)).thenThrow(new PessimisticLockingFailureException("timeout"));

        perform(delete(ORDERS + "/42"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_UPDATE"));
    }

    @Test
    @DisplayName("unexpected failures are 500 INTERNAL_ERROR without leaking internals")
    void unexpected() throws Exception {
        when(orderService.getOrder(CUSTOMER_ID, 1L)).thenThrow(new IllegalStateException("secret internals"));

        perform(get(ORDERS + "/1"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred"));
    }
}
