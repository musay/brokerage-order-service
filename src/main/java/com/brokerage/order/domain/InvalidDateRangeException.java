package com.brokerage.order.domain;

import com.brokerage.common.domain.DomainException;
import com.brokerage.common.domain.ErrorCode;
import java.time.Instant;

public class InvalidDateRangeException extends DomainException {

    public InvalidDateRangeException(Instant from, Instant to) {
        super(ErrorCode.INVALID_DATE_RANGE, "'from' (%s) must be before 'to' (%s)".formatted(from, to));
    }
}
