package com.brokerage.asset.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class AssetTest {

    private static final long CUSTOMER_ID = 1L;

    private static Asset tryHolding(String size) {
        return Asset.holding(CUSTOMER_ID, Asset.TRY, new BigDecimal(size));
    }

    @Nested
    @DisplayName("reserve")
    class Reserve {

        @Test
        @DisplayName("BR-4/BR-7: lowers usableSize only")
        void lowersUsableOnly() {
            Asset asset = tryHolding("1000");

            asset.reserve(new BigDecimal("600.50"));

            assertThat(asset.getUsableSize()).isEqualByComparingTo("399.50");
            assertThat(asset.getSize()).isEqualByComparingTo("1000");
            assertThat(asset.reserved()).isEqualByComparingTo("600.50");
        }

        @Test
        @DisplayName("BR-4: the whole usable balance can be reserved")
        void exactBalance() {
            Asset asset = tryHolding("1000");

            asset.reserve(new BigDecimal("1000"));

            assertThat(asset.getUsableSize()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("BR-6: more than usable is rejected and nothing changes")
        void insufficient() {
            Asset asset = tryHolding("1000");
            asset.reserve(new BigDecimal("600"));

            assertThatThrownBy(() -> asset.reserve(new BigDecimal("400.0001")))
                    .isInstanceOf(InsufficientBalanceException.class)
                    .hasMessage("Insufficient TRY balance: required 400.0001, usable 400");
            assertThat(asset.getUsableSize()).isEqualByComparingTo("400");
            assertThat(asset.getSize()).isEqualByComparingTo("1000");
        }
    }

    @Nested
    @DisplayName("release")
    class Release {

        @Test
        @DisplayName("BR-8: returns a reservation to usableSize")
        void returnsReservation() {
            Asset asset = tryHolding("1000");
            asset.reserve(new BigDecimal("600"));

            asset.release(new BigDecimal("600"));

            assertThat(asset.getUsableSize()).isEqualByComparingTo("1000");
            assertThat(asset.getSize()).isEqualByComparingTo("1000");
        }

        @Test
        @DisplayName("BR-14: releasing more than is reserved is a bug, not a business error")
        void moreThanReserved() {
            Asset asset = tryHolding("1000");
            asset.reserve(new BigDecimal("100"));

            assertThatIllegalStateException().isThrownBy(() -> asset.release(new BigDecimal("100.01")));
            assertThat(asset.getUsableSize()).isEqualByComparingTo("900");
        }
    }

    @Nested
    @DisplayName("consumeReserved")
    class ConsumeReserved {

        @Test
        @DisplayName("BR-9/BR-10: lowers size by an amount that was already reserved")
        void lowersSize() {
            Asset asset = tryHolding("1000");
            asset.reserve(new BigDecimal("500"));

            asset.consumeReserved(new BigDecimal("500"));

            assertThat(asset.getSize()).isEqualByComparingTo("500");
            assertThat(asset.getUsableSize()).isEqualByComparingTo("500");
        }

        @Test
        @DisplayName("BR-14: settling more than is reserved is a bug, not a business error")
        void moreThanReserved() {
            Asset asset = tryHolding("1000");
            asset.reserve(new BigDecimal("100"));

            assertThatIllegalStateException().isThrownBy(() -> asset.consumeReserved(new BigDecimal("101")));
            assertThat(asset.getSize()).isEqualByComparingTo("1000");
        }
    }

    @Test
    @DisplayName("BR-9/BR-10: credit raises size and usableSize")
    void credit() {
        Asset asset = Asset.emptyHolding(CUSTOMER_ID, "THYAO");

        asset.credit(new BigDecimal("5"));

        assertThat(asset.getSize()).isEqualByComparingTo("5");
        assertThat(asset.getUsableSize()).isEqualByComparingTo("5");
    }

    static Stream<Arguments> operationsWithNonPositiveAmounts() {
        BiConsumer<Asset, BigDecimal> reserve = Asset::reserve;
        BiConsumer<Asset, BigDecimal> release = Asset::release;
        BiConsumer<Asset, BigDecimal> consume = Asset::consumeReserved;
        BiConsumer<Asset, BigDecimal> credit = Asset::credit;
        return Stream.of(reserve, release, consume, credit)
                .flatMap(op -> Stream.of(Arguments.of(op, BigDecimal.ZERO), Arguments.of(op, new BigDecimal("-1"))));
    }

    @ParameterizedTest
    @MethodSource("operationsWithNonPositiveAmounts")
    @DisplayName("every balance operation rejects zero and negative amounts")
    void rejectsNonPositiveAmounts(BiConsumer<Asset, BigDecimal> operation, BigDecimal amount) {
        Asset asset = tryHolding("1000");

        assertThatIllegalArgumentException().isThrownBy(() -> operation.accept(asset, amount));
    }

    @Test
    @DisplayName("BR-2: tickers are trimmed and upper-cased independently of the default locale")
    void normalizesNameWithRootLocale() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertThat(Asset.normalizeName(" isctr ")).isEqualTo("ISCTR");
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    @DisplayName("a holding cannot start with a negative balance")
    void negativeHolding() {
        assertThatIllegalArgumentException().isThrownBy(() -> tryHolding("-1"));
    }
}
