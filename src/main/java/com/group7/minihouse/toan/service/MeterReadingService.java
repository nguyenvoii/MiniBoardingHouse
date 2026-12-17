package com.group7.minihouse.toan.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import com.group7.minihouse.chi.service.RoomMeterReferenceService;
import com.group7.minihouse.chi.service.RoomMeterReferenceService.Kind;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.toan.dto.MeterDtos.*;
import com.group7.minihouse.shared.entity.MeterAdjustmentLog;
import com.group7.minihouse.shared.entity.MeterAnomalyAlert;
import com.group7.minihouse.shared.entity.MeterPhoto;
import com.group7.minihouse.shared.entity.MeterReading;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.entity.UtilityReadingPeriod;
import com.group7.minihouse.toan.repository.MeterAdjustmentLogRepository;
import com.group7.minihouse.toan.repository.MeterAnomalyAlertRepository;
import com.group7.minihouse.toan.repository.MeterPhotoRepository;
import com.group7.minihouse.toan.repository.MeterReadingRepository;
import com.group7.minihouse.toan.repository.UtilityReadingPeriodRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;

/**
 * Chi so dien nuoc (UC 53-60): ky ghi so, nhap/chot chi so, anh cong to, dieu chinh,
 * canh bao tang dot bien, lich su va so sanh tieu thu, chi so luc vao/ra.
 */
@Service
public class MeterReadingService {

    /** Tang tu muc nay (%) so voi ky truoc thi canh bao. */
    public static final BigDecimal ANOMALY_THRESHOLD_PERCENT = new BigDecimal("50");
    /** Ky truoc phai tieu thu it nhat muc nay moi so sanh (tranh chia cho 0 / nhieu du lieu be). */
    private static final int MIN_BASE_USAGE = 1;

    private final UtilityReadingPeriodRepository periodRepo;
    private final MeterReadingRepository readingRepo;
    private final MeterPhotoRepository photoRepo;
    private final MeterAdjustmentLogRepository adjustmentRepo;
    private final MeterAnomalyAlertRepository alertRepo;
    private final RoomMeterReferenceService meterReferences;

    @PersistenceContext
    private EntityManager em;

    public MeterReadingService(UtilityReadingPeriodRepository periodRepo, MeterReadingRepository readingRepo,
                               MeterPhotoRepository photoRepo, MeterAdjustmentLogRepository adjustmentRepo,
                               MeterAnomalyAlertRepository alertRepo, RoomMeterReferenceService meterReferences) {
        this.periodRepo = periodRepo;
        this.readingRepo = readingRepo;
        this.photoRepo = photoRepo;
        this.adjustmentRepo = adjustmentRepo;
        this.alertRepo = alertRepo;
        this.meterReferences = meterReferences;
    }

    // ------------------------------------------------------------------ UC 53: ky ghi so

