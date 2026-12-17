package com.brokerage.order.api;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.brokerage.asset.domain.Asset;
import com.brokerage.common.domain.ErrorCode;
import com.brokerage.order.application.MatchResult;
import com.brokerage.order.application.MatchResult.Rejection;
import com.brokerage.order.application.OrderMatchingService;
import com.brokerage.order.domain.Order;
import com.brokerage.order.domain.OrderSide;
import com.brokerage.order.domain.OrderStatus;
import com.brokerage.support.TestData;
import com.brokerage.support.WithApiSecurity;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(OrderMatchingController.class)
@WithApiSecurity
class OrderMatchingControllerTest {

    private static final String MATCH = "/api/v1/admin/orders/match";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrderMatchingService matchingService;

    private ResultActions match(String json) throws Exception {
        return mockMvc.perform(post(MATCH).with(TestData.adminPrincipal()).contentType(APPLICATION_JSON).content(json));
    }

    private static Order matchedOrder(long id) {
        Asset tryAsset = Asset.holding(1L, "TRY", new BigDecimal("1000"));
        Order order = Order.place(1L, "THYAO", OrderSide.BUY, BigDecimal.ONE, BigDecimal.TEN, tryAsset, Instant.EPOCH);
        order.match(tryAsset, Asset.emptyHolding(1L, "THYAO"));
        ReflectionTestUtils.setField(order, "id", id);
        return order;
    }

    @Test
    @DisplayName("BR-9 to BR-11, BR-28: 200 with the matched orders and an empty rejected list")
    void matches() throws Exception {
        when(matchingService.matchOrders(List.of(2L, 1L)))
                .thenReturn(new MatchResult(List.of(matchedOrder(1), matchedOrder(2)), List.of()));

        match("""
                {"orderIds": [2, 1]}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchedOrders[0].id").value(1))
                .andExpect(jsonPath("$.matchedOrders[1].id").value(2))
                .andExpect(jsonPath("$.matchedOrders[0].status").value(OrderStatus.MATCHED.name()))
                .andExpect(jsonPath("$.rejectedOrders").isEmpty());
        verify(matchingService).matchOrders(List.of(2L, 1L));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"orderIds\": []}", "{\"orderIds\": [null]}", "{\"orderIds\": [0]}"})
    @DisplayName("400 VALIDATION_FAILED for a missing, empty or invalid id list")
    void validation(String json) throws Exception {
        match(json)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        verifyNoInteractions(matchingService);
    }

    @Test
    @DisplayName("400 VALIDATION_FAILED for more than 100 ids")
    void tooManyIds() throws Exception {
        String ids = LongStream.rangeClosed(1, 101).mapToObj(Long::toString).collect(Collectors.joining(","));

        match("{\"orderIds\": [" + ids + "]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("orderIds"));
    }

    @Test
    @DisplayName("BR-28: rejected orders are listed with their code and detail, and the response is still 200")
    void rejectedOrders() throws Exception {
        when(matchingService.matchOrders(List.of(1L, 2L, 9L))).thenReturn(new MatchResult(List.of(matchedOrder(1)),
                List.of(new Rejection(2L, ErrorCode.ORDER_NOT_PENDING, "Order 2 is MATCHED"),
                        new Rejection(9L, ErrorCode.ORDER_NOT_FOUND, "Order 9 not found"))));

        match("{\"orderIds\": [1, 2, 9]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchedOrders[0].id").value(1))
                .andExpect(jsonPath("$.rejectedOrders[0].orderId").value(2))
                .andExpect(jsonPath("$.rejectedOrders[0].code").value("ORDER_NOT_PENDING"))
                .andExpect(jsonPath("$.rejectedOrders[0].detail").value("Order 2 is MATCHED"))
                .andExpect(jsonPath("$.rejectedOrders[1].orderId").value(9))
                .andExpect(jsonPath("$.rejectedOrders[1].code").value("ORDER_NOT_FOUND"));
    }

    @Test
    @DisplayName("BR-28: 200 even when every order is rejected")
    void everyOrderRejected() throws Exception {
        when(matchingService.matchOrders(List.of(9L))).thenReturn(new MatchResult(List.of(),
                List.of(new Rejection(9L, ErrorCode.ORDER_NOT_FOUND, "Order 9 not found"))));

        match("{\"orderIds\": [9]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchedOrders").isEmpty())
                .andExpect(jsonPath("$.rejectedOrders[0].code").value("ORDER_NOT_FOUND"));
    }

    @Test
    @DisplayName("BR-12: an unexpected error stops the request with 500 INTERNAL_ERROR")
    void unexpectedError() throws Exception {
        when(matchingService.matchOrders(List.of(1L))).thenThrow(new IllegalStateException("database is gone"));

        match("{\"orderIds\": [1]}")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }
}
