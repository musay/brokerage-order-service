package com.brokerage.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.brokerage.common.domain.DomainException;
import com.brokerage.common.domain.ErrorCode;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class IdempotencyRecordTest {

    private final IdempotencyRecord record =
            IdempotencyRecord.of(7L, "key-1", "fingerprint-a", 42L, Instant.parse("2026-11-11T11:11:11Z"));

    @Test
    @DisplayName("BR-24: the same request gets the order the key created")
    void sameRequest() {
        assertThat(record.orderIdFor("fingerprint-a")).isEqualTo(42L);
    }

    @Test
    @DisplayName("BR-25: a different request with the same key is IDEMPOTENCY_KEY_REUSED")
    void differentRequest() {
        assertThatThrownBy(() -> record.orderIdFor("fingerprint-b"))
                .isInstanceOf(IdempotencyKeyReusedException.class)
                .hasMessage("Idempotency key key-1 was already used for a different order request")
                .extracting(e -> ((DomainException) e).errorCode())
                .isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
    }
}
