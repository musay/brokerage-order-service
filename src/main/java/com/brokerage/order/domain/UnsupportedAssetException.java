package com.brokerage.order.domain;

import com.brokerage.common.domain.DomainException;
import com.brokerage.common.domain.ErrorCode;

public class UnsupportedAssetException extends DomainException {

    public UnsupportedAssetException(String assetName) {
        super(ErrorCode.UNSUPPORTED_ASSET,
                "%s is the settlement currency and cannot be ordered".formatted(assetName));
    }
}
