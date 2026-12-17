package com.brokerage.order.domain;

import com.brokerage.common.domain.DomainException;
import com.brokerage.common.domain.ErrorCode;

public class IdempotencyKeyReusedException extends DomainException {

    public IdempotencyKeyReusedException(String idempotencyKey) {
        super(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                "Idempotency key %s was already used for a different order request".formatted(idempotencyKey));
    }
}