    @Transactional
    public PeriodResponse createPeriod(PeriodRequest req) {
        if (req.propertyId() == null || req.periodName() == null || req.periodName().isBlank()
                || req.startDate() == null || req.endDate() == null) {
            throw bad("Cần propertyId, periodName, startDate, endDate");
        }
        if (req.endDate().isBefore(req.startDate())) {
            throw bad("Ngày kết thúc kỳ phải sau ngày bắt đầu");
        }
        if (periodRepo.existsByPropertyPropertyIdAndPeriodName(req.propertyId(), req.periodName())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Kỳ ghi số này đã tồn tại");
        }
        // Hai ky chong len nhau thi chi so, ky truoc va viec chon ky theo thang bi mo ho
        if (periodRepo.existsByPropertyPropertyIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                req.propertyId(), req.endDate(), req.startDate())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Khoảng thời gian trùng với một kỳ ghi số đã có của khu");
        }
        UtilityReadingPeriod p = new UtilityReadingPeriod();
        p.setProperty(ref(Property.class, req.propertyId()));
        p.setPeriodName(req.periodName().trim());
        p.setStartDate(req.startDate());
        p.setEndDate(req.endDate());
        p.setIsClosed(false);
        return toResponse(periodRepo.save(p));
    }

    @Transactional(readOnly = true)
    public List<PeriodResponse> listPeriods(Integer propertyId) {
        return periodRepo.findByPropertyPropertyIdOrderByStartDateDesc(propertyId).stream()
                .map(this::toResponse).toList();
    }

    @Transactional
    public PeriodResponse closePeriod(Integer periodId, boolean closed) {
        UtilityReadingPeriod p = findPeriod(periodId);
        p.setIsClosed(closed);
        return toResponse(p);
    }

    /** Job: tu dong chot (dong) cac ky ghi so da qua ngay ket thuc hon graceDays ngay. */
    @Transactional
    public int autoCloseExpiredPeriods(int graceDays, LocalDate today) {
        var expired = periodRepo.findByIsClosedAndEndDateBefore(false, today.minusDays(graceDays));
        expired.forEach(p -> p.setIsClosed(true));
        return expired.size();
    }

    // ------------------------------------------------------------------ UC 54, 55: nhap chi so + anh

    @Transactional
    public ReadingResponse recordReading(ReadingRequest req) {
        return recordReading(req, LocalDate.now());
    }

    private ReadingResponse recordReading(ReadingRequest req, LocalDate day) {
        validateReadingRequest(req);
        UtilityReadingPeriod period = findPeriod(req.periodId());
        requireOpen(period, "Kỳ ghi số đã đóng");
        Room room = lockRoom(period, req.roomId());
        if (readingRepo.findByPeriodPeriodIdAndRoomRoomId(req.periodId(), req.roomId()).isPresent()) {
            throw new BusinessException(HttpStatus.CONFLICT, "Phòng này đã có chỉ số trong kỳ");
        }
        return toResponse(saveReading(req, day, period, room));
    }

    private void validateReadingRequest(ReadingRequest req) {
        if (req.periodId() == null || req.roomId() == null || req.newElectric() == null
                || req.newWater() == null || req.recordedByUserId() == null) {
            throw bad("Cần periodId, roomId, newElectric, newWater, recordedByUserId");
        }
        if (req.newElectric() < 0 || req.newWater() < 0
                || (req.oldElectric() != null && req.oldElectric() < 0)
                || (req.oldWater() != null && req.oldWater() < 0)) {
            throw bad("Chỉ số điện và nước không được âm");
        }
    }

    private Room lockRoom(UtilityReadingPeriod period, Integer roomId) {
        Room room = em.find(Room.class, roomId);
        if (room == null) {
            throw notFound("Phòng " + roomId);
        }
        if (room.getProperty() != null && !room.getProperty().getPropertyId()
                .equals(period.getProperty().getPropertyId())) {
            throw bad("Phòng không thuộc khu của kỳ ghi số");
        }
        em.lock(room, LockModeType.PESSIMISTIC_WRITE);
        return room;
    }

    private MeterReading saveReading(ReadingRequest req, LocalDate day, UtilityReadingPeriod period, Room room) {
        int[] base = resolveOldValues(room, period, day, req.oldElectric(), req.oldWater());
        validateNewValues(req.newElectric(), req.newWater(), base[0], base[1]);

        MeterReading r = new MeterReading();
        r.setPeriod(period);
        r.setRoom(room);
        r.setOldElectric(base[0]);
        r.setNewElectric(req.newElectric());
        r.setOldWater(base[1]);
        r.setNewWater(req.newWater());
        r.setReadingDate(LocalDateTime.now());
        r.setRecordedByUser(ref(User.class, req.recordedByUserId()));
        r.setIsVerified(false);
        r = readingRepo.save(r);
        readingRepo.flush();
        em.refresh(r); // lay used_electric / used_water (cot tinh toan trong DB)

        addPhotoIfPresent(r, "ELECTRIC", req.electricPhotoUrl());
        addPhotoIfPresent(r, "WATER", req.waterPhotoUrl());
        detectAnomalies(r);
        return r;
    }

    private void validateNewValues(int electric, int water, int oldElectric, int oldWater) {
        if (electric < oldElectric) {
            throw bad("Chỉ số điện mới (" + electric + ") nhỏ hơn chỉ số cũ (" + oldElectric + ")");
        }
        if (water < oldWater) {
            throw bad("Chỉ số nước mới (" + water + ") nhỏ hơn chỉ số cũ (" + oldWater + ")");
        }
    }

    UtilityReadingPeriod lockOpenPeriod(Integer periodId, String closedMessage) {
        UtilityReadingPeriod period = em.find(UtilityReadingPeriod.class, periodId, LockModeType.PESSIMISTIC_WRITE);
        if (period == null) {
            throw notFound("Kỳ ghi số " + periodId);
        }
        requireOpen(period, closedMessage);
        return period;
    }

    private void requireOpen(UtilityReadingPeriod period, String closedMessage) {
        if (Boolean.TRUE.equals(period.getIsClosed())) {
            throw new BusinessException(HttpStatus.CONFLICT, closedMessage);
        }
    }

    // Được gọi trong giao dịch riêng của mỗi dòng lưới.
    BulkResult saveGridRow(Integer periodId, BulkRow row, Integer actorId, boolean manager) {
        if (row == null) {
            throw bad("Dòng chỉ số không hợp lệ");
        }
        var req = new ReadingRequest(periodId, row.roomId(), null, row.newElectric(), null, row.newWater(),
                actorId, null, null);
        validateReadingRequest(req);
        UtilityReadingPeriod period = lockOpenPeriod(periodId, "Kỳ ghi số đã đóng");
        Room room = lockRoom(period, row.roomId());
        MeterReading reading = readingRepo.findByPeriodPeriodIdAndRoomRoomId(periodId, row.roomId()).orElse(null);
        if (reading != null) {
            // Xác nhận từng phòng có thể chạy đồng thời với lô.
            em.refresh(reading, LockModeType.PESSIMISTIC_WRITE);
        }
        SaveStatus status;
        if (reading == null) {
            reading = saveReading(req, LocalDate.now(), period, room);
            status = SaveStatus.SAVED;
        } else if (row.newElectric().equals(reading.getNewElectric()) && row.newWater().equals(reading.getNewWater())) {
            status = SaveStatus.UNCHANGED;
        } else {
            if (Boolean.TRUE.equals(reading.getIsVerified())
                    || (!manager && !actorId.equals(reading.getRecordedByUser().getUserId()))) {
                throw new BusinessException(HttpStatus.CONFLICT, "Phòng này đã có chỉ số trong kỳ");
            }
            updatePendingReading(reading, row, actorId);
            status = SaveStatus.UPDATED;
        }
        var alerts = alertRepo.findByReadingReadingId(reading.getReadingId()).stream()
                .filter(a -> Boolean.FALSE.equals(a.getIsResolved())).map(this::toResponse).toList();
        var saved = toResponse(reading);
        return new BulkResult(row.roomId(), status, null, saved.readingId(), saved.oldElectric(), saved.newElectric(),
                saved.usedElectric(), saved.oldWater(), saved.newWater(), saved.usedWater(), saved.verified(),
                saved.recordedByUserId(), alerts);
    }

    private void updatePendingReading(MeterReading reading, BulkRow row, Integer actorId) {
        int[] base = resolveOldValues(reading.getRoom(), reading.getPeriod(), LocalDate.now(), null, null);
        if (base[0] != reading.getOldElectric() || base[1] != reading.getOldWater()) {
            throw new BusinessException(HttpStatus.CONFLICT, "Mốc chỉ số đã thay đổi, cần kiểm tra lại bản ghi");
        }
        validateNewValues(row.newElectric(), row.newWater(), reading.getOldElectric(), reading.getOldWater());
        String reason = "Sửa chỉ số chưa xác nhận trên lưới nhập nhanh";
        if (!row.newElectric().equals(reading.getNewElectric())) {
            logAdjustment(reading, "NEW_ELECTRIC", reading.getNewElectric(), row.newElectric(), reason, actorId);
            reading.setNewElectric(row.newElectric());
        }
        if (!row.newWater().equals(reading.getNewWater())) {
            logAdjustment(reading, "NEW_WATER", reading.getNewWater(), row.newWater(), reason, actorId);
            reading.setNewWater(row.newWater());
        }
        reading.setRecordedByUser(ref(User.class, actorId));
        refreshAnomalies(reading);
    }

    @Transactional(readOnly = true)
    public List<ReadingResponse> listReadings(Integer periodId) {
        return readingRepo.findByPeriodPeriodIdOrderByRoomRoomCode(periodId).stream()
                .map(this::toResponse).toList();
    }

    private static final java.util.List<String> LIVE_AT_PERIOD = java.util.List.of("ACTIVE", "EXPIRING_SOON",
            "EXPIRED", "TERMINATED");

    /**
     * M9/T5: cac phong can ghi chi so trong ky = phong co hop dong chong len ky (ke ca hop dong da cham dut giua ky,
     * vi tinh tien thang van tinh hop dong do) tru phong da co chi so. Moi phong 1 dong, lay khach cua hop dong sau cung.
     */
    @Transactional(readOnly = true)
    static boolean needsMeters(com.group7.minihouse.shared.entity.RentalContract c) {
        return (c.getElectricMode() == null || "BY_METER".equals(c.getElectricMode()))
                || (c.getWaterMode() == null || "BY_METER".equals(c.getWaterMode()));
    }

    public List<MissingRoom> missingRooms(Integer periodId) {
        UtilityReadingPeriod p = findPeriod(periodId);
        java.util.Set<Integer> done = new java.util.HashSet<>();
        readingRepo.findByPeriodPeriodIdOrderByRoomRoomCode(periodId).stream()
                .filter(r -> r.getClosingContract() == null)
                .forEach(r -> done.add(r.getRoom().getRoomId()));
        List<com.group7.minihouse.shared.entity.RentalContract> contracts = em.createQuery(
                "select c from RentalContract c where c.room.property.propertyId = :p and c.startDate <= :end "
                        + "and c.endDate >= :start and c.status in :st "
                        + "and (c.status <> 'TERMINATED' or not exists (select a.adjustmentId from ContractAdjustment a "
                        + "where a.contract = c and a.adjustmentType = 'TERMINATED' and a.adjustedAt < :startTime)) "
                        + "order by c.room.roomCode, c.startDate",
                com.group7.minihouse.shared.entity.RentalContract.class)
                .setParameter("p", p.getProperty().getPropertyId()).setParameter("end", p.getEndDate())
                .setParameter("start", p.getStartDate()).setParameter("st", LIVE_AT_PERIOD)
                .setParameter("startTime", p.getStartDate().atStartOfDay()).getResultList();
        java.util.Map<Integer, MissingRoom> byRoom = new java.util.LinkedHashMap<>();
        java.util.Map<Integer, Boolean> lastNeedsMeters = new java.util.HashMap<>();
        for (var c : contracts) {
            Integer roomId = c.getRoom().getRoomId();
            if (done.contains(roomId)) {
                continue;
            }
            lastNeedsMeters.put(roomId, needsMeters(c));
            byRoom.put(roomId, new MissingRoom(roomId, c.getRoom().getRoomCode(), c.getRoom().getFloor().getFloorNumber(),
                    c.getContractId(), c.getTenant().getFullName(), c.getStatus()));
        }
        byRoom.keySet().removeIf(id -> !lastNeedsMeters.get(id)); // hợp đồng cuối không dùng công tơ nào thì khỏi ghi chỉ số
        return new java.util.ArrayList<>(byRoom.values());
    }

    @Transactional(readOnly = true)
    public ReadingResponse getReading(Integer readingId) {
        return toResponse(findReading(readingId));
    }

    @Transactional
    public PhotoResponse addPhoto(Integer readingId, PhotoRequest req) {
        MeterReading r = findReading(readingId);
        if (req.photoUrl() == null || req.photoUrl().isBlank()) {
            throw bad("Thiếu photoUrl");
        }
        String type = req.meterType() == null ? "" : req.meterType().toUpperCase();
        if (!type.equals("ELECTRIC") && !type.equals("WATER")) {
            throw bad("meterType phải là ELECTRIC hoặc WATER");
        }
        return toResponse(savePhoto(r, type, req.photoUrl().trim()));
    }

    @Transactional(readOnly = true)
    public List<PhotoResponse> listPhotos(Integer readingId) {
        return photoRepo.findByReadingReadingId(readingId).stream().map(this::toResponse).toList();
    }

    // ------------------------------------------------------------------ UC 56: xac nhan & dieu chinh

    @Transactional
    public ReadingResponse confirmReading(Integer readingId) {
        MeterReading r = findReading(readingId);
        if (Boolean.TRUE.equals(r.getPeriod().getIsClosed())) { // SRS 13#12: giong adjustReading, ky da dong thi khong doi
            throw new BusinessException(HttpStatus.CONFLICT, "Kỳ ghi số đã đóng, không thể xác nhận chỉ số");
        }
        r.setIsVerified(true);
        return toResponse(r);
    }

    /**
     * Doi phong giua ky: neu phong cu da co chi so thuong trong ky thi dung chinh dong do lam chi so chot
     * (dieu chinh len so chot, co ghi lich su) thay vi bao trung. Tra ve id dong da chot, hoac rong neu khong co dong thuong.
     */
    @Transactional
    public java.util.Optional<Integer> closeExistingRegularReading(Integer periodId, Integer roomId, Integer electric, Integer water,
                                               Integer userId, com.group7.minihouse.shared.entity.RentalContract contract) {
        var existing = readingRepo.findByPeriodPeriodIdAndRoomRoomId(periodId, roomId);
        if (existing.isEmpty()) {
            return java.util.Optional.empty();
        }
        MeterReading r = existing.get();
        if (Boolean.TRUE.equals(r.getPeriod().getIsClosed())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Kỳ ghi số đã đóng");
        }
        if (electric < r.getNewElectric() || water < r.getNewWater()) {
            throw bad("Chỉ số chốt (" + electric + "/" + water + ") nhỏ hơn chỉ số đã ghi trong kỳ ("
                    + r.getNewElectric() + "/" + r.getNewWater() + ")");
        }
        if (electric != r.getNewElectric()) {
            adjustReading(r.getReadingId(), new AdjustRequest("NEW_ELECTRIC", electric, "Chốt chỉ số khi chuyển phòng", userId));
        }
        if (water != r.getNewWater()) {
            adjustReading(r.getReadingId(), new AdjustRequest("NEW_WATER", water, "Chốt chỉ số khi chuyển phòng", userId));
        }
        r.setClosingContract(contract);
        confirmReading(r.getReadingId());
        return java.util.Optional.of(r.getReadingId());
    }

    @Transactional
    public ReadingResponse adjustReading(Integer readingId, AdjustRequest req) {
        MeterReading r = findReading(readingId);
        em.lock(r.getRoom(), LockModeType.PESSIMISTIC_WRITE);
        em.refresh(r, LockModeType.PESSIMISTIC_WRITE);
        if (r.getClosingContract() != null && readingRepo.existsByPeriodPeriodIdAndRoomRoomIdAndReadingIdGreaterThan(
                r.getPeriod().getPeriodId(), r.getRoom().getRoomId(), readingId)) {
            throw new BusinessException(HttpStatus.CONFLICT, "Chỉ số chốt đã được dùng làm mốc cho chỉ số tiếp theo");
        }
        if (Boolean.TRUE.equals(r.getPeriod().getIsClosed())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Kỳ ghi số đã đóng, không thể điều chỉnh");
        }
        if (req.reason() == null || req.reason().isBlank()) {
            throw bad("Phải nhập lý do điều chỉnh");
        }
        if (req.newValue() == null || req.adjustedByUserId() == null) {
            throw bad("Cần newValue và adjustedByUserId");
        }
        if (req.newValue() < 0) {
            throw bad("Chỉ số điện và nước không được âm");
        }
        String field = req.adjustedField() == null ? "" : req.adjustedField().toUpperCase();
        int oldVal;
        switch (field) {
            case "NEW_ELECTRIC" -> {
                if (req.newValue() < r.getOldElectric()) {
                    throw bad("Chỉ số điện mới nhỏ hơn chỉ số cũ");
                }
                oldVal = r.getNewElectric();
                r.setNewElectric(req.newValue());
            }
            case "NEW_WATER" -> {
                if (req.newValue() < r.getOldWater()) {
                    throw bad("Chỉ số nước mới nhỏ hơn chỉ số cũ");
                }
                oldVal = r.getNewWater();
                r.setNewWater(req.newValue());
            }
            default -> throw bad("adjustedField phải là NEW_ELECTRIC hoặc NEW_WATER");
        }
        logAdjustment(r, field, oldVal, req.newValue(), req.reason().trim(), req.adjustedByUserId());
        r.setIsVerified(true);
        refreshAnomalies(r);
        return toResponse(r);
    }

    private void logAdjustment(MeterReading r, String field, int oldVal, int newVal, String reason, Integer userId) {
        MeterAdjustmentLog log = new MeterAdjustmentLog();
        log.setReading(r);
        log.setAdjustedField(field);
        log.setOldVal(oldVal);
        log.setNewVal(newVal);
        log.setReason(reason);
        log.setAdjustedBy(ref(User.class, userId));
        log.setAdjustedAt(LocalDateTime.now());
        adjustmentRepo.save(log);
    }

    private void refreshAnomalies(MeterReading r) {
        readingRepo.flush();
        em.refresh(r);
        // tinh lai canh bao chua xu ly cua ban ghi nay
        alertRepo.deleteByReadingReadingIdAndIsResolved(r.getReadingId(), false);
        alertRepo.flush();
        detectAnomalies(r);
    }

    @Transactional(readOnly = true)
    public List<AdjustmentLogResponse> listAdjustments(Integer readingId) {
        return adjustmentRepo.findByReadingReadingIdOrderByAdjustedAtDesc(readingId).stream()
                .map(l -> new AdjustmentLogResponse(l.getAdjId(), readingId, l.getAdjustedField(),
                        l.getOldVal(), l.getNewVal(), l.getReason(),
                        l.getAdjustedBy().getUserId(), l.getAdjustedAt()))
                .toList();
    }

    // ------------------------------------------------------------------ UC 57: canh bao tang dot bien

    @Transactional(readOnly = true)
    public List<AlertResponse> searchAlerts(Integer propertyId, Boolean resolved, Integer roomId) {
        return new DynamicQuery("select a from MeterAnomalyAlert a where 1 = 1")
                .always("a.reading.period.property.propertyId = :pid", "pid", propertyId)
                .and("a.isResolved = :resolved", "resolved", resolved)
                .and("a.reading.room.roomId = :rid", "rid", roomId)
                .orderBy("a.alertId desc")
                .list(em, MeterAnomalyAlert.class).stream().map(this::toResponse).toList();
    }

    @Transactional
    public AlertResponse resolveAlert(Integer alertId) {
        MeterAnomalyAlert a = alertRepo.findById(alertId)
                .orElseThrow(() -> notFound("Cảnh báo " + alertId));
        a.setIsResolved(true);
        return toResponse(a);
    }

    /** So sanh muc tieu thu voi ky truoc va tao canh bao neu tang vuot nguong. */
    void detectAnomalies(MeterReading r) {
        var prev = readingRepo.findFirstByRoomRoomIdAndPeriodEndDateLessThanOrderByPeriodEndDateDescReadingIdDesc(
                r.getRoom().getRoomId(), r.getPeriod().getStartDate());
        if (prev.isEmpty()) {
            return;
        }
        MeterReading p = prev.get();
        checkUsage(r, "ELECTRIC", "dien", usedOf(p.getNewElectric(), p.getOldElectric()),
                usedOf(r.getNewElectric(), r.getOldElectric()));
        checkUsage(r, "WATER", "nuoc", usedOf(p.getNewWater(), p.getOldWater()),
                usedOf(r.getNewWater(), r.getOldWater()));
    }

    private void checkUsage(MeterReading r, String type, String label, int prevUsed, int curUsed) {
        if (prevUsed < MIN_BASE_USAGE || curUsed <= prevUsed) {
            return;
        }
        BigDecimal pct = BigDecimal.valueOf(curUsed - prevUsed)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(prevUsed), 2, RoundingMode.HALF_UP);
        if (pct.compareTo(ANOMALY_THRESHOLD_PERCENT) < 0) {
            return;
        }
        MeterAnomalyAlert a = new MeterAnomalyAlert();
        a.setReading(r);
        a.setUtilityType(type);
        // cot DECIMAL(5,2) -> toi da 999.99
        a.setIncreasePercentage(pct.min(new BigDecimal("999.99")));
        a.setAlertMessage("Phong " + r.getRoom().getRoomCode() + ": " + label + " tang " + pct
                + "% so với kỳ trước (" + prevUsed + " -> " + curUsed + ")");
        a.setIsResolved(false);
        alertRepo.save(a);
    }

    // ------------------------------------------------------------------ UC 58, 59: lich su & so sanh

    @Transactional(readOnly = true)
    public ConsumptionHistory roomHistory(Integer roomId, LocalDate from, LocalDate to) {
        Room room = em.find(Room.class, roomId);
        if (room == null) {
            throw notFound("Phòng " + roomId);
        }
        List<ConsumptionPoint> points = readingRepo.findHistoryByRoom(roomId, orMin(from), orMax(to)).stream()
                .map(r -> new ConsumptionPoint(r.getPeriod().getPeriodId(), r.getPeriod().getPeriodName(),
                        r.getPeriod().getStartDate(),
                        usedOf(r.getNewElectric(), r.getOldElectric()),
                        usedOf(r.getNewWater(), r.getOldWater())))
                .toList();
        return new ConsumptionHistory(roomId, room.getRoomCode(), points);
    }

    /** Tong tieu thu toan khu theo tung ky - du lieu ve bieu do so sanh cac thang. */
    @Transactional(readOnly = true)
    public List<ConsumptionPoint> propertyComparison(Integer propertyId, LocalDate from, LocalDate to) {
        var byPeriod = new java.util.LinkedHashMap<Integer, long[]>();
        var meta = new java.util.LinkedHashMap<Integer, UtilityReadingPeriod>();
        for (MeterReading r : readingRepo.findHistoryByProperty(propertyId, orMin(from), orMax(to))) {
            UtilityReadingPeriod p = r.getPeriod();
            meta.putIfAbsent(p.getPeriodId(), p);
            long[] sum = byPeriod.computeIfAbsent(p.getPeriodId(), k -> new long[2]);
            sum[0] += usedOf(r.getNewElectric(), r.getOldElectric());
            sum[1] += usedOf(r.getNewWater(), r.getOldWater());
        }
        List<ConsumptionPoint> out = new ArrayList<>();
        byPeriod.forEach((id, sum) -> {
            UtilityReadingPeriod p = meta.get(id);
            out.add(new ConsumptionPoint(id, p.getPeriodName(), p.getStartDate(), sum[0], sum[1]));
        });
        return out;
    }

    // ------------------------------------------------------------------ UC 60: chi so luc vao / ra

    /** Ghi chi so ban dau khi khach bat dau thue (cap nhat chi so khoi dau cua phong). */
    @Transactional
    public MoveInResponse recordMoveIn(MoveInRequest req) {
        if (req.roomId() == null || req.electric() == null || req.water() == null
                || req.electric() < 0 || req.water() < 0) {
            throw bad("Cần roomId, electric >= 0, water >= 0");
        }
        Room room = em.find(Room.class, req.roomId());
        if (room == null) {
            throw notFound("Phòng " + req.roomId());
        }
        // L19: giong CheckinInspectionService, chi doi chi so ban dau khi phong chua tung co so doc (doi sau khi da
        // co ky tinh tien se lam lech luong tieu thu cac ky da tinh)
        boolean hasReadings = !em.createQuery("select m.readingId from MeterReading m where m.room.roomId = :r",
                Integer.class).setParameter("r", req.roomId()).setMaxResults(1).getResultList().isEmpty();
        if (hasReadings) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "Phòng đã có chỉ số trong các kỳ ghi số, không đổi chỉ số ban đầu được nữa");
        }
        room.setInitialElectricMeter(req.electric());
        room.setInitialWaterMeter(req.water());
        return new MoveInResponse(room.getRoomId(), room.getRoomCode(),
                room.getInitialElectricMeter(), room.getInitialWaterMeter());
    }

    /** Ghi chi so khi tra phong: luu nhu chi so cuoi cua ky duoc chon. */
    @Transactional
    public ReadingResponse recordMoveOut(MoveOutRequest req) {
        return recordReading(new ReadingRequest(req.periodId(), req.roomId(), null, req.electric(),
                null, req.water(), req.recordedByUserId(), req.electricPhotoUrl(), req.waterPhotoUrl()));
    }

    /**
     * Kiem chi so cuoi khi tra phong (F1): phai >= chi so cua ky ngay truoc (hoac chi so ban dau cua phong).
     * Goi truoc khi luu bien ban de loi hien ngay cho nguoi nhap, khong doi toi luc thanh ly.
     */
    @Transactional(readOnly = true)
    public void validateFinalReading(Integer roomId, LocalDate date, int electric, int water) {
        Room room = em.find(Room.class, roomId);
        if (room == null) {
            throw notFound("Phòng " + roomId);
        }
        UtilityReadingPeriod period = openPeriodAt(room, date);
        if (electric < 0 || water < 0) {
            throw bad("Chỉ số điện và nước không được âm");
        }
        int[] base = period == null ? baseBefore(room, date, date) : resolveOldValues(room, period, date, null, null);
        if (electric < base[0]) {
            throw bad("Chỉ số điện cuối (" + electric + ") nhỏ hơn chỉ số kỳ trước (" + base[0] + "), kiểm tra lại số vừa nhập");
        }
        if (water < base[1]) {
            throw bad("Chỉ số nước cuối (" + water + ") nhỏ hơn chỉ số kỳ trước (" + base[1] + "), kiểm tra lại số vừa nhập");
        }
    }

    /** Mốc điện/nước gần nhất trước ngày chốt: điền thay cho loại công tơ mà hợp đồng không dùng (cố định/công tơ tổng). */
    public int[] finalReadingBase(Integer roomId, LocalDate date) {
        Room room = em.find(Room.class, roomId);
        if (room == null) {
            throw notFound("Phòng " + roomId);
        }
        UtilityReadingPeriod period = openPeriodAt(room, date);
        return period == null ? baseBefore(room, date, date) : resolveOldValues(room, period, date, null, null);
    }

    public boolean hasMeterReplacement(Integer roomId, LocalDate from, LocalDate through) {
        return !meterReferences.replacements(roomId, from, through).isEmpty();
    }

    /**
     * F6: ghi chi so cuoi cua phong nhu so doc cua ky ghi so dang mo chua ngay do (de vao hoa don thang cuoi).
     * Phong da co so doc trong ky thi cap nhat theo so cuoi (co nhat ky dieu chinh). Khong nem loi khi so khong hop le
     * hoac khong co ky mo: tra false de goi trong giao dich cua nguoi khac khong lam hong giao dich do.
     */
    @Transactional
    public boolean recordFinalReading(Integer roomId, LocalDate date, int electric, int water, Integer userId) {
        Room room = em.find(Room.class, roomId);
        if (room == null || userId == null || electric < 0 || water < 0) {
            return false;
        }
        UtilityReadingPeriod period = openPeriodAt(room, date);
        if (period == null) {
            return false;
        }
        int[] base = resolveOldValues(room, period, date, null, null);
        if (electric < base[0] || water < base[1]) {
            return false;
        }
        var existing = readingRepo.findByPeriodPeriodIdAndRoomRoomId(period.getPeriodId(), roomId);
        if (existing.isPresent()) {
            MeterReading r = existing.get();
            if (electric < r.getOldElectric() || water < r.getOldWater()) {
                return false;
            }
            // Một dòng đã ghi không thể chứa chỉ số từ hai công tơ khác nhau.
            if (r.getReadingDate() != null) {
                var replacements = meterReferences.replacements(roomId, r.getReadingDate().toLocalDate(), date);
                if (!replacements.isEmpty()) {
                    return false;
                }
            }
            String reason = "Cập nhật theo chỉ số cuối của biên bản trả phòng";
            if (r.getNewElectric() != electric) {
                adjustReading(r.getReadingId(), new AdjustRequest("NEW_ELECTRIC", electric, reason, userId));
            }
            if (r.getNewWater() != water) {
                adjustReading(r.getReadingId(), new AdjustRequest("NEW_WATER", water, reason, userId));
            }
            if (!Boolean.TRUE.equals(r.getIsVerified())) {
                confirmReading(r.getReadingId());
            }
            return true;
        }
        ReadingResponse saved = recordReading(new ReadingRequest(period.getPeriodId(), roomId, null, electric, null,
                water, userId, null, null), date);
        confirmReading(saved.readingId()); // so do nhan vien nhap khi kiem tra phong = da xac nhan
        return true;
    }

    /**
     * Chốt chỉ số cuối của hợp đồng khi tất toán tháng cuối ngay lúc trả phòng: ghi vào kỳ ghi số đang mở của tháng
     * (chưa có kỳ thì tạo "Tháng M/YYYY"), đánh dấu là chỉ số chốt của hợp đồng đó để khách sau tính từ số này và kỳ
     * tính tiền không tính lại cho khách cũ. Trả false nếu không ghi được (kỳ của tháng đã đóng, số không hợp lệ).
     */
    @Transactional
    public boolean recordClosingReading(Integer roomId, LocalDate date, int electric, int water, Integer userId,
                                        com.group7.minihouse.shared.entity.RentalContract contract) {
        Room room = em.find(Room.class, roomId);
        if (room == null || room.getProperty() == null || userId == null || contract == null) {
            return false;
        }
        Integer propertyId = room.getProperty().getPropertyId();
        if (openPeriodAt(room, date) == null) {
            if (periodRepo.existsByPropertyPropertyIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(propertyId, date, date)) {
                return false; // kỳ của tháng đã đóng
            }
            java.time.YearMonth ym = java.time.YearMonth.from(date);
            String name = "Tháng " + ym.getMonthValue() + "/" + ym.getYear();
            if (periodRepo.existsByPropertyPropertyIdAndPeriodName(propertyId, name)) {
                return false;
            }
            createPeriod(new PeriodRequest(propertyId, name, ym.atDay(1), ym.atEndOfMonth()));
        }
        UtilityReadingPeriod period = openPeriodAt(room, date);
        if (period == null) {
            return false;
        }
        var existing = readingRepo.findByPeriodPeriodIdAndRoomRoomId(period.getPeriodId(), roomId);
        if (existing.isPresent() && existing.get().getClosingContract() != null) {
            return existing.get().getClosingContract().getContractId().equals(contract.getContractId());
        }
        if (existing.isPresent()) {
            try {
                closeExistingRegularReading(period.getPeriodId(), roomId, electric, water, userId, contract);
                return true;
            } catch (BusinessException e) {
                return false;
            }
        }
        if (!recordFinalReading(roomId, date, electric, water, userId)) {
            return false;
        }
        readingRepo.findByPeriodPeriodIdAndRoomRoomId(period.getPeriodId(), roomId)
                .ifPresent(r -> r.setClosingContract(contract));
        return true;
    }

    private UtilityReadingPeriod openPeriodAt(Room room, LocalDate date) {
        if (room.getProperty() == null) {
            return null;
        }
        List<UtilityReadingPeriod> l = em.createQuery("select p from UtilityReadingPeriod p "
                        + "where p.property.propertyId = :pr and p.startDate <= :d and p.endDate >= :d "
                        + "and p.isClosed = false order by p.startDate desc", UtilityReadingPeriod.class)
                .setParameter("pr", room.getProperty().getPropertyId()).setParameter("d", date)
                .setMaxResults(1).getResultList();
        return l.isEmpty() ? null : l.get(0);
    }

    private int[] baseBefore(Room room, LocalDate before, LocalDate day) {
        return resolveBaseline(room, previousReading(room, before), day, null, null, false);
    }

    // ------------------------------------------------------------------ helpers

    private int[] resolveOldValues(Room room, UtilityReadingPeriod period, LocalDate day,
                                   Integer reqElectric, Integer reqWater) {
        var closing = readingRepo.findFirstByPeriodPeriodIdAndRoomRoomIdAndClosingContractIsNotNullOrderByReadingIdDesc(
                period.getPeriodId(), room.getRoomId());
        MeterReading last = closing.orElseGet(() -> previousReading(room, period.getStartDate()));
        LocalDate through = day.isBefore(period.getEndDate()) ? day : period.getEndDate();
        LocalDate after = last == null ? null : closing.isPresent() && last.getReadingDate() != null
                ? last.getReadingDate().toLocalDate() : last.getPeriod() == null ? null : last.getPeriod().getEndDate();
        var handover = meterReferences.billingHandover(room, orMin(after), through);
        return resolveBaseline(room, last, through, reqElectric, reqWater, closing.isPresent(), handover);
    }

    private MeterReading previousReading(Room room, LocalDate before) {
        return readingRepo.findFirstByRoomRoomIdAndPeriodEndDateLessThanOrderByPeriodEndDateDescReadingIdDesc(
                room.getRoomId(), before).orElse(null);
    }

    private int[] resolveBaseline(Room room, MeterReading last, LocalDate through,
                                  Integer reqElectric, Integer reqWater, boolean closing) {
        return resolveBaseline(room, last, through, reqElectric, reqWater, closing, null);
    }

    private int[] resolveBaseline(Room room, MeterReading last, LocalDate through,
                                  Integer reqElectric, Integer reqWater, boolean closing,
                                  RoomMeterReferenceService.RoomMeters handover) {
        // Ngày lắp trùng ngày ghi số vẫn ưu tiên mốc lắp công tơ.
        LocalDate lastDate = last == null ? null
                : last.getReadingDate() != null ? last.getReadingDate().toLocalDate() : last.getPeriod().getEndDate();
        LocalDate from = handover == null ? orMin(lastDate) : handover.electric().recordedOn();
        var replacements = meterReferences.replacements(room.getRoomId(), from, through);
        Integer electric = replacements.get(Kind.ELECTRIC);
        Integer water = replacements.get(Kind.WATER);
        if (handover != null) {
            if ((electric == null && reqElectric != null && reqElectric != handover.electric().value())
                    || (water == null && reqWater != null && reqWater != handover.water().value())) {
                throw bad("Chỉ số cũ phải khớp biên bản nhận/trả phòng");
            }
            return new int[] { electric == null ? handover.electric().value() : baseline(reqElectric, electric, null, false),
                    water == null ? handover.water().value() : baseline(reqWater, water, null, false) };
        }
        return new int[] {
                baseline(reqElectric, electric, last == null ? room.getInitialElectricMeter() : last.getNewElectric(), closing),
                baseline(reqWater, water, last == null ? room.getInitialWaterMeter() : last.getNewWater(), closing)
        };
    }

    private int baseline(Integer requested, Integer installed, Integer previous, boolean closing) {
        if (installed != null) {
            if (requested != null && !requested.equals(installed)) {
                throw bad("Chỉ số cũ phải bằng chỉ số lúc lắp công tơ");
            }
            return installed;
        }
        if (closing && requested != null && !requested.equals(previous)) {
            throw bad("Chỉ số cũ phải bằng chỉ số chốt chuyển phòng trong kỳ");
        }
        return requested != null ? requested : Objects.requireNonNullElse(previous, 0);
    }

    private void addPhotoIfPresent(MeterReading r, String type, String url) {
        if (url != null && !url.isBlank()) {
            savePhoto(r, type, url.trim());
        }
    }

    private MeterPhoto savePhoto(MeterReading r, String type, String url) {
        MeterPhoto ph = new MeterPhoto();
        ph.setReading(r);
        ph.setMeterType(type);
        ph.setPhotoUrl(url);
        return photoRepo.save(ph);
    }

    private static LocalDate orMin(LocalDate d) {
        return d == null ? LocalDate.of(1900, 1, 1) : d;
    }

    private static LocalDate orMax(LocalDate d) {
        return d == null ? LocalDate.of(9999, 12, 31) : d;
    }

    private static int usedOf(Integer newVal, Integer oldVal) {
        return newVal - oldVal;
    }

    private UtilityReadingPeriod findPeriod(Integer id) {
        return periodRepo.findById(id).orElseThrow(() -> notFound("Kỳ ghi số " + id));
    }

    private MeterReading findReading(Integer id) {
        return readingRepo.findById(id).orElseThrow(() -> notFound("Chỉ số " + id));
    }

    private <T> T ref(Class<T> type, Integer id) {
        return em.getReference(type, id);
    }

    private PeriodResponse toResponse(UtilityReadingPeriod p) {
        return new PeriodResponse(p.getPeriodId(), p.getProperty().getPropertyId(), p.getPeriodName(),
                p.getStartDate(), p.getEndDate(), Boolean.TRUE.equals(p.getIsClosed()));
    }

    private ReadingResponse toResponse(MeterReading r) {
        return new ReadingResponse(r.getReadingId(), r.getPeriod().getPeriodId(), r.getRoom().getRoomId(),
                r.getRoom().getRoomCode(), r.getOldElectric(), r.getNewElectric(),
                usedOf(r.getNewElectric(), r.getOldElectric()), r.getOldWater(), r.getNewWater(),
                usedOf(r.getNewWater(), r.getOldWater()), r.getReadingDate(),
                r.getRecordedByUser().getUserId(), Boolean.TRUE.equals(r.getIsVerified()),
                r.getClosingContract() == null ? null : r.getClosingContract().getContractId());
    }

    private PhotoResponse toResponse(MeterPhoto p) {
        return new PhotoResponse(p.getPhotoId(), p.getReading().getReadingId(), p.getMeterType(), p.getPhotoUrl());
    }

    private AlertResponse toResponse(MeterAnomalyAlert a) {
        Room room = a.getReading().getRoom();
        return new AlertResponse(a.getAlertId(), a.getReading().getReadingId(), room.getRoomId(),
                room.getRoomCode(), a.getUtilityType(), a.getIncreasePercentage(), a.getAlertMessage(),
                Boolean.TRUE.equals(a.getIsResolved()));
    }

    private static BusinessException bad(String msg) {
        return new BusinessException(HttpStatus.BAD_REQUEST, msg);
    }

    private static BusinessException notFound(String what) {
        return new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy " + what);
    }
}
