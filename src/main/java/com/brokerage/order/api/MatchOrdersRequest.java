package com.brokerage.order.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

public record MatchOrdersRequest(
        @NotEmpty
        @Size(max = 100)
        List<@NotNull @Positive Long> orderIds) {
}
