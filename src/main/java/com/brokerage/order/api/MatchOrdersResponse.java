package com.brokerage.order.api;

import com.brokerage.order.application.MatchResult;
import java.util.List;

public record MatchOrdersResponse(List<OrderResponse> matchedOrders, List<RejectedOrder> rejectedOrders) {

    public record RejectedOrder(long orderId, String code, String detail) {
    }

    static MatchOrdersResponse from(MatchResult result) {
        return new MatchOrdersResponse(
                result.matched().stream().map(OrderResponse::from).toList(),
                result.rejected().stream()
                        .map(rejection -> new RejectedOrder(rejection.orderId(), rejection.code().name(),
                                rejection.detail()))
                        .toList());
    }
}
