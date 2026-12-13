package com.group7.minihouse.phi.service;

import com.group7.minihouse.shared.entity.ContractTemplate;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.PropertyServiceRate;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.export.PaperDocument;
import com.group7.minihouse.shared.util.VietnameseNumber;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dựng nội dung tờ hợp đồng thuê phòng trọ theo 9 Điều. Một nguồn duy nhất cho bản PDF và khung xem trước khi lập
 * hợp đồng. Hợp đồng chưa lưu (bản xem trước) có thể thiếu thông tin: chỗ trống in dòng chấm để điền tay.
 */
final class ContractDocumentBuilder {

    private static final String BLANK = "..........";
    private static final Pattern ARTICLE = Pattern.compile("^\\s*Điều\\s+(\\d+)\\b.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern CLAUSE = Pattern.compile("^\\s*(\\d+(?:\\.\\d+)+)[.)]?\\s+(.*)$");
    private static final Pattern OLD_NUMBERED = Pattern.compile("^\\s*(\\d+)[.)]\\s+(.*)$");

    private ContractDocumentBuilder() {}

    static final String DEFAULT_DEPOSIT_REFUND = "Bên A hoàn trả tiền cọc khi hợp đồng chấm dứt, sau khi Bên B đã "
            + "bàn giao phòng và thanh toán đủ các khoản phải trả; Bên A được khấu trừ các khoản Bên B còn nợ và "
            + "chi phí khắc phục hư hỏng do lỗi của Bên B.";

