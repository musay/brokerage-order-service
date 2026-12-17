package com.brokerage.order.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.brokerage.asset.domain.Asset;
import com.brokerage.asset.infrastructure.AssetRepository;
import com.brokerage.common.domain.ErrorCode;
import com.brokerage.order.application.MatchResult.Rejection;
import com.brokerage.order.domain.Order;
import com.brokerage.order.domain.OrderSide;
import com.brokerage.order.domain.OrderStatus;
import com.brokerage.order.infrastructure.OrderRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class OrderMatchingServiceTest {

    private static final long ALICE = 1L;
    private static final long BOB = 2L;
    private static final Instant NOW = Instant.parse("2026-11-12T13:14:15Z");

    @Mock
    private OrderRepository orders;
    @Mock
    private AssetRepository assets;

    private final CountingTransactionManager transactions = new CountingTransactionManager();
    private OrderMatchingService service;

    @BeforeEach
    void setUp() {
        service = new OrderMatchingService(orders, assets, transactions);
    }

    private static Asset holding(long customerId, String assetName, String size) {
        return Asset.holding(customerId, assetName, new BigDecimal(size));
    }

    private static Order order(long id, long customerId, String assetName, OrderSide side, String size, String price,
            Asset fundingAsset) {
        Order order = Order.place(customerId, assetName, side, new BigDecimal(size), new BigDecimal(price),
                fundingAsset, NOW);
        ReflectionTestUtils.setField(order, "id", id);
        return order;
    }

    /** A pending 1 THYAO @ 1 BUY of Alice, with her TRY and THYAO holdings in place. */
    private Order alicesPendingBuy(long id) {
        Asset aliceTry = holding(ALICE, "TRY", "10");
        Order order = order(id, ALICE, "THYAO", OrderSide.BUY, "1", "1", aliceTry);
        when(orders.findWithLockById(id)).thenReturn(Optional.of(order));
        when(assets.findWithLockByCustomerIdAndAssetName(ALICE, "TRY")).thenReturn(Optional.of(aliceTry));
        when(assets.findWithLockByCustomerIdAndAssetName(ALICE, "THYAO"))
                .thenReturn(Optional.of(holding(ALICE, "THYAO", "0")));
        return order;
    }

    @Test
    @DisplayName("AC-9, AC-10 (BR-9 to BR-11): settles each order in its own transaction and creates missing holdings")
    void matchesEachOrder() {
        Asset aliceTry = holding(ALICE, "TRY", "1000");
        Asset bobGaran = holding(BOB, "GARAN", "10");
        Order buy = order(10, ALICE, "THYAO", OrderSide.BUY, "5", "100", aliceTry);
        Order sell = order(11, BOB, "GARAN", OrderSide.SELL, "4", "50", bobGaran);
        when(orders.findWithLockById(10L)).thenReturn(Optional.of(buy));
        when(orders.findWithLockById(11L)).thenReturn(Optional.of(sell));
        when(assets.findWithLockByCustomerIdAndAssetName(ALICE, "TRY")).thenReturn(Optional.of(aliceTry));
        when(assets.findWithLockByCustomerIdAndAssetName(ALICE, "THYAO")).thenReturn(Optional.empty());
        when(assets.findWithLockByCustomerIdAndAssetName(BOB, "GARAN")).thenReturn(Optional.of(bobGaran));
        when(assets.findWithLockByCustomerIdAndAssetName(BOB, "TRY")).thenReturn(Optional.empty());
        when(assets.save(any(Asset.class))).then(returnsFirstArg());

        MatchResult result = service.matchOrders(List.of(11L, 10L, 10L));

        assertThat(result.matched()).containsExactly(buy, sell);
        assertThat(result.matched()).extracting(Order::getStatus).containsOnly(OrderStatus.MATCHED);
        assertThat(result.rejected()).isEmpty();
        assertThat(aliceTry.getSize()).isEqualByComparingTo("500");
        assertThat(aliceTry.getUsableSize()).isEqualByComparingTo("500");
        assertThat(bobGaran.getSize()).isEqualByComparingTo("6");
        assertThat(bobGaran.getUsableSize()).isEqualByComparingTo("6");
        assertThat(transactions.commits).isEqualTo(2);

        ArgumentCaptor<Asset> created = ArgumentCaptor.forClass(Asset.class);
        verify(assets, times(2)).save(created.capture());
        assertThat(created.getAllValues())
                .extracting(Asset::getCustomerId, Asset::getAssetName, a -> a.getSize().toPlainString())
                .containsExactly(tuple(ALICE, "THYAO", "5"),
                        tuple(BOB, "TRY", "200"));
    }

    @Test
    @DisplayName("ADR-0003: each order is locked, then its holdings in (customerId, assetName) order")
    void locksInGlobalOrder() {
        Asset aliceTry = holding(ALICE, "TRY", "1000");
        Asset bobTry = holding(BOB, "TRY", "1000");
        Order bobs = order(10, BOB, "GARAN", OrderSide.BUY, "1", "1", bobTry);
        Order alices = order(11, ALICE, "THYAO", OrderSide.BUY, "1", "1", aliceTry);
        when(orders.findWithLockById(10L)).thenReturn(Optional.of(bobs));
        when(orders.findWithLockById(11L)).thenReturn(Optional.of(alices));
        when(assets.findWithLockByCustomerIdAndAssetName(ALICE, "THYAO"))
                .thenReturn(Optional.of(holding(ALICE, "THYAO", "0")));
        when(assets.findWithLockByCustomerIdAndAssetName(ALICE, "TRY")).thenReturn(Optional.of(aliceTry));
        when(assets.findWithLockByCustomerIdAndAssetName(BOB, "GARAN"))
                .thenReturn(Optional.of(holding(BOB, "GARAN", "0")));
        when(assets.findWithLockByCustomerIdAndAssetName(BOB, "TRY")).thenReturn(Optional.of(bobTry));

        service.matchOrders(List.of(11L, 10L));

        InOrder lockOrder = inOrder(orders, assets);
        lockOrder.verify(orders).findWithLockById(10L);
        lockOrder.verify(assets).findWithLockByCustomerIdAndAssetName(BOB, "GARAN");
        lockOrder.verify(assets).findWithLockByCustomerIdAndAssetName(BOB, "TRY");
        lockOrder.verify(orders).findWithLockById(11L);
        lockOrder.verify(assets).findWithLockByCustomerIdAndAssetName(ALICE, "THYAO");
        lockOrder.verify(assets).findWithLockByCustomerIdAndAssetName(ALICE, "TRY");
    }

    @Test
    @DisplayName("AC-24 (BR-12): a missing order is rejected with ORDER_NOT_FOUND, and the others are still matched")
    void missingOrder() {
        Order pending = alicesPendingBuy(10);
        when(orders.findWithLockById(12L)).thenReturn(Optional.empty());

        MatchResult result = service.matchOrders(List.of(12L, 10L));

        assertThat(result.matched()).containsExactly(pending);
        assertThat(result.rejected()).containsExactly(
                new Rejection(12L, ErrorCode.ORDER_NOT_FOUND, "Order 12 not found"));
        assertThat(transactions.commits).isEqualTo(1);
        assertThat(transactions.rollbacks).isEqualTo(1);
    }

    @Test
    @DisplayName("AC-11 (BR-12): a non-pending order is rejected before its holdings are locked")
    void nonPendingOrder() {
        Order pending = alicesPendingBuy(10);
        Asset bobTry = holding(BOB, "TRY", "10");
        Order canceled = order(11, BOB, "GARAN", OrderSide.BUY, "1", "1", bobTry);
        canceled.cancel(bobTry);
        when(orders.findWithLockById(11L)).thenReturn(Optional.of(canceled));

        MatchResult result = service.matchOrders(List.of(10L, 11L));

        assertThat(result.matched()).containsExactly(pending);
        assertThat(result.rejected()).singleElement().satisfies(rejection -> {
            assertThat(rejection.orderId()).isEqualTo(11L);
            assertThat(rejection.code()).isEqualTo(ErrorCode.ORDER_NOT_PENDING);
            assertThat(rejection.detail()).startsWith("Order 11 is CANCELED");
        });
        verify(assets, never()).findWithLockByCustomerIdAndAssetName(BOB, "TRY");
        verify(assets, never()).findWithLockByCustomerIdAndAssetName(BOB, "GARAN");
    }

    @Test
    @DisplayName("BR-12: a lock timeout rejects only that order, with CONCURRENT_UPDATE")
    void lockTimeout() {
        when(orders.findWithLockById(10L)).thenThrow(new PessimisticLockingFailureException("lock timeout"));
        Order pending = alicesPendingBuy(11);

        MatchResult result = service.matchOrders(List.of(10L, 11L));

        assertThat(result.matched()).containsExactly(pending);
        assertThat(result.rejected()).extracting(Rejection::orderId, Rejection::code)
                .containsExactly(tuple(10L, ErrorCode.CONCURRENT_UPDATE));
    }

    @Test
    @DisplayName("BR-12: a holding created concurrently by another request rejects only that order, with CONCURRENT_UPDATE")
    void holdingCreatedConcurrently() {
        Asset aliceTry = holding(ALICE, "TRY", "1000");
        Order buy = order(10, ALICE, "THYAO", OrderSide.BUY, "5", "100", aliceTry);
        when(orders.findWithLockById(10L)).thenReturn(Optional.of(buy));
        when(assets.findWithLockByCustomerIdAndAssetName(ALICE, "THYAO")).thenReturn(Optional.empty());
        when(assets.save(any(Asset.class))).thenThrow(new DataIntegrityViolationException("uk_asset_customer_asset"));

        MatchResult result = service.matchOrders(List.of(10L));

        assertThat(result.matched()).isEmpty();
        assertThat(result.rejected()).extracting(Rejection::orderId, Rejection::code)
                .containsExactly(tuple(10L, ErrorCode.CONCURRENT_UPDATE));
        assertThat(buy.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(transactions.rollbacks).isEqualTo(1);
    }

    @Test
    @DisplayName("BR-12: an unexpected error stops the request, and orders matched before it stay matched")
    void unexpectedError() {
        Order first = alicesPendingBuy(10);
        when(orders.findWithLockById(11L)).thenThrow(new IllegalStateException("database is gone"));

        assertThatIllegalStateException()
                .isThrownBy(() -> service.matchOrders(List.of(10L, 11L, 12L)))
                .withMessage("database is gone");
        assertThat(first.getStatus()).isEqualTo(OrderStatus.MATCHED);
        assertThat(transactions.commits).isEqualTo(1);
        assertThat(transactions.rollbacks).isEqualTo(1);
        verify(orders, never()).findWithLockById(12L);
    }

    @Test
    @DisplayName("BR-12: every order is rejected when none can be matched")
    void nothingMatched() {
        when(orders.findWithLockById(anyLong())).thenReturn(Optional.empty());

        MatchResult result = service.matchOrders(List.of(2L, 1L));

        assertThat(result.matched()).isEmpty();
        assertThat(result.rejected()).extracting(Rejection::orderId).containsExactly(1L, 2L);
        verify(assets, never()).findWithLockByCustomerIdAndAssetName(anyLong(), anyString());
    }

    private static final class CountingTransactionManager implements PlatformTransactionManager {

        private int commits;
        private int rollbacks;

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {
            commits++;
        }

        @Override
        public void rollback(TransactionStatus status) {
            rollbacks++;
        }
    }
}
