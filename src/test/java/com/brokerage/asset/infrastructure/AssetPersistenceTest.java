package com.brokerage.asset.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.brokerage.asset.domain.Asset;
import com.brokerage.customer.domain.Customer;
import com.brokerage.customer.infrastructure.CustomerRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
class AssetPersistenceTest {

    @Autowired
    private AssetRepository assets;
    @Autowired
    private CustomerRepository customers;
    @Autowired
    private EntityManager entityManager;

    private long customerId;

    @BeforeEach
    void setUp() {
        customerId = customers.save(new Customer("carol", "hash")).getId();
    }

    @ParameterizedTest
    @ValueSource(strings = {"size + 1", "-1"})
    @DisplayName("BR-14: the database rejects usableSize above size or below zero")
    void checkConstraints(String usableSizeExpression) {
        Asset asset = assets.saveAndFlush(Asset.holding(customerId, "TRY", new BigDecimal("100")));

        assertThatThrownBy(() -> entityManager
                .createNativeQuery("UPDATE asset SET usable_size = " + usableSizeExpression + " WHERE id = :id")
                .setParameter("id", asset.getId())
                .executeUpdate())
                .isInstanceOf(PersistenceException.class);
    }

    @Test
    @DisplayName("one holding per customer and asset")
    void uniqueHolding() {
        assets.saveAndFlush(Asset.holding(customerId, "TRY", BigDecimal.ONE));

        assertThatThrownBy(() -> assets.saveAndFlush(Asset.holding(customerId, "TRY", BigDecimal.ONE)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("BR-16: holdings are listed by name; amounts round-trip exactly at 4 decimals")
    void listsSortedAndExact() {
        assets.save(Asset.holding(customerId, "TRY", new BigDecimal("1234.5678")));
        assets.save(Asset.holding(customerId, "AKBNK", new BigDecimal("3")));
        entityManager.flush();
        entityManager.clear();

        assertThat(assets.findByCustomerIdOrderByAssetNameAsc(customerId))
                .extracting(Asset::getAssetName).containsExactly("AKBNK", "TRY");
        assertThat(assets.findWithLockByCustomerIdAndAssetName(customerId, "TRY"))
                .get().extracting(Asset::getSize).isEqualTo(new BigDecimal("1234.5678"));
    }
}