    static PaperDocument build(RentalContract c, List<PropertyServiceRate> services, LocalDate today) {
        Room room = c.getRoom();
        Property property = room == null ? null : room.getProperty();
        Tenant tenant = c.getTenant();
        String address = property == null ? null : property.getAddress();
        var d = PaperDocument.builder();

        d.nationalHeader().title("HỢP ĐỒNG THUÊ PHÒNG TRỌ")
                .subtitle("Số: " + (c.getContractCode() == null ? "(cấp khi lưu hợp đồng)" : c.getContractCode()));
        d.text("Hôm nay, ngày " + two(today.getDayOfMonth()) + " tháng " + two(today.getMonthValue()) + " năm "
                + today.getYear() + ", tại " + or(address) + ", chúng tôi gồm:", null);

        d.party("BÊN CHO THUÊ (Bên A)");
        d.text("Họ và tên: " + or(property == null ? null : property.getLandlordName()), null);
        d.text("Số CCCD: " + or(property == null ? null : property.getLandlordIdentityNumber()), null);
        d.text("Số điện thoại: " + or(property == null ? null : property.getLandlordPhone()), null);
        d.text("Địa chỉ: " + or(property == null ? null : property.getLandlordAddress()), null);

        d.party("BÊN THUÊ (Bên B)");
        d.text("Họ và tên: " + or(tenant == null ? null : tenant.getFullName()), "tenant");
        d.text("Số CCCD: " + or(tenant == null ? null : tenant.getIdentityNumber()), "tenant");
        d.text("Số điện thoại: " + or(tenant == null ? null : tenant.getPhoneNumber()), "tenant");
        d.text("Địa chỉ thường trú: " + or(tenant == null ? null : tenant.getPermanentAddress()), "tenant");
        d.text("Sau đây gọi chung là “Hai bên” hoặc “Các bên”. Hai bên thống nhất ký hợp đồng thuê phòng trọ với "
                + "các điều khoản sau:", null);

        // Điều 1
        d.heading("Điều 1. Địa điểm và phòng cho thuê");
        d.clause("1.1.", "Bên A đồng ý cho Bên B thuê phòng " + or(room == null ? null : room.getRoomCode())
                + " tại địa chỉ " + or(address) + " để sử dụng làm nơi ở.", "room");
        d.clause("1.2.", "Diện tích phòng: " + (room == null || room.getAreaSqm() == null ? BLANK
                : room.getAreaSqm().stripTrailingZeros().toPlainString().replace('.', ',') + " m²") + ". Số người ở tối đa: "
                + (room == null || room.getMaxOccupants() == null ? BLANK : room.getMaxOccupants() + " người") + ".", "room");

        // Điều 2
        d.heading("Điều 2. Thời hạn thuê");
        d.clause("2.1.", "Từ ngày " + date(c.getStartDate()) + " đến ngày " + date(c.getEndDate()) + ".", "start");
        d.clause("2.2.", "Hết thời hạn, hai bên có thể gia hạn bằng phụ lục hợp đồng có chữ ký của cả hai bên.", "end");
        int notice = c.getRentIncreaseNoticeDays() == null ? 30 : c.getRentIncreaseNoticeDays();
        d.clause("2.3.", "Giá thuê chỉ được điều chỉnh bằng phụ lục hợp đồng do hai bên cùng ký. Bên A phải báo trước "
                + "cho Bên B ít nhất " + notice + " ngày trước ngày áp dụng giá mới. Nếu Bên B không đồng ý với giá "
                + "mới, hai bên thương lượng hoặc chấm dứt hợp đồng theo quy định của pháp luật.", "notice");

        // Điều 3
        d.heading("Điều 3. Giá thuê, tiền đặt cọc và phương thức thanh toán");
        d.clause("3.1.", "Tiền thuê phòng: " + moneyWithWords(c.getMonthlyRentPrice()) + "/tháng.", "rent");
        d.clause("3.2.", "Tiền đặt cọc: " + moneyWithWords(c.getDepositAmount()) + ". Điều kiện hoàn cọc: "
                + (blank(c.getDepositRefundConditions()) ? DEFAULT_DEPOSIT_REFUND : c.getDepositRefundConditions().trim()),
                "deposit");
        d.clause("3.3.", utilityText(c), "electric");
        if (!blank(c.getElectricTerms())) {
            d.bullet("Điều khoản điện bổ sung: " + c.getElectricTerms().trim(), "electric");
        }
        if (!blank(c.getWaterTerms())) {
            d.bullet("Điều khoản nước bổ sung: " + c.getWaterTerms().trim(), "water");
        }
        if (services == null || services.isEmpty()) {
            d.clause("3.4.", "Phí dịch vụ: theo bảng giá dịch vụ của khu trọ tại thời điểm tính tiền.", null);
        } else {
            d.clause("3.4.", "Phí dịch vụ hằng tháng, tính theo số lượng thực tế:", null);
            for (PropertyServiceRate s : services) {
                d.bullet(s.getServiceName() + ": " + ContractText.money(s.getUnitPrice(), 0) + " đồng/" + unit(s.getChargeType()), null);
            }
        }
        if (!blank(c.getServiceTerms())) {
            d.bullet("Điều khoản dịch vụ bổ sung: " + c.getServiceTerms().trim(), null);
        }
        int cycle = c.getPaymentCycleMonths() == null ? 1 : c.getPaymentCycleMonths();
        d.clause("3.5.", "Tiền phòng thu " + (cycle == 1 ? "hằng tháng" : "mỗi " + cycle + " tháng") + ", hạn đóng trước ngày "
                + (c.getPaymentDueDay() == null ? BLANK : c.getPaymentDueDay()) + " của kỳ. Tháng đầu tiên tính theo số ngày "
                + "ở thực tế. Các chi phí khác thanh toán theo hóa đơn hằng tháng.", "due");
        d.clause("3.6.", "Phương thức thanh toán: " + ContractText.paymentMethod(c.getPaymentMethod(), BLANK) + ".", "method");
        if (c.getLateFeePerDay() != null && c.getLateFeePerDay().signum() > 0) {
            d.clause("3.7.", "Thanh toán chậm hạn: Bên B chịu khoản phạt " + ContractText.money(c.getLateFeePerDay(), 0)
                    + " đồng cho mỗi ngày chậm.", "late");
        }

        // Điều 4
        d.heading("Điều 4. Bàn giao phòng");
        d.clause("4.1.", "Chỉ số công tơ lúc bàn giao: điện " + meter(c.getHandoverElectricMeter()) + " kWh; nước "
                + meter(c.getHandoverWaterMeter()) + " m³.", "handoverElectric");
        d.clause("4.2.", "Tài sản bàn giao kèm phòng:", null);
        if (room == null || room.getFurnishings().isEmpty()) {
            d.note("Không có tài sản nào bàn giao kèm phòng.");
        } else {
            for (var item : room.getFurnishings()) {
                d.bullet(item.getItemName() + (item.getQuantity() == null ? "" : " (số lượng: " + item.getQuantity() + ")"), null);
            }
        }
        LocalDate handover = c.getHandoverDate() != null ? c.getHandoverDate() : c.getStartDate();
        d.clause("4.3.", "Hai bên cùng kiểm tra hiện trạng phòng và tài sản vào ngày bàn giao " + date(handover)
                + ", lập biên bản nhận phòng có chữ ký của hai bên để làm căn cứ khi trả phòng.", null);

        // Điều 5
        d.heading("Điều 5. Số người ở, đăng ký tạm trú, lưu trú và an ninh");
        d.clause("5.1.", "Số người ở tối đa là " + (room == null || room.getMaxOccupants() == null ? BLANK
                : room.getMaxOccupants()) + " người, gồm Bên B và những người ở cùng đã được khai báo với Bên A.", "room");
        d.clause("5.2.", "Bên B có trách nhiệm chủ động thực hiện thủ tục đăng ký, gia hạn tạm trú theo đúng quy định "
                + "của pháp luật về cư trú, trong thời hạn 30 ngày kể từ ngày đến ở, và báo lại cho Bên A khi đã đăng ký. "
                + "Bên A có trách nhiệm phối hợp, cung cấp thông tin và giấy tờ cần thiết để Bên B thực hiện thủ tục. "
                + "Mỗi bên chịu trách nhiệm trước pháp luật đối với hành vi vi phạm thuộc nghĩa vụ của mình.", null);
        d.clause("5.3.", "Người thân, bạn bè ở lại qua đêm dưới 30 ngày phải được Bên B báo cho Bên A (kèm họ tên, số CCCD "
                + "và số điện thoại) để Bên A thông báo lưu trú theo quy định.", null);
        d.clause("5.4.", "Bên B tuân thủ các quy định về an ninh trật tự, phòng cháy chữa cháy và nội quy khu trọ dưới đây:", null);
        if (property != null && !blank(property.getHouseRules())) {
            for (String line : property.getHouseRules().split("\\R")) {
                String rule = line.strip().replaceFirst("^[-•*]\\s*", "").replaceFirst("^\\d+[.)]\\s*", "");
                if (!rule.isEmpty()) {
                    d.bullet(rule, null);
                }
            }
        } else {
            d.note("Khu trọ chưa khai nội quy.");
        }

        // Điều 6, 7: quyền nghĩa vụ từ mẫu hợp đồng
        int last = appendTemplate(d, c.getTemplate());

        // Điều cuối
        d.heading("Điều " + (last + 1) + ". Điều khoản thi hành");
        d.clause((last + 1) + ".1.", "Hợp đồng có hiệu lực kể từ ngày hai bên cùng ký.", null);
        d.clause((last + 1) + ".2.", "Hợp đồng này không được chuyển nhượng cho bên thứ ba khi chưa có sự đồng ý bằng "
                + "văn bản của Bên A.", null);
        d.clause((last + 1) + ".3.", "Mọi sửa đổi, bổ sung phải được lập thành văn bản (phụ lục) có chữ ký của cả hai bên "
                + "và là một phần không tách rời của hợp đồng.", null);
        d.clause((last + 1) + ".4.", "Tranh chấp phát sinh được hai bên thương lượng giải quyết; nếu không thỏa thuận được "
                + "thì đưa ra Tòa án có thẩm quyền.", null);
        d.clause((last + 1) + ".5.", "Hợp đồng được lập thành 02 bản, mỗi bên giữ 01 bản, có giá trị pháp lý như nhau.", null);
        d.heading("Điều " + (last + 2) + ". Thỏa thuận khác");
        d.text(BLANK + BLANK + BLANK + BLANK + BLANK + BLANK, null);

        d.signatures("BÊN CHO THUÊ (Bên A)", property == null ? "" : nz(property.getLandlordName()),
                "BÊN THUÊ (Bên B)", tenant == null ? "" : nz(tenant.getFullName()));
        return d.build();
    }

