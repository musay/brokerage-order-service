package com.brokerage.security;

import static com.brokerage.support.TestData.asAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.brokerage.order.infrastructure.OrderRepository;
import com.brokerage.support.IntegrationTest;
import com.brokerage.support.TestData;
import com.brokerage.support.TestData.TestCustomer;
import com.jayway.jsonpath.JsonPath;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** The access matrix through the real filter chain */
@IntegrationTest
class AccessControlIT {

    private static final String BUY_ONE = """
            {"assetName": "THYAO", "orderSide": "BUY", "size": 1, "price": 10}""";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private TestData testData;
    @Autowired
    private OrderRepository orders;

    private TestCustomer alice;
    private TestCustomer bob;

    @BeforeEach
    void setUp() {
        alice = testData.customer(Map.of("TRY", "1000"));
        bob = testData.customer(Map.of("TRY", "1000"));
    }

    private long placeOrder(TestCustomer customer) throws Exception {
        String response = mockMvc.perform(post(customer.path() + "/orders").with(customer.auth())
                        .contentType(MediaType.APPLICATION_JSON).content(BUY_ONE))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(response, "$.id")).longValue();
    }

    @Test
    @DisplayName("AC-14 (BR-18): no credentials is 401 Problem Details with a Basic challenge")
    void noCredentials() throws Exception {
        mockMvc.perform(get(alice.path() + "/assets"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Basic realm=\"brokerage\""))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    @DisplayName("AC-14 (BR-18): a wrong password and an unknown user get the same 401")
    void badCredentials() throws Exception {
        mockMvc.perform(get(alice.path() + "/assets").with(httpBasic(alice.username(), "wrong")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mockMvc.perform(get(alice.path() + "/assets").with(httpBasic("nobody", "wrong")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    @DisplayName("BR-19: a customer can use their own resources; no session cookie is created")
    void ownResources() throws Exception {
        mockMvc.perform(get(alice.path() + "/assets").with(alice.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].assetName").value("TRY"))
                .andExpect(header().doesNotExist("Set-Cookie"));
        placeOrder(alice);
    }

    @Test
    @DisplayName("AC-15 (BR-19): a customer gets 403 on another customer's resources, and nothing changes")
    void otherCustomersResources() throws Exception {
        mockMvc.perform(get(bob.path() + "/assets").with(alice.auth()))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(get(bob.path() + "/orders").with(alice.auth())
                        .param("from", "2026-01-01T00:00:00Z").param("to", "2027-01-01T00:00:00Z"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(bob.path() + "/orders").with(alice.auth())
                        .contentType(MediaType.APPLICATION_JSON).content(BUY_ONE))
                .andExpect(status().isForbidden());

        assertThat(testData.asset(bob.id(), "TRY").getUsableSize()).isEqualByComparingTo("1000");
    }

    @Test
    @DisplayName("BR-19: the admin can act on every customer")
    void adminAccessesEveryone() throws Exception {
        mockMvc.perform(get(alice.path() + "/assets").with(asAdmin())).andExpect(status().isOk());
        mockMvc.perform(get(bob.path() + "/assets").with(asAdmin())).andExpect(status().isOk());
        mockMvc.perform(post(bob.path() + "/orders").with(asAdmin())
                        .contentType(MediaType.APPLICATION_JSON).content(BUY_ONE))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("AC-16 (BR-20): an order is not found through another customer's path, even for the admin")
    void orderOnlyUnderItsOwner() throws Exception {
        long bobsOrder = placeOrder(bob);

        mockMvc.perform(get(alice.path() + "/orders/" + bobsOrder).with(asAdmin()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(get(alice.path() + "/orders/" + bobsOrder).with(alice.auth()))
                .andExpect(status().isNotFound());
        assertThat(orders.findById(bobsOrder)).isPresent();
    }

    @Test
    @DisplayName("AC-17 (BR-21): a customer cannot match orders, not even their own")
    void customerCannotMatch() throws Exception {
        long ownOrder = placeOrder(alice);

        mockMvc.perform(post("/api/v1/admin/orders/match").with(alice.auth())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"orderIds\": [" + ownOrder + "]}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(get(alice.path() + "/orders/" + ownOrder).with(alice.auth()))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    @DisplayName("BR-17: the admin gets 404 for a customer that does not exist")
    void unknownCustomer() throws Exception {
        mockMvc.perform(get("/api/v1/customers/999999/assets").with(asAdmin()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
    }

    @Test
    @DisplayName("ADR-0005: paths without an explicit rule are denied by default")
    void denyByDefault() throws Exception {
        mockMvc.perform(get("/api/v1/orders").with(asAdmin()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("BR-18: health and the API docs are public")
    void publicEndpoints() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.basicAuth.scheme").value("basic"));
    }
}
