package com.brokerage.order.application;

import com.brokerage.asset.domain.Asset;
import com.brokerage.asset.infrastructure.AssetRepository;
import com.brokerage.common.domain.Amounts;
import com.brokerage.customer.application.CustomerService;
import com.brokerage.order.domain.IdempotencyRecord;
import com.brokerage.order.domain.Order;
import com.brokerage.order.domain.OrderNotFoundException;
import com.brokerage.order.domain.OrderSearchCriteria;
import com.brokerage.order.infrastructure.IdempotencyRecordRepository;
import com.brokerage.order.infrastructure.OrderRepository;
import com.brokerage.order.infrastructure.OrderSpecifications;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Order use cases. Each write runs in one transaction that locks the rows it changes (ADR-0003). The
 * balance rules themselves live in {@link Order} and {@link Asset}.
 */
@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createDate"), Sort.Order.desc("id"));

    private final OrderRepository orders;
    private final IdempotencyRecordRepository idempotencyRecords;
    private final AssetRepository assets;
    private final CustomerService customers;
    private final Clock clock;

    public OrderService(OrderRepository orders, IdempotencyRecordRepository idempotencyRecords,
            AssetRepository assets, CustomerService customers, Clock clock) {
        this.orders = orders;
        this.idempotencyRecords = idempotencyRecords;
        this.assets = assets;
        this.customers = customers;
        this.clock = clock;
    }

    /**
     * BR-1 to BR-7: reserve the funding asset, then store the PENDING order. With an idempotency key,
     * a retry of an earlier request returns that request's order instead (BR-22 to BR-27, ADR-0007).
     *
     * @param idempotencyKey the client's key, or {@code null} if the request has none
     */
    @Transactional
    public Order placeOrder(long customerId, PlaceOrderCommand command, String idempotencyKey) {
        customers.requireExists(customerId);
        String fundingAssetName = command.orderSide().fundingAssetName(Asset.normalizeName(command.assetName()));
        // No holding behaves as a zero balance (BR-5). The empty stand-in is never saved, because
        // reserving a positive amount from it always fails.
        Asset fundingAsset = assets.findWithLockByCustomerIdAndAssetName(customerId, fundingAssetName)
                .orElseGet(() -> Asset.emptyHolding(customerId, fundingAssetName));

        if (idempotencyKey == null) {
            Order order = place(customerId, command, fundingAsset);
            logPlaced(order);
            return order;
        }

        // ADR-0007: the key is looked up only now, under the funding lock. An identical request that
        // took the lock first has committed by now, so this one replays it instead of conflicting.
        String fingerprint = command.fingerprint();
        Optional<IdempotencyRecord> earlier =
                idempotencyRecords.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey);
        if (earlier.isPresent()) {
            return replay(customerId, earlier.get().orderIdFor(fingerprint));
        }
        Order order = place(customerId, command, fundingAsset);
        rememberKey(customerId, idempotencyKey, fingerprint, order);
        logPlaced(order);
        return order;
    }

    private Order place(long customerId, PlaceOrderCommand command, Asset fundingAsset) {
        // Millisecond precision: what the client sees now is exactly what a later read returns.
        Instant createDate = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        return orders.save(Order.place(customerId, command.assetName(), command.orderSide(),
                command.size(), command.price(), fundingAsset, createDate));
    }

    /** BR-24: the first request's order, as it is now; nothing is placed or reserved. */
    private Order replay(long customerId, long orderId) {
        log.info("Order placement replayed: id={}, customerId={}", orderId, customerId);
        return orders.findByIdAndCustomerId(orderId, customerId)
                .orElseThrow(() -> new IllegalStateException("Order %d of an idempotency key is missing".formatted(orderId)));
    }

    /**
     * BR-23, BR-26: stored last, after the order. If a racing request stored the same key first, the
     * unique constraint fails this insert, and the whole placement rolls back as a retryable conflict.
     */
    private void rememberKey(long customerId, String idempotencyKey, String fingerprint, Order order) {
        try {
            idempotencyRecords.save(IdempotencyRecord.of(customerId, idempotencyKey, fingerprint, order.getId(),
                    order.getCreateDate()));
        } catch (DataIntegrityViolationException e) {
            throw new ConcurrencyFailureException("Idempotency key %s of customer %d was used by a concurrent request"
                    .formatted(idempotencyKey, customerId), e);
        }
    }

    private static void logPlaced(Order order) {
        log.info("Order placed: id={}, customerId={}, side={}, asset={}, size={}, price={}", order.getId(),
                order.getCustomerId(), order.getOrderSide(), order.getAssetName(), Amounts.format(order.getSize()),
                Amounts.format(order.getPrice()));
    }

    /** BR-8: lock the order, then its funding asset (global lock order: orders before assets). */
    @Transactional
    public Order cancelOrder(long customerId, long orderId) {
        customers.requireExists(customerId);
        Order order = orders.findWithLockByIdAndCustomerId(orderId, customerId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));
        Asset fundingAsset = assets.findWithLockByCustomerIdAndAssetName(customerId, order.fundingAssetName())
                .orElseThrow(() -> new IllegalStateException("Funding asset of order %d is missing".formatted(orderId)));

        order.cancel(fundingAsset);

        log.info("Order canceled: id={}, customerId={}", orderId, customerId);
        return order;
    }

    @Transactional(readOnly = true)
    public Order getOrder(long customerId, long orderId) {
        customers.requireExists(customerId);
        return orders.findByIdAndCustomerId(orderId, customerId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    /** BR-15: newest first, with the id as a tie-breaker so paging is stable. */
    @Transactional(readOnly = true)
    public Page<Order> searchOrders(OrderSearchCriteria criteria, int page, int size) {
        customers.requireExists(criteria.customerId());
        return orders.findAll(OrderSpecifications.matching(criteria), PageRequest.of(page, size, NEWEST_FIRST));
    }
}