    /** Chép nội dung mẫu: giữ nguyên "Điều N." của mẫu 9 Điều, hoặc gói mẫu cũ (đánh số 1., 2., ...) vào một Điều. Trả về số Điều cuối. */
    private static int appendTemplate(PaperDocument.Builder d, ContractTemplate template) {
        String content = template == null ? null : template.getTermsContent();
        if (blank(content)) {
            d.heading("Điều 6. Quyền, nghĩa vụ và cam kết của các bên");
            d.note("Chưa có nội dung mẫu hợp đồng.");
            return 6;
        }
        boolean hasArticles = content.lines().anyMatch(l -> ARTICLE.matcher(l).matches());
        int last = hasArticles ? 5 : 6;
        if (!hasArticles) {
            d.heading("Điều 6. Quyền, nghĩa vụ và cam kết của các bên");
        }
        for (String raw : content.split("\\R")) {
            String line = raw.strip();
            if (line.isEmpty()) {
                continue;
            }
            Matcher article = ARTICLE.matcher(line);
            if (article.matches()) {
                d.heading(line);
                last = Math.max(last, Integer.parseInt(article.group(1)));
                continue;
            }
            Matcher clause = CLAUSE.matcher(line);
            if (hasArticles && clause.matches()) {
                d.clause(clause.group(1) + ".", clause.group(2), "template");
                continue;
            }
            Matcher old = OLD_NUMBERED.matcher(line);
            if (!hasArticles && old.matches()) {
                d.clause("6." + old.group(1) + ".", old.group(2), "template");
                continue;
            }
            d.text(line, "template");
        }
        return last;
    }

