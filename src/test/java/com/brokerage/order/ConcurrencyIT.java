package com.brokerage.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import com.brokerage.asset.domain.Asset;
import com.brokerage.asset.domain.InsufficientBalanceException;
import com.brokerage.common.domain.ErrorCode;
import com.brokerage.order.application.MatchResult;
import com.brokerage.order.application.MatchResult.Rejection;
import com.brokerage.order.application.OrderMatchingService;
import com.brokerage.order.application.OrderService;
import com.brokerage.order.application.PlaceOrderCommand;
import com.brokerage.order.domain.IdempotencyKeyReusedException;
import com.brokerage.order.domain.Order;
import com.brokerage.order.domain.OrderNotPendingException;
import com.brokerage.order.domain.OrderSide;
import com.brokerage.order.domain.OrderStatus;
import com.brokerage.order.infrastructure.OrderRepository;
import com.brokerage.support.IntegrationTest;
import com.brokerage.support.TestData;
import com.brokerage.support.TestData.TestCustomer;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.ConcurrencyFailureException;

/**
 * real concurrency: real transactions, real row locks, no mocks. A start gate releases
 * every thread at the same moment, so the requests genuinely race.
 */
@IntegrationTest
class ConcurrencyIT {

    @Autowired
    private OrderService orderService;
    @Autowired
    private OrderMatchingService matchingService;
    @Autowired
    private OrderRepository orders;
    @Autowired
    private TestData testData;

