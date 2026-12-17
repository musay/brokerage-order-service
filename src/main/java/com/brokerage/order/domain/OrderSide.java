package com.brokerage.order.domain;

import com.brokerage.asset.domain.Asset;
import java.math.BigDecimal;

/** What each side of an order reserves while it is pending (BR-4, BR-5, ADR-0002). */
public enum OrderSide {

    /** Pays for shares: reserves {@code size x price} of TRY. */
    BUY {
        @Override
        public String fundingAssetName(String assetName) {
            return Asset.TRY;
        }

        @Override
        public BigDecimal fundingAmount(BigDecimal size, BigDecimal price) {
            return size.multiply(price);
        }
    },

    /** Delivers shares: reserves {@code size} of the asset being sold. */
    SELL {
        @Override
        public String fundingAssetName(String assetName) {
            return assetName;
        }

        @Override
        public BigDecimal fundingAmount(BigDecimal size, BigDecimal price) {
            return size;
        }
    };

    /** The asset whose usable balance this order reserves. */
    public abstract String fundingAssetName(String assetName);

    /** How much of the funding asset this order reserves. */
    public abstract BigDecimal fundingAmount(BigDecimal size, BigDecimal price);
}
