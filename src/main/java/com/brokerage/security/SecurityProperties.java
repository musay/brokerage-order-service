package com.brokerage.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("app.security")
public record SecurityProperties(@Valid @NotNull Admin admin, @Min(4) @Max(31) int bcryptStrength) {

    public record Admin(@NotBlank String username, @NotBlank String password) {
    }
}
