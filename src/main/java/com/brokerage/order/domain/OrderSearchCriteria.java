package com.brokerage.order.domain;

import com.brokerage.asset.domain.Asset;
import java.time.Instant;
import java.util.Objects;

public record OrderSearchCriteria(long customerId, Instant from, Instant to, OrderStatus status,
        OrderSide orderSide, String assetName) {

    public OrderSearchCriteria {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (!from.isBefore(to)) {
            throw new InvalidDateRangeException(from, to);
        }
        assetName = assetName == null || assetName.isBlank() ? null : Asset.normalizeName(assetName);
    }
}
