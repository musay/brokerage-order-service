package com.brokerage.order.domain;

/** Order lifecycle: PENDING -> MATCHED or PENDING -> CANCELED. Both outcomes are final (BR-13). */
public enum OrderStatus {
    PENDING,
    MATCHED,
    CANCELED
}
