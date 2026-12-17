package com.brokerage.order.api;

import com.brokerage.common.domain.Amounts;
import com.brokerage.order.domain.Order;
import com.brokerage.order.domain.OrderSide;
import com.brokerage.order.domain.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;

public record OrderResponse(Long id, Long customerId, String assetName, OrderSide orderSide, BigDecimal size,
        BigDecimal price, OrderStatus status, Instant createDate) {

    public static OrderResponse from(Order order) {
        return new OrderResponse(order.getId(), order.getCustomerId(), order.getAssetName(), order.getOrderSide(),
                Amounts.normalize(order.getSize()), Amounts.normalize(order.getPrice()), order.getStatus(),
                order.getCreateDate());
    }
}
