package com.brokerage.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "idempotency_record")
public class IdempotencyRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 64)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, updatable = false, length = 64)
    private String requestHash;

    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;

    @Column(name = "create_date", nullable = false, updatable = false)
    private Instant createDate;

    protected IdempotencyRecord() {

    }

    private IdempotencyRecord(long customerId, String idempotencyKey, String requestHash, long orderId,
            Instant createDate) {
        this.customerId = customerId;
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey);
        this.requestHash = Objects.requireNonNull(requestHash);
        this.orderId = orderId;
        this.createDate = Objects.requireNonNull(createDate);
    }

    public static IdempotencyRecord of(long customerId, String idempotencyKey, String requestHash, long orderId,
            Instant createDate) {
        return new IdempotencyRecord(customerId, idempotencyKey, requestHash, orderId, createDate);
    }

    /**
     * the order this key created, provided the retry is the same request.
     *
     * @throws IdempotencyKeyReusedException if the key was used for a different request
     */
    public long orderIdFor(String requestHash) {
        if (!this.requestHash.equals(requestHash)) {
            throw new IdempotencyKeyReusedException(idempotencyKey);
        }
        return orderId;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public Long getOrderId() {
        return orderId;
    }
}
