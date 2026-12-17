package com.brokerage.order.api;

import com.brokerage.common.api.PageResponse;
import com.brokerage.order.application.OrderService;
import com.brokerage.order.domain.Order;
import com.brokerage.order.domain.OrderSearchCriteria;
import com.brokerage.order.domain.OrderSide;
import com.brokerage.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import java.net.URI;
import java.time.Instant;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;


@RestController
@RequestMapping("/api/v1/customers/{customerId}/orders")
@Tag(name = "Orders")
public class OrderController {

    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    @Operation(summary = "Place an order", description = "Reserves TRY for a BUY or shares for a SELL")
    public ResponseEntity<OrderResponse> placeOrder(@PathVariable long customerId,
            @Parameter(description = "Optional. A retry with the same key returns the original order instead of "
                    + "placing another one. ASCII characters only; a UUID is recommended.",
                    example = "3f6c1e9a-5b7d-4c2e-9f10-2a8b4d6e8c01")
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false)
            @Pattern(regexp = "[!-~]{1,64}", message = "must be 1 to 64 ASCII characters")
            String idempotencyKey,
            @Valid @RequestBody PlaceOrderRequest request) {
        Order order = orderService.placeOrder(customerId, request.toCommand(), idempotencyKey);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{orderId}").buildAndExpand(order.getId()).toUri();
        return ResponseEntity.created(location).body(OrderResponse.from(order));
    }

    @GetMapping
    @Operation(summary = "List orders", description = "Orders with from <= createDate < to, newest first")
    public PageResponse<OrderResponse> listOrders(@PathVariable long customerId,
            @Parameter(description = "Inclusive", example = "2026-01-01T00:00:00Z")
            @RequestParam Instant from,
            @Parameter(description = "Exclusive", example = "2027-01-01T00:00:00Z")
            @RequestParam Instant to,
            @RequestParam(required = false) OrderStatus status,
            @RequestParam(required = false) OrderSide orderSide,
            @RequestParam(required = false) String assetName,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        var criteria = new OrderSearchCriteria(customerId, from, to, status, orderSide, assetName);
        return PageResponse.of(orderService.searchOrders(criteria, page, size), OrderResponse::from);
    }

    @GetMapping("/{orderId}")
    @Operation(summary = "Get an order")
    public OrderResponse getOrder(@PathVariable long customerId, @PathVariable long orderId) {
        return OrderResponse.from(orderService.getOrder(customerId, orderId));
    }

    @DeleteMapping("/{orderId}")
    @Operation(summary = "Cancel a pending order",
            description = "Soft cancel: the order is kept as CANCELED and its reservation is released.")
    public OrderResponse cancelOrder(@PathVariable long customerId, @PathVariable long orderId) {
        return OrderResponse.from(orderService.cancelOrder(customerId, orderId));
    }
}
