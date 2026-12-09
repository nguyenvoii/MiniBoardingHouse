-- Mẫu hợp đồng theo 9 Điều: thêm mẫu "Hợp đồng thuê phòng trọ (mẫu 9 Điều)" (Điều 6 và 7: quyền, nghĩa vụ hai bên)
-- và đặt làm mẫu mặc định cho hợp đồng mới. Các mẫu cũ giữ nguyên, hợp đồng đã lập không đổi; chủ trọ vẫn chọn lại
-- mẫu cũ được ở nút "Mẫu hợp đồng". Chạy lại an toàn (đã có mẫu này thì không làm gì).
-- Câu chữ là bản tham khảo cho đồ án, nên nhờ người am hiểu pháp lý xem lại trước khi dùng thật.
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET QUOTED_IDENTIFIER ON;
SET NUMERIC_ROUNDABORT OFF;
GO

BEGIN TRY
    BEGIN TRANSACTION;

    -- Database trống (chưa có mẫu nào) thì bỏ qua: bộ dữ liệu nền/mẫu tự nạp mẫu của nó.
    IF EXISTS (SELECT 1 FROM dbo.contract_templates)
        AND NOT EXISTS (SELECT 1 FROM dbo.contract_templates WHERE template_name = N'Hợp đồng thuê phòng trọ (mẫu 9 Điều)')
    BEGIN
        UPDATE dbo.contract_templates SET is_default = 0 WHERE is_default = 1;

        INSERT INTO dbo.contract_templates (template_name, terms_content, is_default)
        VALUES (N'Hợp đồng thuê phòng trọ (mẫu 9 Điều)',
            N'Điều 6. Quyền và nghĩa vụ của Bên A' + NCHAR(13) + NCHAR(10)
            + N'6.1. Bên A có quyền: yêu cầu Bên B thanh toán đầy đủ, đúng hạn tiền thuê và các khoản phí đã thỏa thuận; yêu cầu Bên B giữ gìn tài sản và bồi thường thiệt hại do lỗi của Bên B; kiểm tra tình trạng phòng định kỳ mỗi tháng một lần, báo trước cho Bên B ít nhất 24 giờ (trừ trường hợp khẩn cấp); đơn phương chấm dứt hợp đồng khi Bên B vi phạm nghiêm trọng nghĩa vụ đã được nhắc nhở bằng văn bản mà không khắc phục.' + NCHAR(13) + NCHAR(10)
            + N'6.2. Bên A có nghĩa vụ: giao phòng đúng thời hạn và đúng hiện trạng đã thỏa thuận; bảo đảm Bên B sử dụng phòng ổn định trong thời hạn thuê; sửa chữa kịp thời các hư hỏng không do lỗi của Bên B; phối hợp, hỗ trợ Bên B thực hiện thủ tục đăng ký tạm trú và thực hiện thông báo lưu trú theo quy định.' + NCHAR(13) + NCHAR(10)
            + N'6.3. Chi phí sửa chữa: hư hỏng do hao mòn tự nhiên hoặc thiết bị cũ thì Bên A chịu; hư hỏng do Bên B gây ra thì Bên B chịu. Khoản Bên B chịu được Bên A xác nhận rồi cộng vào hóa đơn tháng.' + NCHAR(13) + NCHAR(10)
            + N'Điều 7. Quyền và nghĩa vụ của Bên B' + NCHAR(13) + NCHAR(10)
            + N'7.1. Bên B có quyền: nhận bàn giao phòng và tài sản đúng thỏa thuận; sử dụng phòng làm nơi ở ổn định trong thời hạn thuê; yêu cầu Bên A sửa chữa kịp thời các hư hỏng không do lỗi của mình; không phải bồi thường phần hao mòn do sử dụng bình thường.' + NCHAR(13) + NCHAR(10)
            + N'7.2. Bên B có nghĩa vụ: thanh toán đầy đủ, đúng hạn tiền thuê và các khoản phí; giữ gìn tài sản và vệ sinh phòng; không tự ý sửa chữa, cải tạo hoặc lắp thêm thiết bị ảnh hưởng đến kết cấu phòng khi chưa được Bên A đồng ý; chấp hành nội quy, quy định về an ninh trật tự, phòng cháy chữa cháy và cư trú; không dùng phòng vào việc trái pháp luật hoặc chứa chất cấm, chất cháy nổ; bồi thường thiệt hại do sử dụng sai cách; trả phòng đúng hạn, đúng hiện trạng khi hợp đồng chấm dứt.' + NCHAR(13) + NCHAR(10)
            + N'7.3. Khi muốn trả phòng trước thời hạn hoặc không tiếp tục thuê, Bên B báo trước cho Bên A ít nhất 30 ngày.',
            1);
    END;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
