package com.brokerage.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.brokerage.asset.domain.Asset;
import com.brokerage.asset.domain.InsufficientBalanceException;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class OrderTest {

    private static final long CUSTOMER_ID = 1L;
    private static final Instant NOW = Instant.parse("2026-11-11T11:11:11Z");

    private static Asset holding(String assetName, String size) {
        return Asset.holding(CUSTOMER_ID, assetName, new BigDecimal(size));
    }

    private static Order buy(String assetName, String size, String price, Asset tryAsset) {
        return Order.place(CUSTOMER_ID, assetName, OrderSide.BUY, new BigDecimal(size), new BigDecimal(price), tryAsset, NOW);
    }

    private static Order sell(String assetName, String size, String price, Asset sharesAsset) {
        return Order.place(CUSTOMER_ID, assetName, OrderSide.SELL, new BigDecimal(size), new BigDecimal(price), sharesAsset, NOW);
    }

    @Nested
    @DisplayName("place")
    class Place {

        @Test
        @DisplayName("AC-1 (BR-1, BR-4, BR-7): a BUY is PENDING and reserves size x price of TRY")
        void buyReservesTry() {
            Asset tryAsset = holding("TRY", "1000");

            Order order = buy("THYAO", "5", "100", tryAsset);

            assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
            assertThat(order.getCreateDate()).isEqualTo(NOW);
            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("500");
            assertThat(tryAsset.getSize()).isEqualByComparingTo("1000");
        }

        @Test
        @DisplayName("AC-3 (BR-5, BR-7): a SELL reserves size shares")
        void sellReservesShares() {
            Asset shares = holding("THYAO", "10");

            Order order = sell("THYAO", "4", "120", shares);

            assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
            assertThat(shares.getUsableSize()).isEqualByComparingTo("6");
            assertThat(shares.getSize()).isEqualByComparingTo("10");
        }

        @Test
        @DisplayName("AC-2 (BR-4, BR-6): a BUY above usable TRY is rejected and nothing changes")
        void buyInsufficient() {
            Asset tryAsset = holding("TRY", "400");

            assertThatThrownBy(() -> buy("THYAO", "5", "100", tryAsset))
                    .isInstanceOf(InsufficientBalanceException.class)
                    .hasMessage("Insufficient TRY balance: required 500, usable 400");
            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("400");
        }

        @Test
        @DisplayName("BR-5, BR-6: a SELL above usable shares is rejected and nothing changes")
        void sellInsufficient() {
            Asset shares = holding("THYAO", "10");
            sell("THYAO", "8", "120", shares);

            assertThatThrownBy(() -> sell("THYAO", "3", "120", shares))
                    .isInstanceOf(InsufficientBalanceException.class);
            assertThat(shares.getUsableSize()).isEqualByComparingTo("2");
        }

        @Test
        @DisplayName("BR-3: price x size is exact at 4 decimals, with no rounding")
        void exactArithmetic() {
            Asset tryAsset = holding("TRY", "1000");

            buy("THYAO", "3", "33.3333", tryAsset);

            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("900.0001");
        }

        @ParameterizedTest
        @ValueSource(strings = {"TRY", "try", " Try "})
        @DisplayName("AC-5 (BR-2): TRY cannot be ordered")
        void tryIsNotTradable(String assetName) {
            Asset tryAsset = holding("TRY", "1000");

            assertThatThrownBy(() -> buy(assetName, "1", "1", tryAsset))
                    .isInstanceOf(UnsupportedAssetException.class);
            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("1000");
        }

        @Test
        @DisplayName("BR-2: the ticker is stored upper-case")
        void normalizesTicker() {
            Order order = buy(" thyao ", "1", "1", holding("TRY", "10"));

            assertThat(order.getAssetName()).isEqualTo("THYAO");
        }

        @ParameterizedTest(name = "size={0}, price={1}")
        @CsvSource({"0, 10", "-1, 10", "1.5, 10", "1, 0", "1, -0.01", "1, 1.23456"})
        @DisplayName("BR-3: the domain guards size and price even though the API validates them first")
        void rejectsInvalidSizeOrPrice(String size, String price) {
            Asset tryAsset = holding("TRY", "1000");

            assertThatIllegalArgumentException().isThrownBy(() -> buy("THYAO", size, price, tryAsset));
            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("1000");
        }

        @Test
        @DisplayName("a trailing-zero size such as 5.000 is still whole")
        void acceptsTrailingZeroSize() {
            Asset tryAsset = holding("TRY", "1000");

            buy("THYAO", "5.000", "100", tryAsset);

            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("500");
        }

        @Test
        @DisplayName("the caller must pass the funding asset of this customer and side")
        void wrongFundingAsset() {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> buy("THYAO", "1", "1", holding("THYAO", "10")));
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> buy("THYAO", "1", "1", Asset.holding(2L, "TRY", BigDecimal.TEN)));
        }
    }

    @Nested
    @DisplayName("cancel")
    class Cancel {

        @Test
        @DisplayName("AC-7 (BR-8): canceling a BUY returns the reserved TRY")
        void buyReleasesTry() {
            Asset tryAsset = holding("TRY", "1000");
            Order order = buy("THYAO", "5", "100", tryAsset);

            order.cancel(tryAsset);

            assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELED);
            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("1000");
            assertThat(tryAsset.getSize()).isEqualByComparingTo("1000");
        }

        @Test
        @DisplayName("BR-8: canceling a SELL returns the reserved shares")
        void sellReleasesShares() {
            Asset shares = holding("THYAO", "10");
            Order order = sell("THYAO", "4", "120", shares);

            order.cancel(shares);

            assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELED);
            assertThat(shares.getUsableSize()).isEqualByComparingTo("10");
        }

        @Test
        @DisplayName("AC-8 (BR-8, BR-13): a CANCELED order cannot be canceled again")
        void canceledIsFinal() {
            Asset tryAsset = holding("TRY", "1000");
            Order order = buy("THYAO", "5", "100", tryAsset);
            order.cancel(tryAsset);

            assertThatThrownBy(() -> order.cancel(tryAsset)).isInstanceOf(OrderNotPendingException.class);
            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("1000");
        }

        @Test
        @DisplayName("AC-8 (BR-8, BR-13): a MATCHED order cannot be canceled")
        void matchedCannotBeCanceled() {
            Asset tryAsset = holding("TRY", "1000");
            Asset shares = Asset.emptyHolding(CUSTOMER_ID, "THYAO");
            Order order = buy("THYAO", "5", "100", tryAsset);
            order.match(tryAsset, shares);

            assertThatThrownBy(() -> order.cancel(tryAsset)).isInstanceOf(OrderNotPendingException.class);
            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("500");
            assertThat(tryAsset.getSize()).isEqualByComparingTo("500");
        }
    }

    @Nested
    @DisplayName("match")
    class Match {

        @Test
        @DisplayName("AC-9 (BR-9, BR-11): a BUY spends the reserved TRY and credits the shares")
        void buySettles() {
            Asset tryAsset = holding("TRY", "1000");
            Asset shares = Asset.emptyHolding(CUSTOMER_ID, "THYAO");
            Order order = buy("THYAO", "5", "100", tryAsset);

            order.match(tryAsset, shares);

            assertThat(order.getStatus()).isEqualTo(OrderStatus.MATCHED);
            assertThat(tryAsset.getSize()).isEqualByComparingTo("500");
            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("500");
            assertThat(shares.getSize()).isEqualByComparingTo("5");
            assertThat(shares.getUsableSize()).isEqualByComparingTo("5");
        }

        @Test
        @DisplayName("AC-10 (BR-10): a SELL delivers the reserved shares and credits TRY")
        void sellSettles() {
            Asset shares = holding("THYAO", "10");
            Asset tryAsset = Asset.emptyHolding(CUSTOMER_ID, "TRY");
            Order order = sell("THYAO", "4", "120", shares);

            order.match(tryAsset, shares);

            assertThat(order.getStatus()).isEqualTo(OrderStatus.MATCHED);
            assertThat(shares.getSize()).isEqualByComparingTo("6");
            assertThat(shares.getUsableSize()).isEqualByComparingTo("6");
            assertThat(tryAsset.getSize()).isEqualByComparingTo("480");
            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("480");
        }

        @Test
        @DisplayName("BR-13: a MATCHED order cannot be matched again")
        void matchedIsFinal() {
            Asset tryAsset = holding("TRY", "1000");
            Asset shares = Asset.emptyHolding(CUSTOMER_ID, "THYAO");
            Order order = buy("THYAO", "5", "100", tryAsset);
            order.match(tryAsset, shares);

            assertThatThrownBy(() -> order.match(tryAsset, shares)).isInstanceOf(OrderNotPendingException.class);
            assertThat(shares.getSize()).isEqualByComparingTo("5");
        }

        @Test
        @DisplayName("BR-13: a CANCELED order cannot be matched")
        void canceledCannotBeMatched() {
            Asset tryAsset = holding("TRY", "1000");
            Order order = buy("THYAO", "5", "100", tryAsset);
            order.cancel(tryAsset);

            assertThatThrownBy(() -> order.match(tryAsset, Asset.emptyHolding(CUSTOMER_ID, "THYAO")))
                    .isInstanceOf(OrderNotPendingException.class);
            assertThat(tryAsset.getSize()).isEqualByComparingTo("1000");
        }

        @Test
        @DisplayName("the caller must pass this customer's TRY and traded asset")
        void wrongAssets() {
            Asset tryAsset = holding("TRY", "1000");
            Order order = buy("THYAO", "5", "100", tryAsset);

            assertThatIllegalArgumentException()
                    .isThrownBy(() -> order.match(tryAsset, Asset.emptyHolding(CUSTOMER_ID, "GARAN")));
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> order.match(Asset.emptyHolding(2L, "TRY"), Asset.emptyHolding(CUSTOMER_ID, "THYAO")));
            assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        }
    }
}
