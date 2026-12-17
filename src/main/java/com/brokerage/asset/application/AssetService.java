package com.brokerage.asset.application;

import com.brokerage.asset.domain.Asset;
import com.brokerage.asset.infrastructure.AssetRepository;
import com.brokerage.customer.application.CustomerService;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AssetService {

    private final AssetRepository assets;
    private final CustomerService customers;

    public AssetService(AssetRepository assets, CustomerService customers) {
        this.assets = assets;
        this.customers = customers;
    }

    @Transactional(readOnly = true)
    public List<Asset> listAssets(long customerId, String assetName) {
        customers.requireExists(customerId);
        if (assetName == null || assetName.isBlank()) {
            return assets.findByCustomerIdOrderByAssetNameAsc(customerId);
        }
        return assets.findByCustomerIdAndAssetName(customerId, Asset.normalizeName(assetName)).stream().toList();
    }
}
