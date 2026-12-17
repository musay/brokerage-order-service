package com.brokerage.order.domain;

import com.brokerage.asset.domain.Asset;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A customer's order to buy or sell shares against TRY.
 *
 * <p>The order applies its own balance effects. Placing reserves, canceling releases and matching
 * settles (ADR-0002), so the whole balance table lives here and in {@link Asset}. The caller loads
 * and locks the assets passed in (ADR-0003).
 */
@Entity
@Table(name = "orders")
public class Order {

    /** BR-3: prices are TRY amounts with at most 4 decimals, so size x price never needs rounding. */
    public static final int MAX_PRICE_SCALE = 4;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;

    @Column(name = "asset_name", nullable = false, updatable = false, length = 12)
    private String assetName;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "order_side", nullable = false, updatable = false, length = 4)
    private OrderSide orderSide;

    @Column(name = "size", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal size;

    @Column(name = "price", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 10)
    private OrderStatus status;

    @Column(name = "create_date", nullable = false, updatable = false)
    private Instant createDate;

    protected Order() {
        // for JPA
    }

    private Order(long customerId, String assetName, OrderSide orderSide, BigDecimal size, BigDecimal price,
            Instant createDate) {
        this.customerId = customerId;
        this.assetName = assetName;
        this.orderSide = orderSide;
        this.size = size;
        this.price = price;
        this.status = OrderStatus.PENDING;
        this.createDate = createDate;
    }

    /**
     * Creates a PENDING order and reserves its funding (BR-1 to BR-7).
     *
     * @param fundingAsset the holding named by {@link OrderSide#fundingAssetName}, already locked
     * @throws UnsupportedAssetException if the order is for TRY itself
     * @throws com.brokerage.asset.domain.InsufficientBalanceException if the funding is not usable;
     *     nothing changes
     */
    public static Order place(long customerId, String assetName, OrderSide orderSide, BigDecimal size,
            BigDecimal price, Asset fundingAsset, Instant createDate) {
        String ticker = Asset.normalizeName(assetName);
        if (Asset.TRY.equals(ticker)) {
            throw new UnsupportedAssetException(ticker);
        }
        Objects.requireNonNull(orderSide, "orderSide");
        requireWholePositive(size);
        requirePrice(price);
        Objects.requireNonNull(createDate, "createDate");

        Order order = new Order(customerId, ticker, orderSide, size, price, createDate);
        order.requireHolding(fundingAsset, order.fundingAssetName());
        fundingAsset.reserve(order.fundingAmount());
        return order;
    }

    /**
     * Cancels the order and returns its reservation (BR-8).
     *
     * @throws OrderNotPendingException if the order is already MATCHED or CANCELED
     */
    public void cancel(Asset fundingAsset) {
        requirePending();
        requireHolding(fundingAsset, fundingAssetName());
        fundingAsset.release(fundingAmount());
        status = OrderStatus.CANCELED;
    }

    /**
     * Marks the order executed at its own price and settles both legs against TRY (BR-9, BR-10).
     *
     * @throws OrderNotPendingException if the order is already MATCHED or CANCELED
     */
    public void match(Asset tryAsset, Asset tradedAsset) {
        requirePending();
        requireHolding(tryAsset, Asset.TRY);
        requireHolding(tradedAsset, assetName);
        BigDecimal amount = size.multiply(price);
        switch (orderSide) {
            case BUY -> {
                tryAsset.consumeReserved(amount);
                tradedAsset.credit(size);
            }
            case SELL -> {
                tradedAsset.consumeReserved(size);
                tryAsset.credit(amount);
            }
        }
        status = OrderStatus.MATCHED;
    }

    public String fundingAssetName() {
        return orderSide.fundingAssetName(assetName);
    }

    public BigDecimal fundingAmount() {
        return orderSide.fundingAmount(size, price);
    }

    public Long getId() {
        return id;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public String getAssetName() {
        return assetName;
    }

    public OrderSide getOrderSide() {
        return orderSide;
    }

    public BigDecimal getSize() {
        return size;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public Instant getCreateDate() {
        return createDate;
    }

    private void requirePending() {
        if (status != OrderStatus.PENDING) {
            throw new OrderNotPendingException(id, status);
        }
    }

    private void requireHolding(Asset asset, String expectedAssetName) {
        Objects.requireNonNull(asset, "asset");
        if (!asset.isHeldBy(customerId, expectedAssetName)) {
            throw new IllegalArgumentException("Expected customer %d's %s holding, got customer %d's %s"
                    .formatted(customerId, expectedAssetName, asset.getCustomerId(), asset.getAssetName()));
        }
    }

    private static void requireWholePositive(BigDecimal size) {
        Objects.requireNonNull(size, "size");
        if (size.signum() <= 0 || size.stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException("size must be a positive whole number, was " + size.toPlainString());
        }
    }

    private static void requirePrice(BigDecimal price) {
        Objects.requireNonNull(price, "price");
        if (price.signum() <= 0 || price.stripTrailingZeros().scale() > MAX_PRICE_SCALE) {
            throw new IllegalArgumentException(
                    "price must be positive with at most %d decimals, was %s".formatted(MAX_PRICE_SCALE, price.toPlainString()));
        }
    }
}
