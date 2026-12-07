package com.group7.minihouse.toan.service;

import com.group7.minihouse.toan.dto.InvoiceStatement;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.springframework.web.util.HtmlUtils;

final class InvoiceStatementHtml {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private InvoiceStatementHtml() {}

    static String render(InvoiceStatement statement) {
        NumberFormat number = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
        number.setMaximumFractionDigits(2);
        StringBuilder html = new StringBuilder("""
                <!DOCTYPE html>
                <html lang="vi">
                <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>Phiếu thu tiền phòng · """);
        html.append(escape(statement.invoiceCode())).append("""
                </title>
                <style>
                @page { size: A4 portrait; margin: 15mm; }
                body { color: #111; font: 9.5pt/1.3 Arial, "DejaVu Sans", sans-serif; max-width: 180mm; margin: 15mm auto; padding: 0 4mm; }
                h1 { text-align: center; font-size: 16pt; margin: 2mm 0 1mm; }
                p { margin: 0; overflow-wrap: anywhere; }
                .code { text-align: center; margin-bottom: 3mm; }
                .meta { display: grid; grid-template-columns: 1fr 1fr; gap: 1mm 5mm; margin-bottom: 3mm; }
                table { width: 100%; border-collapse: collapse; table-layout: fixed; }
                thead { display: table-header-group; }
                th, td { border: 1px solid #777; overflow-wrap: anywhere; padding: .7mm 1.2mm; text-align: left; vertical-align: top; }
                .num { text-align: right; font-variant-numeric: tabular-nums; }
                .wide { width: 35%; }
                .amount { width: 14%; }
                .narrow { width: 7%; }
                .period { width: 8%; }
                .reading { width: 8%; }
                .meter-room { display: block; font-size: 9pt; }
                .totals { margin: 2mm 0 0 auto; width: min(90mm, 100%); font-variant-numeric: tabular-nums; }
                .totals p { display: flex; justify-content: space-between; gap: 3mm; }
                .total { font-weight: bold; border-top: 1px solid #777; margin-top: 1mm; padding-top: 1mm; }
                .words, .bank, .note { margin-top: 2mm; }
                .note { font-size: 9pt; }
                .signatures { display: grid; grid-template-columns: 1fr 1fr; gap: 6mm; text-align: center; margin-top: 3mm; min-height: 30mm; }
                @media print {
                  body { margin: 0; padding: 0; }
                  tr, header, .totals, .signatures { break-inside: avoid; }
                }
                </style>
                </head>
                <body>
                <header>
                """);
        if (statement.landlord() != null) {
            var landlord = statement.landlord();
            html.append("<section aria-label=\"Bên cho thuê\"><strong>Bên cho thuê</strong>");
            info(html, "Tên", landlord.name());
            info(html, "Địa chỉ", landlord.address());
            info(html, "Số điện thoại", landlord.phone());
            html.append("</section>");
        }
        html.append("<h1>PHIẾU THU TIỀN PHÒNG</h1><p class=\"code\">Mã phiếu <strong>")
                .append(escape(statement.invoiceCode())).append("</strong></p><div class=\"meta\">");
        info(html, "Khu trọ", statement.propertyName());
        info(html, "Phòng", statement.roomCode());
        info(html, "Người thuê", statement.tenantName());
        info(html, "Số điện thoại người thuê", statement.tenantPhone());
        info(html, "Mã hợp đồng", statement.contractCode());
        info(html, "Ngày lập", formatDate(statement.issueDate()));
        info(html, "Kỳ tiền phòng", statement.rentPeriod());
        info(html, "Kỳ điện nước", statement.utilityPeriod());
        info(html, "Hạn thanh toán", formatDate(statement.dueDate()));
        info(html, "Trạng thái", status(statement.paymentStatus()));
        if (statement.hasSignedScan()) {
            html.append("<p>Đã có bản ký tay</p>");
        }
        html.append("""
                </div></header>
                <table aria-label="Bảng kê tiền phòng">
                <colgroup><col class="narrow"><col class="wide"><col class="period">
                <col class="reading" span="2"><col><col><col class="amount"></colgroup>
                <thead><tr><th scope="col">STT</th><th scope="col">Nội dung</th><th scope="col">Kỳ</th>
                <th scope="col" class="num">Chỉ số cũ</th><th scope="col" class="num">Chỉ số mới</th>
                <th scope="col" class="num">Sản lượng</th><th scope="col" class="num">Đơn giá</th>
                <th scope="col" class="num">Thành tiền</th></tr></thead><tbody>
                """);
        int index = 0;
        for (var line : statement.lines()) {
            html.append("<tr>");
            cell(html, ++index);
            html.append("<td>").append(escape(line.itemName()));
            if (line.meterRoomCode() != null) {
                html.append("<small class=\"meter-room\">Chốt chỉ số phòng ")
                        .append(escape(line.meterRoomCode())).append("</small>");
            }
            html.append("</td>");
            cell(html, line.period());
            numericCell(html, format(number, line.oldReading()));
            numericCell(html, format(number, line.newReading()));
            String quantity = format(number, line.quantity());
            numericCell(html, line.quantity() != null && line.unit() != null ? quantity + " " + line.unit() : quantity);
            numericCell(html, format(number, line.unitPrice()));
            numericCell(html, format(number, line.subtotal()));
            html.append("</tr>");
        }
        html.append("</tbody></table><section class=\"totals\" aria-label=\"Số tiền thanh toán\">");
        total(html, number, "Tạm tính", statement.subtotal(), false);
        total(html, number, "Giảm trừ", statement.discountAmount(), false);
        total(html, number, "Tổng cộng", statement.totalAmount(), true);
        total(html, number, "Đã thanh toán", statement.paidAmount(), false);
        total(html, number, "Còn phải trả", statement.remainingAmount(), true);
        html.append("</section><p class=\"words\"><strong>Bằng chữ:</strong> ")
                .append(escape(statement.totalInWords())).append("</p>");
        if (statement.receivingAccount() != null) {
            var account = statement.receivingAccount();
            html.append("<p class=\"bank\"><strong>Tài khoản nhận tiền:</strong> ").append(escape(account.bankName()))
                    .append(" · ").append(escape(account.accountNumber()))
                    .append(" · ").append(escape(account.accountHolder())).append("</p>");
        }
        html.append("""
                <p class="note">Phiếu thu/bảng kê, không phải hóa đơn điện tử</p>
                <div class="signatures">
                  <p><strong>Người thuê</strong><br>(ký, ghi rõ họ tên)</p>
                  <p><strong>Bên cho thuê</strong><br>(ký, ghi rõ họ tên)</p>
                </div>
                </body></html>
                """);
        return html.toString();
    }

