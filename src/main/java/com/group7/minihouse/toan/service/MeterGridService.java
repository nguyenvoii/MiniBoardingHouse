package com.group7.minihouse.toan.service;

import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.export.TableData;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.toan.dto.MeterDtos.*;
import com.group7.minihouse.toan.repository.MeterGridRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class MeterGridService {
    private static final int MAX_ROWS = 200;
    private static final Logger log = LoggerFactory.getLogger(MeterGridService.class);
    private static final List<String> HEADERS = List.of("Phòng", "Tầng", "Người thuê", "Điện cũ", "Điện mới",
            "Điện tiêu thụ (kWh)", "Đơn giá điện", "Tiền điện", "Nước cũ", "Nước mới", "Nước tiêu thụ (m³)",
            "Đơn giá nước", "Tiền nước", "Trạng thái", "Ngày ghi");

    private final MeterReadingService readings;
    private final MeterGridRepository gridRepository;
    private final TransactionTemplate rowTransaction;

    public MeterGridService(MeterReadingService readings, MeterGridRepository gridRepository,
                            PlatformTransactionManager transactions) {
        this.readings = readings;
        this.gridRepository = gridRepository;
        this.rowTransaction = new TransactionTemplate(transactions);
        this.rowTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public List<BulkResult> save(int periodId, BulkRequest request, AuthUser actor) {
        if (request == null || request.rows() == null || request.rows().isEmpty()) {
            throw new BusinessException("Cần ít nhất một dòng chỉ số");
        }
        if (request.rows().size() > MAX_ROWS) {
            throw new BusinessException("Chỉ được lưu tối đa 200 dòng mỗi lần");
        }
        if (request.rows().stream().filter(java.util.Objects::nonNull).map(BulkRow::roomId)
                .filter(java.util.Objects::nonNull).distinct().count()
                < request.rows().stream().filter(java.util.Objects::nonNull).map(BulkRow::roomId)
                .filter(java.util.Objects::nonNull).count()) {
            throw new BusinessException("Một phòng chỉ được xuất hiện một lần trong mỗi lần lưu");
        }
        if (actor == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "Cần đăng nhập để ghi nhận người nhập chỉ số");
        }
        boolean manager = actor.hasRole("LANDLORD") || actor.hasRole("MANAGER");
        List<BulkResult> results = new ArrayList<>(request.rows().size());
        for (BulkRow row : request.rows()) {
            try {
                results.add(rowTransaction.execute(tx -> readings.saveGridRow(periodId, row, actor.userId(), manager)));
            } catch (BusinessException e) {
                results.add(error(row, e.getMessage()));
            } catch (RuntimeException e) {
                log.warn("Không lưu được dòng chỉ số, kỳ {}, phòng {}", periodId, row == null ? null : row.roomId(), e);
                results.add(error(row, "Không lưu được chỉ số, vui lòng thử lại"));
            }
        }
        return results;
    }

    private static BulkResult error(BulkRow row, String message) {
        return new BulkResult(row == null ? null : row.roomId(), SaveStatus.ERROR, message, null,
                null, row == null ? null : row.newElectric(), null,
                null, row == null ? null : row.newWater(), null, false, null, List.of());
    }

    @Transactional(readOnly = true)
    public GridResponse grid(int periodId) {
        return gridRepository.find(periodId, LocalDate.now(), MeterReadingService.ANOMALY_THRESHOLD_PERCENT)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy Kỳ ghi số " + periodId));
    }

    @Transactional
    public ConfirmAllResult confirmAll(int periodId) {
        readings.lockOpenPeriod(periodId, "Kỳ ghi số đã đóng, không thể xác nhận chỉ số");
        return gridRepository.confirmAll(periodId);
    }

    public static TableData exportTable(GridResponse grid) {
        List<List<Object>> rows = new ArrayList<>(grid.rows().size());
        for (GridRow row : grid.rows()) {
            boolean entered = row.readingId() != null;
            rows.add(Arrays.asList(row.roomCode(), row.floorNumber(), row.tenantName(),
                    entered ? row.oldElectric() : null, row.newElectric(), row.usedElectric(),
                    entered ? grid.electricUnitPrice() : null, charge(row.usedElectric(), grid.electricUnitPrice()),
                    entered ? row.oldWater() : null, row.newWater(), row.usedWater(),
                    entered ? grid.waterUnitPrice() : null, charge(row.usedWater(), grid.waterUnitPrice()),
                    entered ? (row.verified() ? "Đã xác nhận" : "Chờ xác nhận") : "Chưa nhập", row.readingDate()));
        }
        return new TableData("Chỉ số điện nước · " + grid.periodName(), HEADERS, rows);
    }

    private static BigDecimal charge(Integer used, BigDecimal price) {
        return used == null || price == null ? null : price.multiply(BigDecimal.valueOf(used));
    }
}
