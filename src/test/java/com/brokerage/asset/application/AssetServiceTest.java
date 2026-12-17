package com.brokerage.asset.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.brokerage.asset.domain.Asset;
import com.brokerage.asset.infrastructure.AssetRepository;
import com.brokerage.customer.application.CustomerService;
import com.brokerage.customer.domain.CustomerNotFoundException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AssetServiceTest {

    private static final long CUSTOMER_ID = 3L;

    @Mock
    private AssetRepository assets;
    @Mock
    private CustomerService customers;

    private AssetService service;

    @BeforeEach
    void setUp() {
        service = new AssetService(assets, customers);
    }

    @Test
    @DisplayName("BR-16: without a filter, returns every holding")
    void listsAll() {
        List<Asset> holdings = List.of(Asset.holding(CUSTOMER_ID, "THYAO", BigDecimal.ONE),
                Asset.holding(CUSTOMER_ID, "TRY", BigDecimal.TEN));
        when(assets.findByCustomerIdOrderByAssetNameAsc(CUSTOMER_ID)).thenReturn(holdings);

        assertThat(service.listAssets(CUSTOMER_ID, null)).isEqualTo(holdings);
    }

    @Test
    @DisplayName("BR-16: the asset filter is case-insensitive")
    void filtersByNormalizedName() {
        Asset thyao = Asset.holding(CUSTOMER_ID, "THYAO", BigDecimal.ONE);
        when(assets.findByCustomerIdAndAssetName(CUSTOMER_ID, "THYAO")).thenReturn(Optional.of(thyao));

        assertThat(service.listAssets(CUSTOMER_ID, "thyao")).containsExactly(thyao);
    }

    @Test
    @DisplayName("BR-17: an unknown customer is rejected")
    void unknownCustomer() {
        doThrow(new CustomerNotFoundException(CUSTOMER_ID)).when(customers).requireExists(CUSTOMER_ID);

        assertThatThrownBy(() -> service.listAssets(CUSTOMER_ID, null)).isInstanceOf(CustomerNotFoundException.class);
        verifyNoInteractions(assets);
    }
}
