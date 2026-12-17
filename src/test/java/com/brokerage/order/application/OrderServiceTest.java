package com.brokerage.order.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.brokerage.asset.domain.Asset;
import com.brokerage.asset.domain.InsufficientBalanceException;
import com.brokerage.asset.infrastructure.AssetRepository;
import com.brokerage.customer.application.CustomerService;
import com.brokerage.customer.domain.CustomerNotFoundException;
import com.brokerage.order.domain.IdempotencyKeyReusedException;
import com.brokerage.order.domain.IdempotencyRecord;
import com.brokerage.order.domain.Order;
import com.brokerage.order.domain.OrderNotFoundException;
import com.brokerage.order.domain.OrderSearchCriteria;
import com.brokerage.order.domain.OrderSide;
import com.brokerage.order.domain.OrderStatus;
import com.brokerage.order.domain.UnsupportedAssetException;
import com.brokerage.order.infrastructure.IdempotencyRecordRepository;
import com.brokerage.order.infrastructure.OrderRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.stubbing.Answer;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    private static final long CUSTOMER_ID = 7L;
    private static final long ORDER_ID = 42L;
    private static final Instant NOW = Instant.parse("2026-01-01T01:01:01Z");

    @Mock
    private OrderRepository orders;
    @Mock
    private IdempotencyRecordRepository idempotencyRecords;
    @Mock
    private AssetRepository assets;
    @Mock
    private CustomerService customers;

    private OrderService service;

    @BeforeEach
    void setUp() {
        service = new OrderService(orders, idempotencyRecords, assets, customers, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static PlaceOrderCommand command(String assetName, OrderSide side, String size, String price) {
        return new PlaceOrderCommand(assetName, side, new BigDecimal(size), new BigDecimal(price));
    }

    private static Asset holding(String assetName, String size) {
        return Asset.holding(CUSTOMER_ID, assetName, new BigDecimal(size));
    }

    private static Answer<Order> savedWithId(long id) {
        return invocation -> {
            Order order = invocation.getArgument(0);
            ReflectionTestUtils.setField(order, "id", id);
            return order;
        };
    }

    @Nested
    @DisplayName("placeOrder")
    class PlaceOrder {

        @Test
        @DisplayName("BR-1, BR-4: locks the TRY holding, reserves size x price and stores a PENDING order")
        void buy() {
            Asset tryAsset = holding("TRY", "1000");
            when(assets.findWithLockByCustomerIdAndAssetName(CUSTOMER_ID, "TRY")).thenReturn(Optional.of(tryAsset));
            when(orders.save(any(Order.class))).then(returnsFirstArg());

            Order order = service.placeOrder(CUSTOMER_ID, command(" thyao ", OrderSide.BUY, "5", "100"), null);

            assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
            assertThat(order.getAssetName()).isEqualTo("THYAO");
            assertThat(order.getCreateDate()).isEqualTo(NOW);
            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("500");
            verify(orders).save(order);
        }

        @Test
        @DisplayName("BR-5: a SELL locks the holding of the asset being sold")
        void sell() {
            Asset shares = holding("GARAN", "10");
            when(assets.findWithLockByCustomerIdAndAssetName(CUSTOMER_ID, "GARAN")).thenReturn(Optional.of(shares));
            when(orders.save(any(Order.class))).then(returnsFirstArg());

            service.placeOrder(CUSTOMER_ID, command("garan", OrderSide.SELL, "4", "50"), null);

            assertThat(shares.getUsableSize()).isEqualByComparingTo("6");
        }

        @Test
        @DisplayName("BR-17: an unknown customer is rejected before anything is locked")
        void unknownCustomer() {
            doThrow(new CustomerNotFoundException(CUSTOMER_ID)).when(customers).requireExists(CUSTOMER_ID);

            assertThatThrownBy(() -> service.placeOrder(CUSTOMER_ID, command("THYAO", OrderSide.BUY, "1", "1"), null))
                    .isInstanceOf(CustomerNotFoundException.class);
            verifyNoInteractions(assets, orders, idempotencyRecords);
        }

        @Test
        @DisplayName("AC-4 (BR-5, BR-6): no holding counts as a zero balance and nothing is stored")
        void noHolding() {
            when(assets.findWithLockByCustomerIdAndAssetName(CUSTOMER_ID, "GARAN")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.placeOrder(CUSTOMER_ID, command("GARAN", OrderSide.SELL, "1", "50"), null))
                    .isInstanceOf(InsufficientBalanceException.class)
                    .hasMessage("Insufficient GARAN balance: required 1, usable 0");
            verify(orders, never()).save(any());
        }

        @Test
        @DisplayName("AC-5 (BR-2): ordering TRY is unsupported, even for a customer without TRY")
        void tryWithoutHolding() {
            when(assets.findWithLockByCustomerIdAndAssetName(CUSTOMER_ID, "TRY")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.placeOrder(CUSTOMER_ID, command("try", OrderSide.BUY, "1", "1"), null))
                    .isInstanceOf(UnsupportedAssetException.class);
            verify(orders, never()).save(any());
        }

        @Test
        @DisplayName("BR-22: without a key, no key is looked up or stored")
        void withoutKey() {
            when(assets.findWithLockByCustomerIdAndAssetName(CUSTOMER_ID, "TRY"))
                    .thenReturn(Optional.of(holding("TRY", "1000")));
            when(orders.save(any(Order.class))).then(returnsFirstArg());

            service.placeOrder(CUSTOMER_ID, command("THYAO", OrderSide.BUY, "5", "100"), null);

            verifyNoInteractions(idempotencyRecords);
        }
    }

    @Nested
    @DisplayName("placeOrder with an Idempotency-Key")
    class PlaceOrderWithKey {

        private static final String KEY = "3f6c1e9a-5b7d-4c2e-9f10-2a8b4d6e8c01";

        private final PlaceOrderCommand buy = command("THYAO", OrderSide.BUY, "5", "100");
        private Asset tryAsset;

        @BeforeEach
        void setUp() {
            tryAsset = holding("TRY", "1000");
            when(assets.findWithLockByCustomerIdAndAssetName(CUSTOMER_ID, "TRY")).thenReturn(Optional.of(tryAsset));
        }

        private void keyIsNew() {
            when(idempotencyRecords.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, KEY)).thenReturn(Optional.empty());
        }

        private void keyWasUsedFor(PlaceOrderCommand earlier) {
            when(idempotencyRecords.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, KEY)).thenReturn(
                    Optional.of(IdempotencyRecord.of(CUSTOMER_ID, KEY, earlier.fingerprint(), ORDER_ID, NOW)));
        }

        @Test
        @DisplayName("BR-23: a new key is stored with the order id and the request fingerprint")
        void storesKey() {
            keyIsNew();
            when(orders.save(any(Order.class))).then(savedWithId(ORDER_ID));

            Order order = service.placeOrder(CUSTOMER_ID, buy, KEY);

            ArgumentCaptor<IdempotencyRecord> stored = ArgumentCaptor.forClass(IdempotencyRecord.class);
            verify(idempotencyRecords).save(stored.capture());
            assertThat(stored.getValue())
                    .extracting(IdempotencyRecord::getCustomerId, IdempotencyRecord::getIdempotencyKey,
                            IdempotencyRecord::getRequestHash, IdempotencyRecord::getOrderId)
                    .containsExactly(CUSTOMER_ID, KEY, buy.fingerprint(), ORDER_ID);
            assertThat(order.getId()).isEqualTo(ORDER_ID);
            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("500");
        }

        @Test
        @DisplayName("BR-24: a retry with the same key returns the first order and reserves nothing")
        void replays() {
            Order first = Order.place(CUSTOMER_ID, "THYAO", OrderSide.BUY, new BigDecimal("5"), new BigDecimal("100"),
                    holding("TRY", "1000"), NOW);
            keyWasUsedFor(command(" thyao ", OrderSide.BUY, "5", "100.00"));
            when(orders.findByIdAndCustomerId(ORDER_ID, CUSTOMER_ID)).thenReturn(Optional.of(first));

            assertThat(service.placeOrder(CUSTOMER_ID, buy, KEY)).isSameAs(first);

            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("1000");
            verify(orders, never()).save(any());
            verify(idempotencyRecords, never()).save(any());
        }

        @Test
        @DisplayName("BR-25: the same key with a different order is rejected and nothing is reserved or stored")
        void rejectsDifferentRequest() {
            keyWasUsedFor(command("THYAO", OrderSide.BUY, "6", "100"));

            assertThatThrownBy(() -> service.placeOrder(CUSTOMER_ID, buy, KEY))
                    .isInstanceOf(IdempotencyKeyReusedException.class);

            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("1000");
            verify(orders, never()).save(any());
            verify(idempotencyRecords, never()).save(any());
        }

        @Test
        @DisplayName("BR-26: a key stored meanwhile by a concurrent request is a retryable conflict")
        void keyTakenConcurrently() {
            keyIsNew();
            when(orders.save(any(Order.class))).then(savedWithId(ORDER_ID));
            when(idempotencyRecords.save(any(IdempotencyRecord.class)))
                    .thenThrow(new DataIntegrityViolationException("uk_idempotency_customer_key"));

            assertThatThrownBy(() -> service.placeOrder(CUSTOMER_ID, buy, KEY))
                    .isInstanceOf(ConcurrencyFailureException.class)
                    .hasMessage("Idempotency key %s of customer 7 was used by a concurrent request".formatted(KEY));
        }

        @Test
        @DisplayName("BR-27: a rejected placement stores no key")
        void rejectedStoresNoKey() {
            keyIsNew();

            assertThatThrownBy(() -> service.placeOrder(CUSTOMER_ID, command("THYAO", OrderSide.BUY, "50", "100"), KEY))
                    .isInstanceOf(InsufficientBalanceException.class);

            verify(idempotencyRecords, never()).save(any());
        }

        @Test
        @DisplayName("ADR-0007: the key is looked up under the funding lock and stored after the order")
        void stepOrder() {
            keyIsNew();
            when(orders.save(any(Order.class))).then(savedWithId(ORDER_ID));

            service.placeOrder(CUSTOMER_ID, buy, KEY);

            InOrder steps = inOrder(assets, idempotencyRecords, orders);
            steps.verify(assets).findWithLockByCustomerIdAndAssetName(CUSTOMER_ID, "TRY");
            steps.verify(idempotencyRecords).findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, KEY);
            steps.verify(orders).save(any(Order.class));
            steps.verify(idempotencyRecords).save(any(IdempotencyRecord.class));
        }
    }

    @Nested
    @DisplayName("cancelOrder")
    class CancelOrder {

        @Test
        @DisplayName("BR-8: releases the reservation; ADR-0003: locks the order before the asset")
        void releasesReservation() {
            Asset tryAsset = holding("TRY", "1000");
            Order order = Order.place(CUSTOMER_ID, "THYAO", OrderSide.BUY, new BigDecimal("5"), new BigDecimal("100"),
                    tryAsset, NOW);
            when(orders.findWithLockByIdAndCustomerId(ORDER_ID, CUSTOMER_ID)).thenReturn(Optional.of(order));
            when(assets.findWithLockByCustomerIdAndAssetName(CUSTOMER_ID, "TRY")).thenReturn(Optional.of(tryAsset));

            Order canceled = service.cancelOrder(CUSTOMER_ID, ORDER_ID);

            assertThat(canceled.getStatus()).isEqualTo(OrderStatus.CANCELED);
            assertThat(tryAsset.getUsableSize()).isEqualByComparingTo("1000");
            InOrder lockOrder = inOrder(orders, assets);
            lockOrder.verify(orders).findWithLockByIdAndCustomerId(ORDER_ID, CUSTOMER_ID);
            lockOrder.verify(assets).findWithLockByCustomerIdAndAssetName(CUSTOMER_ID, "TRY");
        }

        @Test
        @DisplayName("BR-20: an order of another customer is not found, and no asset is locked")
        void notFound() {
            when(orders.findWithLockByIdAndCustomerId(ORDER_ID, CUSTOMER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.cancelOrder(CUSTOMER_ID, ORDER_ID))
                    .isInstanceOf(OrderNotFoundException.class)
                    .hasMessage("Order 42 not found");
            verifyNoInteractions(assets);
        }
    }

    @Test
    @DisplayName("BR-20: getOrder only finds the order together with its owner")
    void getOrderNotFound() {
        when(orders.findByIdAndCustomerId(ORDER_ID, CUSTOMER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getOrder(CUSTOMER_ID, ORDER_ID)).isInstanceOf(OrderNotFoundException.class);
    }

    @Test
    @DisplayName("BR-15: searches newest first with a stable tie-breaker")
    void searchSortsNewestFirst() {
        when(orders.findAll(ArgumentMatchers.<Specification<Order>>any(), any(Pageable.class))).thenReturn(Page.empty());
        var criteria = new OrderSearchCriteria(CUSTOMER_ID, NOW.minusSeconds(3600), NOW, null, null, null);

        service.searchOrders(criteria, 2, 10);

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(orders).findAll(ArgumentMatchers.<Specification<Order>>any(), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isEqualTo(2);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(10);
        assertThat(pageable.getValue().getSort())
                .isEqualTo(Sort.by(Sort.Order.desc("createDate"), Sort.Order.desc("id")));
    }
}
