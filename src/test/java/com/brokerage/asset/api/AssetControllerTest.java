package com.brokerage.asset.api;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.brokerage.asset.application.AssetService;
import com.brokerage.asset.domain.Asset;
import com.brokerage.customer.domain.CustomerNotFoundException;
import com.brokerage.support.TestData;
import com.brokerage.support.WithApiSecurity;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(AssetController.class)
@WithApiSecurity
class AssetControllerTest {

    private static final String ASSETS = "/api/v1/customers/3/assets";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AssetService assetService;

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.with(TestData.adminPrincipal()));
    }

    @Test
    @DisplayName("BR-16: lists holdings with size and usableSize")
    void lists() throws Exception {
        Asset tryAsset = Asset.holding(3L, "TRY", new BigDecimal("1000.5000"));
        tryAsset.reserve(new BigDecimal("500"));
        when(assetService.listAssets(3L, null)).thenReturn(List.of(tryAsset));

        perform(get(ASSETS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].customerId").value(3))
                .andExpect(jsonPath("$[0].assetName").value("TRY"))
                .andExpect(jsonPath("$[0].size").value(1000.5))
                .andExpect(jsonPath("$[0].usableSize").value(500.5));
    }

    @Test
    @DisplayName("BR-16: forwards the asset filter")
    void filters() throws Exception {
        when(assetService.listAssets(3L, "thyao")).thenReturn(List.of());

        perform(get(ASSETS).param("assetName", "thyao"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("BR-17: 404 CUSTOMER_NOT_FOUND")
    void unknownCustomer() throws Exception {
        when(assetService.listAssets(3L, null)).thenThrow(new CustomerNotFoundException(3L));

        perform(get(ASSETS))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
    }
}
