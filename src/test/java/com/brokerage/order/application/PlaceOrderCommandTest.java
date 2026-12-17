package com.brokerage.order.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.brokerage.order.domain.OrderSide;
import java.math.BigDecimal;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class PlaceOrderCommandTest {

    private static final PlaceOrderCommand BUY = command("THYAO", OrderSide.BUY, "10", "111.11");

    private static PlaceOrderCommand command(String assetName, OrderSide side, String size, String price) {
        return new PlaceOrderCommand(assetName, side, new BigDecimal(size), new BigDecimal(price));
    }

    @Test
    @DisplayName("BR-23: the fingerprint ignores ticker case, padding and trailing zeros")
    void sameRequest() {
        assertThat(command(" thyao ", OrderSide.BUY, "10.00", "111.1100").fingerprint())
                .isEqualTo(BUY.fingerprint());
    }

    static Stream<Arguments> differentRequests() {
        return Stream.of(
                Arguments.of("another asset", command("GARAN", OrderSide.BUY, "10", "111.11")),
                Arguments.of("the other side", command("THYAO", OrderSide.SELL, "10", "111.11")),
                Arguments.of("another size", command("THYAO", OrderSide.BUY, "11", "111.11")),
                Arguments.of("another price", command("THYAO", OrderSide.BUY, "10", "111.12")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("differentRequests")
    @DisplayName("BR-25: any change to the order changes the fingerprint")
    void differentRequest(String change, PlaceOrderCommand other) {
        assertThat(other.fingerprint()).isNotEqualTo(BUY.fingerprint());
    }

    @Test
    @DisplayName("ADR-0007: the fingerprint is a SHA-256 hex digest that fits the key table")
    void format() {
        assertThat(BUY.fingerprint()).matches("[0-9a-f]{64}");
    }
}
