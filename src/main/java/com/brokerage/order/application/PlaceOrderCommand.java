package com.brokerage.order.application;

import com.brokerage.asset.domain.Asset;
import com.brokerage.order.domain.OrderSide;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public record PlaceOrderCommand(String assetName, OrderSide orderSide, BigDecimal size, BigDecimal price) {

    /**
     * BR-23: identifies the order request, whatever its formatting. Ticker case and padding, and
     * trailing zeros in the amounts, don't change it (ADR-0007).
     */
    public String fingerprint() {
        String canonical = String.join("|", Asset.normalizeName(assetName), orderSide.name(),
                size.stripTrailingZeros().toPlainString(), price.stripTrailingZeros().toPlainString());
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform must support SHA-256", e);
        }
    }
}
