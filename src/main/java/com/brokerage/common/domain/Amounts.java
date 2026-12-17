package com.brokerage.common.domain;

import java.math.BigDecimal;

public final class Amounts {

    private Amounts() {
    }

    /** Drops trailing zeros to prevent switching to exponent notation: 100.0000 -> 100, 12.5000 -> 12.5. */
    public static BigDecimal normalize(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    public static String format(BigDecimal value) {
        return normalize(value).toPlainString();
    }
}
