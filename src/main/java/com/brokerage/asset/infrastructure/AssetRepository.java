package com.brokerage.asset.infrastructure;

import com.brokerage.asset.domain.Asset;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface AssetRepository extends JpaRepository<Asset, Long> {

    List<Asset> findByCustomerIdOrderByAssetNameAsc(Long customerId);

    Optional<Asset> findByCustomerIdAndAssetName(Long customerId, String assetName);

    /** {@code SELECT … FOR UPDATE}: the balance check and update happen under this lock (ADR-0003). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Asset> findWithLockByCustomerIdAndAssetName(Long customerId, String assetName);
}
