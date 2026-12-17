package com.brokerage.order.domain;

import com.brokerage.common.domain.DomainException;
import com.brokerage.common.domain.ErrorCode;

public class OrderNotFoundException extends DomainException {

    public OrderNotFoundException(long orderId) {
        super(ErrorCode.ORDER_NOT_FOUND, "Order %d not found".formatted(orderId));
    }
}
