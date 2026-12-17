package com.brokerage.order.api;

import com.brokerage.order.application.OrderMatchingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/orders")
@Tag(name = "Admin")
public class OrderMatchingController {

    private final OrderMatchingService matchingService;

    public OrderMatchingController(OrderMatchingService matchingService) {
        this.matchingService = matchingService;
    }

    @PostMapping("/match")
    @Operation(summary = "Match pending orders (admin only)")
    public MatchOrdersResponse matchOrders(@Valid @RequestBody MatchOrdersRequest request) {
        return MatchOrdersResponse.from(matchingService.matchOrders(request.orderIds()));
    }
}
