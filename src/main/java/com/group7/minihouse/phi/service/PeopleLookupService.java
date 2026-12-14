package com.group7.minihouse.phi.service;

import com.group7.minihouse.phi.dto.PeopleDtos.PersonRow;
import com.group7.minihouse.phi.dto.PeopleDtos.VehicleHit;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.RoomResident;
import com.group7.minihouse.shared.entity.ShortStayGuest;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.entity.TenantVehicle;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.util.PlateNormalizer;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class PeopleLookupService {

    private static final String HOLDER = "HOLDER";
    private static final String RESIDENT = "RESIDENT";
    private static final String SHORT_STAY = "SHORT_STAY";
    private static final int MIN_PLATE_LENGTH = 3;

    private static final String PEOPLE_CONTRACT_STATUS = """
            (c.status in ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED')
                or (c.status in :preEffective and c.movedInOn is not null))
            """;

    private static final String PEOPLE_CONTRACTS = """
            select c from RentalContract c join fetch c.room join fetch c.tenant
            where c.room.property.propertyId = :propertyId and
            """ + PEOPLE_CONTRACT_STATUS;

    private static final String PEOPLE_CONTRACT_ORDER = """
            order by case when c.status in :preEffective then 1 else 0 end, c.startDate desc, c.contractId desc
            """;

    private static final String PROPERTY_VEHICLES = """
            select v from TenantVehicle v join fetch v.tenant
            left join fetch v.resident r left join fetch r.room rr left join rr.property p
            where v.isActive = true and ((%s) or (v.resident is null and exists (
                select c.contractId from RentalContract c
                where c.tenant = v.tenant and c.room.property.propertyId = :propertyId and %s
            )))
            """;

    private final EntityManager em;
    private final Clock clock;

    public PeopleLookupService(EntityManager em, Clock clock) {
        this.em = em;
        this.clock = clock;
    }

    public List<PersonRow> search(Integer propertyId, String q, boolean fullIdCard) {
        requireProperty(propertyId);
        LocalDate today = LocalDate.now(clock);
        var holders = em.createQuery(PEOPLE_CONTRACTS + PEOPLE_CONTRACT_ORDER, RentalContract.class)
                .setParameter("propertyId", propertyId)
                .setParameter("preEffective", ContractLifecycle.PRE_EFFECTIVE)
                .getResultList();
        var residents = em.createQuery("""
                select r from RoomResident r join fetch r.room
                where r.room.property.propertyId = :propertyId and r.isActive = true
                """, RoomResident.class)
                .setParameter("propertyId", propertyId)
                .getResultList();
        var guests = em.createQuery("""
                select g from ShortStayGuest g join fetch g.room
                where g.room.property.propertyId = :propertyId and g.cancelledAt is null
                  and g.arrivalDate <= :today and g.departureDate >= :today
                """, ShortStayGuest.class)
                .setParameter("propertyId", propertyId)
                .setParameter("today", today)
                .getResultList();

        Map<Integer, List<String>> holderPlates = new HashMap<>();
        Map<Integer, List<String>> residentPlates = new HashMap<>();
        var vehicles = em.createQuery(PROPERTY_VEHICLES.formatted(
                        "p.propertyId = :propertyId and r.isActive = true", PEOPLE_CONTRACT_STATUS)
                        + "order by v.plateNormalized", TenantVehicle.class)
                .setParameter("propertyId", propertyId)
                .setParameter("preEffective", ContractLifecycle.PRE_EFFECTIVE)
                .getResultList();
        for (TenantVehicle vehicle : vehicles) {
            RoomResident resident = vehicle.getResident();
            if (resident == null) {
                holderPlates.computeIfAbsent(vehicle.getTenant().getTenantId(), id -> new ArrayList<>())
                        .add(vehicle.getLicensePlate());
            } else {
                residentPlates.computeIfAbsent(resident.getResidentId(), id -> new ArrayList<>())
                        .add(vehicle.getLicensePlate());
            }
        }

        Map<Integer, Tenant> holdersByRoom = holdersByRoom(holders);
        List<PersonRow> rows = new ArrayList<>();
        for (RentalContract contract : holders) {
            var tenant = contract.getTenant();
            Room room = contract.getRoom();
            LocalDate since = contract.getMovedInOn() == null ? contract.getStartDate() : contract.getMovedInOn();
            rows.add(new PersonRow(HOLDER, tenant.getFullName(), room.getRoomCode(), room.getRoomId(), since,
                    tenant.getPhoneNumber(), tenant.getIdentityNumber(), OccupancyService.tempResidenceStatus(
                            contract.getTempResidenceRegisteredOn(), contract.getTempResidenceExempt()),
                    ContractLifecycle.PRE_EFFECTIVE.contains(contract.getStatus()),
                    List.copyOf(holderPlates.getOrDefault(tenant.getTenantId(), List.of())), contract.getContractId(),
                    tenant.getTenantId(), tenant.getFullName(), null));
        }
        for (RoomResident resident : residents) {
            Room room = resident.getRoom();
            Tenant holder = holdersByRoom.get(room.getRoomId());
            rows.add(new PersonRow(RESIDENT, resident.getFullName(), room.getRoomCode(), room.getRoomId(),
                    resident.getStartDate(), resident.getPhoneNumber(), resident.getIdentityNumber(),
                    OccupancyService.tempResidenceStatus(resident.getTempResidenceRegisteredOn(),
                            resident.getTempResidenceExempt()), false,
                    List.copyOf(residentPlates.getOrDefault(resident.getResidentId(), List.of())), null,
                    holder == null ? null : holder.getTenantId(), holder == null ? null : holder.getFullName(),
                    resident.getResidentId()));
        }
        for (ShortStayGuest guest : guests) {
            Room room = guest.getRoom();
            Tenant holder = holdersByRoom.get(room.getRoomId());
            rows.add(new PersonRow(SHORT_STAY, guest.getFullName(), room.getRoomCode(), room.getRoomId(),
                    guest.getArrivalDate(), guest.getPhoneNumber(), guest.getIdentityNumber(), null, false, List.of(),
                    null, holder == null ? null : holder.getTenantId(), holder == null ? null : holder.getFullName(), null));
        }

        String keyword = q == null ? "" : q.strip().toLowerCase(Locale.ROOT);
        String normalizedPlate = PlateNormalizer.normalize(q);
        return rows.stream()
                .filter(row -> keyword.isEmpty() || matches(row, keyword, normalizedPlate))
                .sorted(Comparator.comparing(PersonRow::roomCode, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(PersonRow::fullName, String.CASE_INSENSITIVE_ORDER))
                .map(row -> fullIdCard ? row : maskIdCard(row))
                .toList();
    }

    public List<VehicleHit> vehicles(Integer propertyId, String plateQuery) {
        requireProperty(propertyId);
        String normalized = PlateNormalizer.normalize(plateQuery);
        if (normalized == null || normalized.length() < MIN_PLATE_LENGTH) {
            throw new BusinessException("Nhập ít nhất 3 ký tự của biển số");
        }
        String platePattern = "%" + normalized + "%";
        var vehicles = em.createQuery(PROPERTY_VEHICLES.formatted("p.propertyId = :propertyId", "c.status in :occupying")
                        + "and v.plateNormalized like :plate order by v.plateNormalized", TenantVehicle.class)
                .setParameter("propertyId", propertyId)
                .setParameter("occupying", ContractLifecycle.OCCUPYING_ALL)
                .setParameter("plate", platePattern)
                .getResultList();
        Map<Integer, Room> holderRooms = vehicles.stream().anyMatch(v -> v.getResident() == null)
                ? latestHolderRooms(propertyId, platePattern) : Map.of();
        List<Integer> residentRoomIds = vehicles.stream().map(TenantVehicle::getResident)
                .filter(resident -> resident != null)
                .map(resident -> resident.getRoom().getRoomId()).distinct().toList();
        Map<Integer, Tenant> holdersByRoom = residentRoomIds.isEmpty() ? Map.of()
                : holdersByRoom(em.createQuery(PEOPLE_CONTRACTS + "and c.room.roomId in :roomIds\n"
                        + PEOPLE_CONTRACT_ORDER, RentalContract.class)
                        .setParameter("propertyId", propertyId)
                        .setParameter("preEffective", ContractLifecycle.PRE_EFFECTIVE)
                        .setParameter("roomIds", residentRoomIds)
                        .getResultList());
        List<VehicleHit> hits = new ArrayList<>();
        for (TenantVehicle vehicle : vehicles) {
            RoomResident resident = vehicle.getResident();
            if (resident != null) {
                Tenant holder = holdersByRoom.get(resident.getRoom().getRoomId());
                hits.add(new VehicleHit(vehicle.getLicensePlate(), vehicle.getVehicleType(), resident.getFullName(),
                        resident.getRoom().getRoomCode(), RESIDENT,
                        holder == null ? null : holder.getTenantId(), holder == null ? null : holder.getFullName()));
            } else {
                var tenant = vehicle.getTenant();
                Room room = holderRooms.get(tenant.getTenantId());
                if (room != null) {
                    hits.add(new VehicleHit(vehicle.getLicensePlate(), vehicle.getVehicleType(), tenant.getFullName(),
                            room.getRoomCode(), HOLDER, tenant.getTenantId(), tenant.getFullName()));
                }
            }
        }
        return hits;
    }

    private static Map<Integer, Tenant> holdersByRoom(List<RentalContract> contracts) {
        Map<Integer, Tenant> holders = new HashMap<>();
        for (RentalContract contract : contracts) {
            holders.putIfAbsent(contract.getRoom().getRoomId(), contract.getTenant());
        }
        return holders;
    }

    private Map<Integer, Room> latestHolderRooms(Integer propertyId, String platePattern) {
        var contracts = em.createQuery("""
                select c from RentalContract c join fetch c.room join fetch c.tenant
                where c.room.property.propertyId = :propertyId and c.status in :occupying and exists (
                    select v.vehicleId from TenantVehicle v where v.tenant = c.tenant and v.resident is null
                      and v.isActive = true and v.plateNormalized like :plate
                )
                order by c.startDate desc, c.contractId desc
                """, RentalContract.class)
                .setParameter("propertyId", propertyId)
                .setParameter("occupying", ContractLifecycle.OCCUPYING_ALL)
                .setParameter("plate", platePattern)
                .getResultList();
        Map<Integer, Room> rooms = new HashMap<>();
        for (RentalContract contract : contracts) {
            rooms.putIfAbsent(contract.getTenant().getTenantId(), contract.getRoom());
        }
        return rooms;
    }

    private void requireProperty(Integer propertyId) {
        if (propertyId == null) {
            throw new BusinessException("Phải chọn khu trọ");
        }
        if (em.find(Property.class, propertyId) == null) {
            throw BusinessException.notFound("Khu trọ");
        }
    }

    private static boolean matches(PersonRow row, String keyword, String normalizedPlate) {
        return contains(row.fullName(), keyword) || contains(row.phone(), keyword)
                || contains(row.idNumber(), keyword) || contains(row.roomCode(), keyword)
                || (normalizedPlate != null && normalizedPlate.length() >= MIN_PLATE_LENGTH
                    && row.plates().stream().map(PlateNormalizer::normalize)
                            .anyMatch(plate -> plate != null && plate.contains(normalizedPlate)));
    }

    private static boolean contains(String value, String keyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(keyword);
    }

    private static PersonRow maskIdCard(PersonRow row) {
        String id = row.idNumber();
        if (id != null) {
            int visibleFrom = id.length() > 4 ? id.length() - 4 : id.length();
            id = "*".repeat(visibleFrom) + id.substring(visibleFrom);
        }
        return new PersonRow(row.kind(), row.fullName(), row.roomCode(), row.roomId(), row.since(), row.phone(), id,
                row.tempResidenceStatus(), row.livingNoBilling(), row.plates(), row.contractId(), row.tenantId(),
                row.holderName(), row.residentId());
    }
}
