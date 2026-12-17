package com.brokerage.order.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.brokerage.asset.domain.Asset;
import com.brokerage.common.config.ClockConfig;
import com.brokerage.customer.application.CustomerService;
import com.brokerage.customer.domain.Customer;
import com.brokerage.customer.infrastructure.CustomerRepository;
import com.brokerage.order.application.OrderService;
import com.brokerage.order.domain.Order;
import com.brokerage.order.domain.OrderSearchCriteria;
import com.brokerage.order.domain.OrderSide;
import com.brokerage.order.domain.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
@Import({OrderService.class, CustomerService.class, ClockConfig.class})
class OrderSearchTest {

    private static final Instant T1 = Instant.parse("2026-11-11T11:11:11Z");
    private static final Instant T2 = Instant.parse("2026-11-11T12:11:11Z");
    private static final Instant T3 = Instant.parse("2026-11-11T13:11:11Z");

    @Autowired
    private OrderService orderService;
    @Autowired
    private OrderRepository orders;
    @Autowired
    private CustomerRepository customers;

    private long alice;
    private long bob;

    @BeforeEach
    void setUp() {
        alice = customers.save(new Customer("alice", "hash")).getId();
        bob = customers.save(new Customer("bob", "hash")).getId();
    }

    /** The funding asset is a throwaway: these tests are about the order rows only. */
    private Order orderAt(long customerId, String assetName, OrderSide side, Instant createDate) {
        Asset funding = Asset.holding(customerId, side.fundingAssetName(assetName), new BigDecimal("1000000"));
        return orders.save(Order.place(customerId, assetName, side, BigDecimal.ONE, BigDecimal.TEN, funding, createDate));
    }

    private Page<Order> search(OrderSearchCriteria criteria) {
        return orderService.searchOrders(criteria, 0, 20);
    }

    @Test
    @DisplayName("AC-13 (BR-15): from is inclusive, to is exclusive, newest first")
    void halfOpenRangeNewestFirst() {
        Order at10 = orderAt(alice, "THYAO", OrderSide.BUY, T1);
        Order at11 = orderAt(alice, "THYAO", OrderSide.BUY, T2);
        orderAt(alice, "THYAO", OrderSide.BUY, T3);

        Page<Order> page = search(new OrderSearchCriteria(alice, T1, T3, null, null, null));

        assertThat(page.getContent()).extracting(Order::getId).containsExactly(at11.getId(), at10.getId());
    }

    @Test
    @DisplayName("BR-15: never returns another customer's orders")
    void ownerOnly() {
        Order mine = orderAt(alice, "THYAO", OrderSide.BUY, T1);
        orderAt(bob, "THYAO", OrderSide.BUY, T1);

        assertThat(search(new OrderSearchCriteria(alice, T1, T3, null, null, null)).getContent())
                .extracting(Order::getId).containsExactly(mine.getId());
    }

    @Test
    @DisplayName("BR-15: status, side and asset filters combine")
    void filters() {
        Order buyThyao = orderAt(alice, "THYAO", OrderSide.BUY, T1);
        Order sellThyao = orderAt(alice, "THYAO", OrderSide.SELL, T1);
        Order buyGaran = orderAt(alice, "GARAN", OrderSide.BUY, T2);
        Asset tryFunding = Asset.holding(alice, "TRY", BigDecimal.TEN);
        tryFunding.reserve(BigDecimal.TEN);
        buyGaran.cancel(tryFunding);
        orders.save(buyGaran);

        assertThat(search(new OrderSearchCriteria(alice, T1, T3, OrderStatus.CANCELED, null, null)).getContent())
                .extracting(Order::getId).containsExactly(buyGaran.getId());
        assertThat(search(new OrderSearchCriteria(alice, T1, T3, null, OrderSide.SELL, null)).getContent())
                .extracting(Order::getId).containsExactly(sellThyao.getId());
        assertThat(search(new OrderSearchCriteria(alice, T1, T3, OrderStatus.PENDING, OrderSide.BUY, "thyao"))
                .getContent()).extracting(Order::getId).containsExactly(buyThyao.getId());
    }

    @Test
    @DisplayName("BR-15: results are paged")
    void paging() {
        orderAt(alice, "THYAO", OrderSide.BUY, T1);
        Order at11 = orderAt(alice, "THYAO", OrderSide.BUY, T2);
        Order at12 = orderAt(alice, "THYAO", OrderSide.BUY, T3);

        Page<Order> first = orderService.searchOrders(
                new OrderSearchCriteria(alice, T1, T3.plusSeconds(1), null, null, null), 0, 2);

        assertThat(first.getTotalElements()).isEqualTo(3);
        assertThat(first.getTotalPages()).isEqualTo(2);
        assertThat(first.getContent()).extracting(Order::getId).containsExactly(at12.getId(), at11.getId());
    }

    @Test
    @DisplayName("BR-20: an order is only found together with its owner")
    void findsWithOwnerOnly() {
        Order bobs = orderAt(bob, "THYAO", OrderSide.BUY, T1);

        assertThat(orders.findByIdAndCustomerId(bobs.getId(), alice)).isEmpty();
        assertThat(orders.findWithLockByIdAndCustomerId(bobs.getId(), bob)).contains(bobs);
    }
}
