package com.group7.minihouse.phi.repository;

import com.group7.minihouse.shared.entity.MonthlyBillingPeriod;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BillingPeriodRepository extends JpaRepository<MonthlyBillingPeriod, Integer> {

    boolean existsByPropertyPropertyIdAndMonthYear(Integer propertyId, String monthYear);

    List<MonthlyBillingPeriod> findByPropertyPropertyIdOrderByMonthYearDesc(Integer propertyId);
    List<MonthlyBillingPeriod> findByStatusAndMonthYearOrderByBillingPeriodId(String status, String monthYear);

    @Query("select max(p.monthYear) from MonthlyBillingPeriod p where p.property.propertyId = :propertyId "
            + "and p.status <> 'DRAFT'")
    String latestNonDraftMonth(@Param("propertyId") Integer propertyId);
}
