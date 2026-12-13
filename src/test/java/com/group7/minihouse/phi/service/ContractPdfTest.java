package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.group7.minihouse.shared.entity.ContractTemplate;
import com.group7.minihouse.shared.entity.PropertyServiceRate;
import com.group7.minihouse.shared.export.PaperDocument;
import com.group7.minihouse.shared.export.PaperPdfWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ContractPdfTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 10);

    private static String flat(PaperDocument doc) {
        return doc.blocks().stream()
                .map(b -> String.join(" ", java.util.stream.Stream.of(b.lead(), b.text(), b.leadRight(), b.textRight())
                        .filter(java.util.Objects::nonNull).toList()))
                .collect(Collectors.joining("\n"));
    }

    private static PropertyServiceRate service(String name, String type, String price) {
        var s = new PropertyServiceRate();
        s.setServiceName(name);
        s.setChargeType(type);
        s.setUnitPrice(new BigDecimal(price));
        return s;
    }

    @Test
    void toHopDongCoQuocHieuMuoiDieuVaGiaDienNuoc() {
        var contract = ContractFixtures.completeContract();
        contract.setLateFeePerDay(new BigDecimal("10000"));
        contract.setElectricUnitPrice(new BigDecimal("3812"));
        contract.setWaterUnitPrice(new BigDecimal("30000"));
        contract.setRentIncreaseNoticeDays(30);
        contract.setHandoverElectricMeter(120);
        var text = flat(ContractDocumentBuilder.build(contract,
                List.of(service("Internet", "PER_PERSON", "30000")), DAY));

        for (String expected : List.of(
                "HỢP ĐỒNG THUÊ PHÒNG TRỌ", "Số: HD-P101", "ngày 10 tháng 12 năm 2026",
                "Họ và tên: Trần Thị Hồng", "Số CCCD: 079123456789", "Họ và tên: Nguyễn Văn An",
                "Điều 1. Địa điểm và phòng cho thuê", "phòng P101", "22,5 m²",
                "Điều 2. Thời hạn thuê", "Từ ngày 01/12/2026 đến ngày 01/12/2027", "ít nhất 30 ngày",
                "Điều 3. Giá thuê", "3.000.000 đồng (bằng chữ: Ba triệu đồng)/tháng",
                "2.000.000 đồng (bằng chữ: Hai triệu đồng)", "3.812 đồng/kWh", "30.000 đồng/m³",
                "không vượt mức quy định của pháp luật", "Internet: 30.000 đồng/người/tháng",
                "hạn đóng trước ngày 5", "Tiền mặt hoặc chuyển khoản", "10.000 đồng cho mỗi ngày chậm",
                "Điều 4. Bàn giao phòng", "điện 120 kWh; nước ..........", "Quạt trần (số lượng: 1)",
                "Điều 5. Số người ở, đăng ký tạm trú",
                "Bên A có trách nhiệm phối hợp, cung cấp thông tin và giấy tờ cần thiết",
                "Mỗi bên chịu trách nhiệm trước pháp luật", "Giữ yên lặng sau 22 giờ.", "Giữ vệ sinh chung.",
                "Điều 6. Quyền, nghĩa vụ và cam kết của các bên", "Hai bên cam kết thực hiện đúng thỏa thuận.",
                "Điều 7. Điều khoản thi hành", "Điều 8. Thỏa thuận khác", "BÊN CHO THUÊ (Bên A)")) {
            assertTrue(text.contains(expected), "Thiếu: " + expected + "\n" + text);
        }
    }

    @Test
    void hopDongCuChuaCoGiaThiGhiTheoBangGiaKhu() {
        var contract = ContractFixtures.completeContract();
        contract.setElectricUnitPrice(null);
        contract.setWaterUnitPrice(null);
        var text = flat(ContractDocumentBuilder.build(contract, List.of(), DAY));
        assertTrue(text.contains("bảng giá điện, nước của khu trọ"), text);
        assertFalse(text.contains("đồng/kWh"), text);
    }

    @Test
    void nuocCoDinhTheoPhongGhiRoTrongHopDong() {
        var contract = ContractFixtures.completeContract();
        contract.setWaterMode("FIXED_ROOM");
        contract.setWaterFixedPrice(new BigDecimal("80000"));
        var text = flat(ContractDocumentBuilder.build(contract, List.of(), DAY));
        assertTrue(text.contains("Tiền nước tính cố định 80.000 đồng/phòng/tháng, không theo chỉ số công tơ"), text);
        assertFalse(text.contains("đồng/m³"), text);
    }

    @Test
    void nuocCoDinhTheoNguoiGhiRoTrongHopDong() {
        var contract = ContractFixtures.completeContract();
        contract.setWaterMode("PER_PERSON");
        contract.setWaterFixedPrice(new BigDecimal("50000"));
        var text = flat(ContractDocumentBuilder.build(contract, List.of(), DAY));
        assertTrue(text.contains("Tiền nước tính cố định 50.000 đồng/người/tháng, không theo chỉ số công tơ"), text);
    }

    @Test
    void congToTongGhiCachChiaTheoCauHinhKhu() {
        var contract = ContractFixtures.completeContract();
        contract.setElectricMode("SHARED");
        contract.setWaterMode("SHARED");
        contract.getRoom().getProperty().setSharedAllocation("PER_ROOM");
        var perRoom = flat(ContractDocumentBuilder.build(contract, List.of(), DAY));
        assertTrue(perRoom.contains("Tiền điện được chia theo công tơ tổng của khu trọ theo số phòng"), perRoom);
        assertTrue(perRoom.contains("Tiền nước được chia theo công tơ tổng của khu trọ theo số phòng"), perRoom);
        assertTrue(perRoom.contains("không vượt số tiền ghi trên hóa đơn của đơn vị bán điện"), perRoom);
        contract.getRoom().getProperty().setSharedAllocation("PER_RESIDENT");
        assertTrue(flat(ContractDocumentBuilder.build(contract, List.of(), DAY)).contains("theo số người ở"));
    }

    @Test
    void hopDongTheoCongToGiuNguyenChuCu() {
        var contract = ContractFixtures.completeContract();
        contract.setElectricUnitPrice(new BigDecimal("3812"));
        contract.setWaterUnitPrice(new BigDecimal("30000"));
        var text = flat(ContractDocumentBuilder.build(contract, List.of(), DAY));
        assertTrue(text.contains("Tiền điện: 3.812 đồng/kWh; tiền nước: 30.000 đồng/m³, tính theo chỉ số công tơ của phòng "
                + "ghi vào cuối mỗi kỳ."), text);
    }

    @Test
    void mauMoiCoSanDieuSauBayDuocGiuSoDieu() {
        var contract = ContractFixtures.completeContract();
        var template = new ContractTemplate();
        template.setTermsContent("Điều 6. Quyền và nghĩa vụ của Bên A\n6.1. Quyền: kiểm tra phòng.\n"
                + "Điều 7. Quyền và nghĩa vụ của Bên B\n7.1. Quyền: nhận phòng.");
        contract.setTemplate(template);
        var text = flat(ContractDocumentBuilder.build(contract, List.of(), DAY));
        assertTrue(text.contains("Điều 6. Quyền và nghĩa vụ của Bên A"), text);
        assertTrue(text.contains("7.1. Quyền: nhận phòng."), text);
        assertTrue(text.contains("Điều 8. Điều khoản thi hành"), text);
        assertTrue(text.contains("Điều 9. Thỏa thuận khác"), text);
    }

    @Test
    void banXemTruocThieuThongTinThiInDongCham() {
        var contract = new com.group7.minihouse.shared.entity.RentalContract();
        contract.setRoom(ContractFixtures.completeContract().getRoom());
        var text = flat(ContractDocumentBuilder.build(contract, List.of(), DAY));
        assertTrue(text.contains("(cấp khi lưu hợp đồng)"), text);
        assertTrue(text.contains("Họ và tên: .........."), text);
        assertTrue(text.contains("Từ ngày .......... đến ngày .........."), text);
    }

    @Test
    void pdfDungDuocVaCoTiengVietCoDau() throws Exception {
        var contract = ContractFixtures.completeContract();
        contract.setElectricUnitPrice(new BigDecimal("3812"));
        contract.setWaterUnitPrice(new BigDecimal("30000"));
        byte[] pdf = new PaperPdfWriter().write(ContractDocumentBuilder.build(contract,
                List.of(service("Internet", "PER_PERSON", "30000")), DAY));
        assertEquals("%PDF", new String(pdf, 0, 4, StandardCharsets.US_ASCII));
        Path out = Path.of("target", "hop-dong-mau.pdf");
        Files.write(out, pdf); // để xem bằng mắt khi cần
        assertTrue(pdf.length > 3000);
    }
}
