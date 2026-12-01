package com.lmtung.order_service.repository;

import com.lmtung.order_service.model.Order;
import com.lmtung.order_service.model.OrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<Order, Long> {

    boolean existsByOrderNumber(String orderNumber);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Order o SET o.status = :newStatus, o.cancelReason = :cancelReason " +
            "WHERE o.id = :orderId AND o.status = :expectedStatus")
    int updateStatusIfCurrentEquals(@Param("orderId") Long orderId,
                                    @Param("expectedStatus") OrderStatus expectedStatus,
                                    @Param("newStatus") OrderStatus newStatus,
                                    @Param("cancelReason") String cancelReason);
}
