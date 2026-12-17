package com.brokerage.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import com.brokerage.asset.domain.Asset;
import com.brokerage.asset.infrastructure.AssetRepository;
import com.brokerage.customer.domain.Customer;
import com.brokerage.customer.infrastructure.CustomerRepository;
import com.brokerage.security.AuthenticatedUser;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Creates isolated customers with real BCrypt credentials and starting balances. */
@TestComponent
public class TestData {

    /** Must match app.security.admin in application-test.yml. */
    public static final String ADMIN_USERNAME = "admin";
    public static final String ADMIN_PASSWORD = "test-admin-pass";
    public static final String CUSTOMER_PASSWORD = "customer-pass";

    private final CustomerRepository customers;
    private final AssetRepository assets;
    private final PasswordEncoder passwordEncoder;

    public TestData(CustomerRepository customers, AssetRepository assets, PasswordEncoder passwordEncoder) {
        this.customers = customers;
        this.assets = assets;
        this.passwordEncoder = passwordEncoder;
    }

    public static RequestPostProcessor asAdmin() {
        return httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD);
    }

    public static RequestPostProcessor adminPrincipal() {
        return user(AuthenticatedUser.admin(ADMIN_USERNAME, "n/a"));
    }

    public TestCustomer customer(Map<String, String> holdings) {
        String username = "customer-" + UUID.randomUUID();
        Customer customer = customers.save(new Customer(username, passwordEncoder.encode(CUSTOMER_PASSWORD)));
        holdings.forEach((assetName, size) ->
                assets.save(Asset.holding(customer.getId(), assetName, new BigDecimal(size))));
        return new TestCustomer(customer.getId(), username);
    }

    public Asset asset(long customerId, String assetName) {
        return findAsset(customerId, assetName).orElseThrow();
    }

    public Optional<Asset> findAsset(long customerId, String assetName) {
        return assets.findByCustomerIdAndAssetName(customerId, assetName);
    }

    public record TestCustomer(long id, String username) {

        public RequestPostProcessor auth() {
            return httpBasic(username, CUSTOMER_PASSWORD);
        }

        public String path() {
            return "/api/v1/customers/" + id;
        }
    }
}
