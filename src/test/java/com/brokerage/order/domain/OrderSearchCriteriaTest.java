package com.brokerage.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OrderSearchCriteriaTest {

    private static final Instant TIME = Instant.parse("2026-11-11T11:11:11Z");

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    @DisplayName("BR-15: 'from' must be strictly before 'to'")
    void rejectsEmptyOrReversedRange(long secondsAfterFrom) {
        assertThatThrownBy(() -> new OrderSearchCriteria(1L, TIME, TIME.plusSeconds(secondsAfterFrom), null, null, null))
                .isInstanceOf(InvalidDateRangeException.class);
    }

    @Test
    @DisplayName("BR-15: the asset filter is normalized, and a blank one means no filter")
    void normalizesAssetFilter() {
        assertThat(new OrderSearchCriteria(1L, TIME, TIME.plusSeconds(1), null, null, " thyao ").assetName())
                .isEqualTo("THYAO");
        assertThat(new OrderSearchCriteria(1L, TIME, TIME.plusSeconds(1), null, null, " ").assetName()).isNull();
    }
}
