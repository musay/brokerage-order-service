package com.brokerage.asset.api;

import com.brokerage.asset.domain.Asset;
import com.brokerage.common.domain.Amounts;
import java.math.BigDecimal;

public record AssetResponse(Long customerId, String assetName, BigDecimal size, BigDecimal usableSize) {

    public static AssetResponse from(Asset asset) {
        return new AssetResponse(asset.getCustomerId(), asset.getAssetName(), Amounts.normalize(asset.getSize()),
                Amounts.normalize(asset.getUsableSize()));
    }
}