    /** Runs all tasks at once and returns each outcome. the result or the exception it threw. */
    private static List<Object> race(List<Callable<?>> tasks) throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        try {
            CountDownLatch startGate = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (Callable<?> task : tasks) {
                futures.add(pool.submit(() -> {
                    startGate.await();
                    return task.call();
                }));
            }
            startGate.countDown();
            List<Object> outcomes = new ArrayList<>();
            for (Future<?> future : futures) {
                try {
                    outcomes.add(future.get(30, TimeUnit.SECONDS));
                } catch (ExecutionException e) {
                    outcomes.add(e.getCause());
                } catch (java.util.concurrent.TimeoutException e) {
                    throw new AssertionError("A racing request did not finish (deadlock?)", e);
                }
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("AC-12 (BR-14): 20 concurrent 100-TRY BUYs against 1,000 TRY: exactly 10 succeed")
    void concurrentBuysNeverOverdraw() throws InterruptedException {
        TestCustomer customer = testData.customer(Map.of("TRY", "1000"));
        PlaceOrderCommand buy = new PlaceOrderCommand("THYAO", OrderSide.BUY, BigDecimal.ONE, new BigDecimal("100"));
        List<Callable<?>> buys = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            buys.add(() -> orderService.placeOrder(customer.id(), buy, null));
        }

        List<Object> outcomes = race(buys);

        assertThat(outcomes).filteredOn(Order.class::isInstance).hasSize(10);
        assertThat(outcomes).filteredOn(InsufficientBalanceException.class::isInstance).hasSize(10);
        Asset tryAsset = testData.asset(customer.id(), "TRY");
        assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("0");
        assertThat(tryAsset.getSize()).isEqualByComparingTo("1000");
        assertThat(orders.findAll()).filteredOn(o -> o.getCustomerId() == customer.id()).hasSize(10);
    }

    @RepeatedTest(5)
    @DisplayName("BR-8, BR-13: a cancel racing a match on the same order: exactly one wins, balances match the winner")
    void cancelRacesMatch() throws InterruptedException {
        TestCustomer customer = testData.customer(Map.of("TRY", "1000"));
        Order order = orderService.placeOrder(customer.id(),
                new PlaceOrderCommand("THYAO", OrderSide.BUY, BigDecimal.ONE, new BigDecimal("100")), null);

        List<Object> outcomes = race(List.of(
                () -> orderService.cancelOrder(customer.id(), order.getId()),
                () -> matchingService.matchOrders(List.of(order.getId()))));

        boolean canceled = outcomes.get(0) instanceof Order;
        MatchResult match = (MatchResult) outcomes.get(1);
        assertThat(match.matched().isEmpty()).as("exactly one of cancel and match wins").isEqualTo(canceled);
        if (canceled) {
            assertThat(match.rejected()).extracting(Rejection::code).containsExactly(ErrorCode.ORDER_NOT_PENDING);
        } else {
            assertThat(outcomes.get(0)).isInstanceOf(OrderNotPendingException.class);
        }
        OrderStatus finalStatus = orders.findById(order.getId()).orElseThrow().getStatus();
        Asset tryAsset = testData.asset(customer.id(), "TRY");
        if (finalStatus == OrderStatus.CANCELED) {
            assertThat(tryAsset.getSize()).isEqualByComparingTo("1000");
            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("1000");
        } else {
            assertThat(finalStatus).isEqualTo(OrderStatus.MATCHED);
            assertThat(tryAsset.getSize()).isEqualByComparingTo("900");
            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("900");
            assertThat(testData.asset(customer.id(), "THYAO").getSize()).isEqualByComparingTo("1");
        }
    }

    @RepeatedTest(3)
    @DisplayName("ADR-0003: overlapping match requests neither deadlock nor settle an order twice")
    void overlappingBatches() throws InterruptedException {
        TestCustomer alice = testData.customer(Map.of("TRY", "1000"));
        TestCustomer bob = testData.customer(Map.of("TRY", "1000"));
        PlaceOrderCommand buy = new PlaceOrderCommand("THYAO", OrderSide.BUY, BigDecimal.ONE, new BigDecimal("100"));
        long a = orderService.placeOrder(alice.id(), buy, null).getId();
        long b = orderService.placeOrder(bob.id(), buy, null).getId();

        List<Object> outcomes = race(List.of(
                () -> matchingService.matchOrders(List.of(a, b)),
                () -> matchingService.matchOrders(List.of(b, a))));

        List<MatchResult> results = outcomes.stream().map(MatchResult.class::cast).toList();
        assertThat(results).flatMap(MatchResult::matched).extracting(Order::getId).containsExactlyInAnyOrder(a, b);
        assertThat(results).flatMap(MatchResult::rejected)
                .extracting(Rejection::orderId, Rejection::code)
                .containsExactlyInAnyOrder(tuple(a, ErrorCode.ORDER_NOT_PENDING), tuple(b, ErrorCode.ORDER_NOT_PENDING));
        assertThat(testData.asset(alice.id(), "TRY").getSize()).isEqualByComparingTo("900");
        assertThat(testData.asset(bob.id(), "TRY").getSize()).isEqualByComparingTo("900");
    }

    @RepeatedTest(3)
    @DisplayName("AC-20 (BR-24, BR-26): 10 identical requests with one key at once place one order, and all return it")
    void identicalRequestsWithOneKey() throws InterruptedException {
        TestCustomer customer = testData.customer(Map.of("TRY", "1000"));
        PlaceOrderCommand buy = new PlaceOrderCommand("THYAO", OrderSide.BUY, BigDecimal.ONE, new BigDecimal("100"));
        List<Callable<?>> retries = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            retries.add(() -> orderService.placeOrder(customer.id(), buy, "same-key"));
        }

        List<Object> outcomes = race(retries);

        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome).isInstanceOf(Order.class));
        assertThat(outcomes.stream().map(outcome -> ((Order) outcome).getId()).distinct()).hasSize(1);
        assertThat(orders.findAll()).filteredOn(o -> o.getCustomerId() == customer.id()).hasSize(1);
        assertThat(testData.asset(customer.id(), "TRY").getUsableSize()).isEqualByComparingTo("900");
    }

    @RepeatedTest(5)
    @DisplayName("BR-26: different orders racing with one key still place at most one order")
    void differentRequestsWithOneKey() throws InterruptedException {
        TestCustomer customer = testData.customer(Map.of("TRY", "1000", "THYAO", "10"));
        // A BUY locks TRY and a SELL locks THYAO, so only the key's unique constraint stands between them.
        PlaceOrderCommand buy = new PlaceOrderCommand("THYAO", OrderSide.BUY, BigDecimal.ONE, new BigDecimal("100"));
        PlaceOrderCommand sell = new PlaceOrderCommand("THYAO", OrderSide.SELL, BigDecimal.ONE, new BigDecimal("100"));

        List<Object> outcomes = race(List.of(
                () -> orderService.placeOrder(customer.id(), buy, "same-key"),
                () -> orderService.placeOrder(customer.id(), sell, "same-key")));

        assertThat(outcomes).filteredOn(Order.class::isInstance).hasSize(1);
        assertThat(outcomes).filteredOn(outcome -> outcome instanceof IdempotencyKeyReusedException
                || outcome instanceof ConcurrencyFailureException).hasSize(1);
        assertThat(orders.findAll()).filteredOn(o -> o.getCustomerId() == customer.id()).hasSize(1);
        Order winner = (Order) outcomes.stream().filter(Order.class::isInstance).findFirst().orElseThrow();
        boolean buyWon = winner.getOrderSide() == OrderSide.BUY;
        assertThat(testData.asset(customer.id(), "TRY").getUsableSize()).isEqualByComparingTo(buyWon ? "900" : "1000");
        assertThat(testData.asset(customer.id(), "THYAO").getUsableSize()).isEqualByComparingTo(buyWon ? "10" : "9");
    }
}
