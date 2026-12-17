package com.brokerage.asset.api;

import com.brokerage.asset.application.AssetService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/customers/{customerId}/assets")
@Tag(name = "Assets")
public class AssetController {

    private final AssetService assetService;

    public AssetController(AssetService assetService) {
        this.assetService = assetService;
    }

    @GetMapping
    @Operation(summary = "List assets", description = "All assets, TRY included")
    public List<AssetResponse> listAssets(@PathVariable long customerId,
            @RequestParam(required = false) String assetName) {
        return assetService.listAssets(customerId, assetName).stream().map(AssetResponse::from).toList();
    }
}
