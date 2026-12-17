package com.brokerage.order.application;

import com.brokerage.asset.domain.Asset;
import com.brokerage.asset.infrastructure.AssetRepository;
import com.brokerage.common.domain.DomainException;
import com.brokerage.common.domain.ErrorCode;
import com.brokerage.order.application.MatchResult.Rejection;
import com.brokerage.order.domain.Order;
import com.brokerage.order.domain.OrderNotFoundException;
import com.brokerage.order.domain.OrderNotPendingException;
import com.brokerage.order.domain.OrderStatus;
import com.brokerage.order.infrastructure.OrderRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;


@Service
public class OrderMatchingService {

    private static final Logger log = LoggerFactory.getLogger(OrderMatchingService.class);

    private final OrderRepository orders;
    private final AssetRepository assets;
    private final TransactionTemplate transactions;

    public OrderMatchingService(OrderRepository orders, AssetRepository assets,
            PlatformTransactionManager transactionManager) {
        this.orders = orders;
        this.assets = assets;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /**
     * each order is matched in its own transaction, in ascending id order. An expected failure
     * rejects only that order. Any other failure stops the request, and orders already matched stay
     * matched.
     *
     * @param orderIds the orders to match; duplicates are ignored
     */
    public MatchResult matchOrders(Collection<Long> orderIds) {
        List<Order> matched = new ArrayList<>();
        List<Rejection> rejected = new ArrayList<>();
        for (long orderId : new TreeSet<>(orderIds)) {
            try {
                matched.add(transactions.execute(status -> matchOne(orderId)));
            } catch (DomainException e) {
                rejected.add(new Rejection(orderId, e.errorCode(), e.getMessage()));
            } catch (ConcurrencyFailureException e) {
                log.warn("Order {} not matched: {}", orderId, e.getMessage());
                rejected.add(new Rejection(orderId, ErrorCode.CONCURRENT_UPDATE,
                        "Order %d is being changed by another request; please retry".formatted(orderId)));
            }
        }
        log.info("Orders matched: matched={}, rejected={}",
                matched.stream().map(Order::getId).toList(), rejected.stream().map(Rejection::orderId).toList());
        return new MatchResult(matched, rejected);
    }

    private Order matchOne(long orderId) {
        Order order = orders.findWithLockById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
        if (order.getStatus() != OrderStatus.PENDING) {
            throw new OrderNotPendingException(order.getId(), order.getStatus());
        }
        Map<String, Asset> holdings = lockHoldings(order);
        order.match(holdings.get(Asset.TRY), holdings.get(order.getAssetName()));
        return order;
    }

    private Map<String, Asset> lockHoldings(Order order) {
        long customerId = order.getCustomerId();
        Map<String, Asset> holdings = new HashMap<>();
        for (String assetName : new TreeSet<>(List.of(Asset.TRY, order.getAssetName()))) {
            holdings.put(assetName, assets.findWithLockByCustomerIdAndAssetName(customerId, assetName)
                    .orElseGet(() -> createHolding(customerId, assetName)));
        }
        return holdings;
    }

    private Asset createHolding(long customerId, String assetName) {
        try {
            return assets.save(Asset.emptyHolding(customerId, assetName));
        } catch (DataIntegrityViolationException e) {
            throw new ConcurrencyFailureException("Holding %s of customer %d was created concurrently"
                    .formatted(assetName, customerId), e);
        }
    }
}
