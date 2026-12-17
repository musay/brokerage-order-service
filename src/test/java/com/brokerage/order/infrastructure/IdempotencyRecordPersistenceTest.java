package com.brokerage.order.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.brokerage.asset.domain.Asset;
import com.brokerage.customer.domain.Customer;
import com.brokerage.customer.infrastructure.CustomerRepository;
import com.brokerage.order.domain.IdempotencyRecord;
import com.brokerage.order.domain.Order;
import com.brokerage.order.domain.OrderSide;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
class IdempotencyRecordPersistenceTest {

    private static final Instant NOW = Instant.parse("2026-11-11T11:11:11Z");
    private static final String FINGERPRINT = "a".repeat(64);

    @Autowired
    private IdempotencyRecordRepository records;
    @Autowired
    private OrderRepository orders;
    @Autowired
    private CustomerRepository customers;
    @Autowired
    private EntityManager entityManager;

    private long john;
    private long alice;

    @BeforeEach
    void setUp() {
        john = customers.save(new Customer("john", "hash")).getId();
        alice = customers.save(new Customer("alice", "hash")).getId();
    }

    private long order(long customerId) {
        Asset tryAsset = Asset.holding(customerId, "TRY", new BigDecimal("1000"));
        return orders.save(Order.place(customerId, "THYAO", OrderSide.BUY, BigDecimal.ONE, BigDecimal.TEN,
                tryAsset, NOW)).getId();
    }

    @Test
    @DisplayName("BR-23: a stored key is found again by customer and key")
    void roundTrip() {
        long orderId = order(john);
        records.save(IdempotencyRecord.of(john, "key-1", FINGERPRINT, orderId, NOW));
        entityManager.flush();
        entityManager.clear();

        assertThat(records.findByCustomerIdAndIdempotencyKey(john, "key-1"))
                .get().extracting(IdempotencyRecord::getOrderId).isEqualTo(orderId);
        assertThat(records.findByCustomerIdAndIdempotencyKey(john, "key-2")).isEmpty();
    }

    @Test
    @DisplayName("BR-26: a second record for the same customer and key fails on insert, not at commit")
    void onePerCustomerAndKey() {
        records.save(IdempotencyRecord.of(john, "key-1", FINGERPRINT, order(john), NOW));
        long secondOrder = order(john);

        assertThatThrownBy(() -> records.save(IdempotencyRecord.of(john, "key-1", FINGERPRINT, secondOrder, NOW)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("BR-22: keys are scoped to the customer")
    void scopedToCustomer() {
        records.save(IdempotencyRecord.of(john, "key-1", FINGERPRINT, order(john), NOW));
        long davesOrder = order(alice);
        records.save(IdempotencyRecord.of(alice, "key-1", FINGERPRINT, davesOrder, NOW));
        entityManager.flush();

        assertThat(records.findByCustomerIdAndIdempotencyKey(alice, "key-1"))
                .get().extracting(IdempotencyRecord::getOrderId).isEqualTo(davesOrder);
    }
}
