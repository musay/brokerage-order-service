package com.brokerage.customer.domain;

import com.brokerage.common.domain.DomainException;
import com.brokerage.common.domain.ErrorCode;

public class CustomerNotFoundException extends DomainException {

    public CustomerNotFoundException(long customerId) {
        super(ErrorCode.CUSTOMER_NOT_FOUND, "Customer %d not found".formatted(customerId));
    }
}