    private static void info(StringBuilder html, String label, String value) {
        if (value != null && !value.isBlank()) {
            html.append("<p><strong>").append(escape(label)).append(":</strong> ").append(escape(value)).append("</p>");
        }
    }

    private static void cell(StringBuilder html, Object value) {
        html.append("<td>").append(escape(value)).append("</td>");
    }

    private static void numericCell(StringBuilder html, String value) {
        html.append("<td class=\"num\">").append(escape(value)).append("</td>");
    }

    private static void total(StringBuilder html, NumberFormat number, String label, BigDecimal value, boolean strong) {
        html.append(strong ? "<p class=\"total\">" : "<p>").append("<span>").append(escape(label))
                .append("</span><span>").append(escape(format(number, value))).append(" ₫</span></p>");
    }

    private static String status(String code) {
        return switch (code) {
            case "UNPAID" -> "Chưa thanh toán";
            case "PARTIALLY_PAID" -> "Đã thanh toán một phần";
            case "PAID" -> "Đã thanh toán";
            case "OVERDUE" -> "Quá hạn";
            case "CANCELLED" -> "Đã hủy";
            default -> code;
        };
    }

    private static String formatDate(LocalDate date) {
        return date == null ? null : date.format(DATE);
    }

    private static String format(NumberFormat number, Number value) {
        return value == null ? "" : number.format(value);
    }

    private static String escape(Object value) {
        return value == null ? "" : HtmlUtils.htmlEscape(value.toString(), StandardCharsets.UTF_8.name());
    }
}
