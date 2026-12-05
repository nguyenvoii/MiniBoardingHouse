package com.group7.minihouse.viet.repository;

import com.group7.minihouse.viet.entity.RepairPrice;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RepairPriceRepository extends JpaRepository<RepairPrice, Integer> {
    @Query("select p from RepairPrice p join fetch p.category c"
            + " where :includeHidden = true or (p.active = true and c.isActive = true)"
            + " order by c.categoryName, p.name, p.priceId")
    List<RepairPrice> catalog(@Param("includeHidden") boolean includeHidden);
}
