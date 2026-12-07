package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.group7.minihouse.shared.export.TableExporter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ContractPdfTest {

    @InjectMocks ContractService service;

    @Test
    void pdfLines_coDauVaDuMucDieu163() {
        var contract = ContractFixtures.completeContract();
        contract.setLateFeePerDay(new BigDecimal("10000"));
        var lines = service.pdfLines(contract);

        assertEquals("HỢP ĐỒNG THUÊ PHÒNG TRỌ", lines.get(0));
        for (String expected : List.of(
                "Họ tên bên cho thuê: Trần Thị Hồng", "Địa chỉ bên cho thuê: 12 đường Nguyễn Huệ",
                "CCCD bên cho thuê: 079123456789", "Họ tên bên thuê: Nguyễn Văn An",
                "CCCD bên thuê: 012345678901", "Địa chỉ nhà: 25 đường Nguyễn Trãi", "Số phòng: P101",
                "Diện tích phòng: 22.50 m²", "Quạt trần (số lượng: 1)", "Số người ở tối đa: 2",
                "Thời hạn thuê: từ 01/12/2026 đến 01/12/2027", "Ngày bàn giao: 01/12/2026",
                "Giá thuê: 3.000.000 đồng/tháng", "Tiền cọc: 2.000.000 đồng", "Phạt trễ hạn: 10.000 đồng/ngày",
                "Ngày đóng tiền hằng tháng: ngày 5", "Phương thức thanh toán: Tiền mặt hoặc chuyển khoản",
                "Điều khoản điện: Điện theo công tơ", "Điều khoản nước: Nước theo công tơ", "Nội quy:",
                "Giữ yên lặng sau 22 giờ.", "Giữ vệ sinh chung.",
                "Hai bên cam kết thực hiện đúng thỏa thuận.",
                "Hợp đồng có hiệu lực kể từ khi đủ chữ ký của hai bên.")) {
            assertTrue(lines.contains(expected), expected);
        }
        contract.setHandoverDate(LocalDate.of(2026, 12, 3));
        assertTrue(service.pdfLines(contract).contains("Ngày bàn giao: 03/12/2026"));
        String signingSpace = lines.get(lines.size() - 1);
        assertTrue(signingSpace.contains("Bên thuê (ký, ghi rõ họ tên)"));
        assertTrue(signingSpace.contains("Bên cho thuê (ký, ghi rõ họ tên)"));
    }

    @Test
    void toTextPdf_taoDuocPdfVoiTiengVietCoDau() {
        var exporter = new TableExporter("");
        byte[] pdf = assertDoesNotThrow(() -> exporter.toTextPdf("HỢP ĐỒNG THUÊ PHÒNG TRỌ",
                List.of("Trần Thị Hồng thuê phòng tại đường Nguyễn Huệ.")));

        assertEquals("%PDF", new String(pdf, 0, 4, StandardCharsets.US_ASCII));
    }
}
