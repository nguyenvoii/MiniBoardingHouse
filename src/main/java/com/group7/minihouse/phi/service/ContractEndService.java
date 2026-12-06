package com.group7.minihouse.phi.service;

import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.event.ContractEndedEvent;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Điểm DUY NHẤT đổi trạng thái khi kết thúc hợp đồng: hợp đồng TERMINATED + phòng VACANT, rồi phát
 * ContractEndedEvent để ContractEndListener ghi lịch sử TERMINATED, gỡ người ở, chốt chỉ số. Cả Trả phòng
 * (CheckoutService.finalizeCheckout, đường chuẩn) và Chấm dứt sớm (ContractService.terminate, trường hợp đặc biệt)
 * đều gọi hàm này, nên hai đường không thể lệch nhau về trạng thái hợp đồng, phòng, lịch sử ở và chỉ số.
 * Gọi trong giao dịch của bên gọi.
 */
@Service
public class ContractEndService {

    private final ApplicationEventPublisher events;
    private final EntityManager em;

    public ContractEndService(ApplicationEventPublisher events, EntityManager em) {
        this.events = events;
        this.em = em;
    }

    public void end(RentalContract c, LocalDate endDate, String reason, Integer actorId, Integer finalElectric,
                    Integer finalWater) {
        // Đọc ngày nhận phòng mới nhất dưới cùng khóa hợp đồng với thao tác lưu biên bản.
        em.refresh(c, LockModeType.PESSIMISTIC_WRITE);
        String previous = c.getStatus();
        LocalDate earliestEnd = c.getHandoverDate() != null ? c.getHandoverDate() : c.getStartDate();
        ContractLifecycle.move(c, "TERMINATED");
        c.setActualEndDate(endDate.isBefore(earliestEnd) ? earliestEnd : endDate);
        c.getRoom().setStatus("VACANT");
        events.publishEvent(new ContractEndedEvent(c.getContractId(), c.getRoom().getRoomId(),
                c.getRoom().getProperty() == null ? null : c.getRoom().getProperty().getPropertyId(), endDate,
                finalElectric, finalWater, reason, actorId, previous));
    }
}
