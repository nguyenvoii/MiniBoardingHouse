package com.group7.minihouse.phi.service;

import com.group7.minihouse.phi.dto.ContractDtos.ContractResponse;
import com.group7.minihouse.shared.entity.ContractTemplate;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.RoomFurnishing;
import com.group7.minihouse.shared.entity.Tenant;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.params.provider.Arguments;

final class ContractFixtures {

    private ContractFixtures() {}

    static RentalContract completeContract() {
        var property = new Property();
        property.setLandlordName("Trần Thị Hồng");
        property.setLandlordAddress("12 đường Nguyễn Huệ");
        property.setLandlordIdentityNumber("079123456789");
        property.setLandlordPhone("0900000002");
        property.setAddress("25 đường Nguyễn Trãi");
        property.setHouseRules("Giữ yên lặng sau 22 giờ.\nGiữ vệ sinh chung.");

        var room = new Room();
        room.setRoomId(1);
        room.setProperty(property);
        room.setRoomCode("P101");
        room.setStatus("VACANT");
        room.setAreaSqm(new BigDecimal("22.50"));
        room.setMaxOccupants(2);
        room.setBaseRentPrice(new BigDecimal("3000000"));
        room.setDepositAmount(new BigDecimal("2000000"));
        var furnishing = new RoomFurnishing();
        furnishing.setRoom(room);
        furnishing.setItemName("Quạt trần");
        furnishing.setQuantity(1);
        room.getFurnishings().add(furnishing);

        var tenant = new Tenant();
        tenant.setTenantId(7);
        tenant.setFullName("Nguyễn Văn An");
        tenant.setIdentityNumber("012345678901");
        tenant.setPhoneNumber("0900000001");

        var template = new ContractTemplate();
        template.setTemplateId(2);
        template.setTermsContent("Hai bên cam kết thực hiện đúng thỏa thuận.");

        var contract = new RentalContract();
        contract.setContractCode("HD-P101");
        contract.setRoom(room);
        contract.setTenant(tenant);
        contract.setTemplate(template);
        contract.setStartDate(LocalDate.of(2026, 12, 1));
        contract.setEndDate(contract.getStartDate().plusYears(1));
        contract.setMonthlyRentPrice(room.getBaseRentPrice());
        contract.setDepositAmount(room.getDepositAmount());
        contract.setPaymentCycleMonths(1);
        contract.setPaymentDueDay(5);
        contract.setPaymentMethod("BOTH");
        contract.setElectricUnitPrice(new BigDecimal("3800"));
        contract.setWaterUnitPrice(new BigDecimal("16000"));
        contract.setElectricTerms("Điện theo công tơ");
        contract.setWaterTerms("Nước theo công tơ");
        return contract;
    }

    static Stream<Arguments> missingFields() {
        return Stream.of(
                missing("Họ tên bên cho thuê", c -> c.getRoom().getProperty().setLandlordName(" ")),
                missing("Địa chỉ bên cho thuê", c -> c.getRoom().getProperty().setLandlordAddress(null)),
                missing("CCCD bên cho thuê", c -> c.getRoom().getProperty().setLandlordIdentityNumber(null)),
                missing("Họ tên bên thuê", c -> c.getTenant().setFullName(null)),
                missing("CCCD bên thuê", c -> c.getTenant().setIdentityNumber(" ")),
                missing("Địa chỉ nhà", c -> c.getRoom().getProperty().setAddress(null)),
                missing("Số phòng", c -> c.getRoom().setRoomCode(null)),
                missing("Diện tích phòng", c -> c.getRoom().setAreaSqm(BigDecimal.ZERO)),
                missing("Thiết bị đi kèm (cần ít nhất một)", c -> c.getRoom().getFurnishings().clear()),
                missing("Giá thuê", c -> c.setMonthlyRentPrice(null)),
                missing("Ngày đóng tiền hằng tháng", c -> c.setPaymentDueDay(null)),
                missing("Phương thức thanh toán", c -> c.setPaymentMethod(null)),
                missing("Thời hạn thuê", c -> c.setEndDate(c.getStartDate())),
                missing("Tiền cọc", c -> c.setDepositAmount(null)),
                missing("Đơn giá điện", c -> c.setElectricUnitPrice(null)),
                missing("Đơn giá nước", c -> c.setWaterUnitPrice(BigDecimal.ZERO)),
                missing("Số người ở tối đa", c -> c.getRoom().setMaxOccupants(null)),
                missing("Nội quy", c -> c.getRoom().getProperty().setHouseRules(" \n")),
                missing("Quyền, nghĩa vụ và cam kết của các bên (mẫu hợp đồng)",
                        c -> c.getTemplate().setTermsContent(" ")));
    }

    private static Arguments missing(String label, Consumer<RentalContract> remove) {
        return Arguments.of(label, remove);
    }

    static ContractResponse activate(ContractWorkflowService workflow, RentalContract contract,
                                     byte[] image, Integer staffId, String ip) {
        Integer id = contract.getContractId();
        workflow.submit(id, staffId, ip);
        workflow.signAsTenant(id, contract.getTenant().getTenantId(), image, ip);
        return workflow.signAsLandlord(id, image, staffId, ip);
    }
}
