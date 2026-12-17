package com.brokerage.order.domain;

import com.brokerage.common.domain.DomainException;
import com.brokerage.common.domain.ErrorCode;

public class OrderNotPendingException extends DomainException {

    public OrderNotPendingException(Long orderId, OrderStatus status) {
        super(ErrorCode.ORDER_NOT_PENDING,
                "Order %d is %s; only PENDING orders can be canceled or matched".formatted(orderId, status));
    }
}
