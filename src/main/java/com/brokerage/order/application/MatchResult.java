package com.brokerage.order.application;

import com.brokerage.common.domain.ErrorCode;
import com.brokerage.order.domain.Order;
import java.util.List;

public record MatchResult(List<Order> matched, List<Rejection> rejected) {

    public MatchResult {
        matched = List.copyOf(matched);
        rejected = List.copyOf(rejected);
    }

    public record Rejection(long orderId, ErrorCode code, String detail) {
    }
}
