package com.brokerage.order.api;

import com.brokerage.order.application.PlaceOrderCommand;
import com.brokerage.order.domain.Order;
import com.brokerage.order.domain.OrderSide;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

public record PlaceOrderRequest(

        @Schema(example = "THYAO", description = "case-insensitive; TRY is not allowed")
        @NotBlank
        @Pattern(regexp = "^[A-Za-z0-9.]{1,12}$", message = "must be 1-12 letters, digits or dots")
        String assetName,

        @Schema(example = "BUY")
        @NotNull
        OrderSide orderSide,

        @Schema(example = "10", description = "Number of shares")
        @NotNull
        @Positive
        @Digits(integer = 15, fraction = 0, message = "must be a whole number of shares")
        BigDecimal size,

        @Schema(example = "312.25", description = "TRY per share, at most 4 decimals")
        @NotNull
        @Positive
        @Digits(integer = 15, fraction = Order.MAX_PRICE_SCALE, message = "must have at most 4 decimals")
        BigDecimal price) {

    PlaceOrderCommand toCommand() {
        return new PlaceOrderCommand(assetName, orderSide, size, price);
    }
}
