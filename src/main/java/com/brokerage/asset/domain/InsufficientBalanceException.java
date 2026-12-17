package com.brokerage.asset.domain;

import com.brokerage.common.domain.Amounts;
import com.brokerage.common.domain.DomainException;
import com.brokerage.common.domain.ErrorCode;
import java.math.BigDecimal;

public class InsufficientBalanceException extends DomainException {

    public InsufficientBalanceException(String assetName, BigDecimal required, BigDecimal available) {
        super(ErrorCode.INSUFFICIENT_BALANCE, "Insufficient %s balance: required %s, usable %s"
                .formatted(assetName, Amounts.format(required), Amounts.format(available)));
    }
}
