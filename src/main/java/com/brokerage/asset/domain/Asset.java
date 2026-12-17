package com.brokerage.asset.domain;

import com.brokerage.common.domain.Amounts;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Objects;


@Entity
@Table(name = "asset")
public class Asset {

    /** The settlement currency: every BUY pays in TRY and every SELL is paid in TRY. */
    public static final String TRY = "TRY";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;

    @Column(name = "asset_name", nullable = false, updatable = false, length = 12)
    private String assetName;

    @Column(name = "size", nullable = false, precision = 19, scale = 4)
    private BigDecimal size;

    @Column(name = "usable_size", nullable = false, precision = 19, scale = 4)
    private BigDecimal usableSize;

    protected Asset() {

    }

    private Asset(long customerId, String assetName, BigDecimal size) {
        this.customerId = customerId;
        this.assetName = normalizeName(assetName);
        this.size = size;
        this.usableSize = size;
    }

    public static Asset holding(long customerId, String assetName, BigDecimal size) {
        Objects.requireNonNull(size, "size");
        if (size.signum() < 0) {
            throw new IllegalArgumentException("size must not be negative");
        }
        return new Asset(customerId, assetName, size);
    }

    public static Asset emptyHolding(long customerId, String assetName) {
        return new Asset(customerId, assetName, BigDecimal.ZERO);
    }

    /**
     * Canonical form of a ticker: trimmed and upper-case. {@link Locale#ROOT} matters here: under a
     * Turkish default locale, {@code "isctr".toUpperCase()} would give "İSCTR".
     */
    public static String normalizeName(String assetName) {
        return Objects.requireNonNull(assetName, "assetName").strip().toUpperCase(Locale.ROOT);
    }

    /**
     * Commits part of the usable balance to a pending order (BR-4, BR-5).
     *
     * @throws InsufficientBalanceException if less than {@code amount} is usable; nothing changes
     */
    public void reserve(BigDecimal amount) {
        requirePositive(amount);
        if (usableSize.compareTo(amount) < 0) {
            throw new InsufficientBalanceException(assetName, amount, usableSize);
        }
        usableSize = usableSize.subtract(amount);
    }

    public void release(BigDecimal amount) {
        requirePositive(amount);
        if (reserved().compareTo(amount) < 0) {
            throw new IllegalStateException("Cannot release %s %s: only %s is reserved"
                    .formatted(Amounts.format(amount), assetName, Amounts.format(reserved())));
        }
        usableSize = usableSize.add(amount);
    }

    public void consumeReserved(BigDecimal amount) {
        requirePositive(amount);
        if (reserved().compareTo(amount) < 0) {
            throw new IllegalStateException("Cannot settle %s %s: only %s is reserved"
                    .formatted(Amounts.format(amount), assetName, Amounts.format(reserved())));
        }
        size = size.subtract(amount);
    }

    public void credit(BigDecimal amount) {
        requirePositive(amount);
        size = size.add(amount);
        usableSize = usableSize.add(amount);
    }

    public BigDecimal reserved() {
        return size.subtract(usableSize);
    }

    public boolean isHeldBy(long customerId, String assetName) {
        return this.customerId == customerId && this.assetName.equals(assetName);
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

    public BigDecimal getSize() {
        return size;
    }

    public BigDecimal getUsableSize() {
        return usableSize;
    }

    private static void requirePositive(BigDecimal amount) {
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be positive, was " + amount.toPlainString());
        }
    }
}
