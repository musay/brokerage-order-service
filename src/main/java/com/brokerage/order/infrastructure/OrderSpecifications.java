package com.brokerage.order.infrastructure;

import com.brokerage.order.domain.Order;
import com.brokerage.order.domain.OrderSearchCriteria;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;

public final class OrderSpecifications {

    private OrderSpecifications() {
    }

    public static Specification<Order> matching(OrderSearchCriteria criteria) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("customerId"), criteria.customerId()));
            predicates.add(cb.greaterThanOrEqualTo(root.get("createDate"), criteria.from()));
            predicates.add(cb.lessThan(root.get("createDate"), criteria.to()));
            if (criteria.status() != null) {
                predicates.add(cb.equal(root.get("status"), criteria.status()));
            }
            if (criteria.orderSide() != null) {
                predicates.add(cb.equal(root.get("orderSide"), criteria.orderSide()));
            }
            if (criteria.assetName() != null) {
                predicates.add(cb.equal(root.get("assetName"), criteria.assetName()));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