    private static boolean metered(String mode) {
        return mode == null || "BY_METER".equals(mode);
    }

    /** Điều khoản điện nước theo cách tính ĐÃ CHỤP của hợp đồng (không đọc cấu hình hiện tại của phòng/khu). */
    private static String utilityText(RentalContract c) {
        if (metered(c.getElectricMode()) && metered(c.getWaterMode())) {
            return meteredUtilityText(c);
        }
        String allocation = c.getRoom() != null && c.getRoom().getProperty() != null
                && "PER_ROOM".equals(c.getRoom().getProperty().getSharedAllocation())
                ? "theo số phòng" : "theo số người ở";
        String electric = switch (c.getElectricMode() == null ? "BY_METER" : c.getElectricMode()) {
            case "SHARED" -> "Tiền điện được chia theo công tơ tổng của khu trọ " + allocation
                    + "; tổng tiền điện Bên A thu không vượt số tiền ghi trên hóa đơn của đơn vị bán điện.";
            default -> "Tiền điện: " + price(c.getElectricUnitPrice(), "kWh") + ", tính theo chỉ số công tơ của phòng.";
        };
        String water = switch (c.getWaterMode() == null ? "BY_METER" : c.getWaterMode()) {
            case "FIXED_ROOM" -> "Tiền nước tính cố định " + price(c.getWaterFixedPrice(), "phòng/tháng")
                    + ", không theo chỉ số công tơ.";
            case "PER_PERSON" -> "Tiền nước tính cố định " + price(c.getWaterFixedPrice(), "người/tháng")
                    + ", không theo chỉ số công tơ.";
            case "SHARED" -> "Tiền nước được chia theo công tơ tổng của khu trọ " + allocation + ".";
            default -> "Tiền nước: " + price(c.getWaterUnitPrice(), "m³") + ", tính theo chỉ số công tơ của phòng.";
        };
        return electric + " " + water + " Đơn giá điện không vượt mức quy định của pháp luật.";
    }

    private static String meteredUtilityText(RentalContract c) {
        if (c.getElectricUnitPrice() == null && c.getWaterUnitPrice() == null) {
            return "Tiền điện, tiền nước tính theo chỉ số công tơ của phòng và bảng giá điện, nước của khu trọ tại "
                    + "thời điểm tính tiền. Giá điện không vượt mức quy định của pháp luật.";
        }
        return "Tiền điện: " + price(c.getElectricUnitPrice(), "kWh") + "; tiền nước: " + price(c.getWaterUnitPrice(), "m³")
                + ", tính theo chỉ số công tơ của phòng ghi vào cuối mỗi kỳ. Đơn giá điện không vượt mức quy định của "
                + "pháp luật; tổng tiền điện Bên A thu của các phòng không vượt số tiền ghi trên hóa đơn của đơn vị bán điện.";
    }

    private static String price(BigDecimal value, String unit) {
        return value == null ? BLANK : ContractText.money(value, 2) + " đồng/" + unit;
    }

    private static String moneyWithWords(BigDecimal value) {
        if (value == null) {
            return BLANK + " đồng";
        }
        long whole = value.setScale(0, java.math.RoundingMode.HALF_UP).longValue();
        return ContractText.money(value, 0) + " đồng (bằng chữ: " + VietnameseNumber.words(whole) + " đồng)";
    }

    private static String unit(String chargeType) {
        return switch (chargeType == null ? "" : chargeType) {
            case "FIXED_ROOM" -> "phòng/tháng";
            case "PER_PERSON" -> "người/tháng";
            case "PER_VEHICLE" -> "xe/tháng";
            default -> "đơn vị sử dụng";
        };
    }

    private static String meter(Integer value) {
        return value == null ? BLANK : String.valueOf(value);
    }

    private static String date(LocalDate d) {
        return d == null ? BLANK : ContractText.date(d);
    }

    private static String two(int n) {
        return n < 10 ? "0" + n : String.valueOf(n);
    }

    private static String or(String value) {
        return blank(value) ? BLANK : value.trim();
    }

    private static String nz(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
