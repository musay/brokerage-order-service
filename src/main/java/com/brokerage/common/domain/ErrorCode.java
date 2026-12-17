package com.brokerage.common.domain;

public enum ErrorCode {
    CUSTOMER_NOT_FOUND(Kind.NOT_FOUND),
    ORDER_NOT_FOUND(Kind.NOT_FOUND),
    ORDER_NOT_PENDING(Kind.CONFLICT),
    CONCURRENT_UPDATE(Kind.CONFLICT),
    INSUFFICIENT_BALANCE(Kind.BUSINESS_RULE),
    UNSUPPORTED_ASSET(Kind.BUSINESS_RULE),
    IDEMPOTENCY_KEY_REUSED(Kind.BUSINESS_RULE),
    INVALID_DATE_RANGE(Kind.INVALID_INPUT);

    public enum Kind {
        NOT_FOUND,
        CONFLICT,
        BUSINESS_RULE,
        INVALID_INPUT
    }

    private final Kind kind;

    ErrorCode(Kind kind) {
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
