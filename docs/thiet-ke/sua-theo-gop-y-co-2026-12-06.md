SỬA THEO GÓP Ý CỦA CÔ (2026-12-06)

Nguồn: file "Untitled document (2) (1).docx" (9 góp ý, 5 ảnh). Giao diện người dùng (người thuê) cô bảo ổn nên không đổi.
Mỗi mục: vấn đề, cách đã sửa, phần mở rộng (lỗi cùng loại đã tìm và sửa thêm).

1. LUỒNG NHẬN KHÁCH CHƯA RÕ
Sửa: màn Nhận khách (checkin.ts) mỗi bước có mô tả ngắn "để làm gì / cần gì / xong thì có gì", ghi rõ bước bắt buộc, cột hồ sơ bên phải báo việc tiếp theo, có nút quay lại, mở lại hồ sơ dở từ danh sách, cuối luồng có màn "Đã nhận phòng xong". Backend chặn bàn giao cho hợp đồng đã kết thúc và chặn biên bản trùng.
Mở rộng: ca tiền giữ chỗ đã chuyển thành cọc, tài khoản bị khóa, lỗi tải tiến độ.

2. TẠO YÊU CẦU SỬA CHỮA KHÓ DÙNG, CẦN NIÊM YẾT GIÁ
Sửa: bỏ ô chọn phòng liệt kê hàng chục phòng, thay bằng ô tìm theo mã phòng hoặc tên người thuê. Chọn hạng mục bằng thẻ có biểu tượng và giá. Ảnh và mức khẩn cấp gập vào "Thêm chi tiết". Người thuê tự điền sẵn phòng. Thêm bảng giá sửa chữa (bảng repair_prices, patch_20): chủ trọ thêm/sửa/ẩn ở Cài đặt > Bảng giá sửa chữa, yêu cầu lưu giá tại thời điểm tạo và hiện chi phí dự kiến.
Mở rộng: ô chọn phòng có tìm kiếm cũng dùng ở đặt phòng, phụ thu, thiết bị, hợp đồng, nhận khách, chỉ số điện nước (ui/roomPicker.ts).

3. TẠO PHÒNG MỚI KHÔNG CÓ NỘI THẤT
Sửa: form Thêm phòng có mục "Thêm nhanh nội thất", mặc định tích áp dụng bộ chuẩn. Backend lưu phòng và nội thất trong một giao dịch.

4. CHỈ SỐ ĐIỆN NƯỚC LÚC NHẬN MẶC ĐỊNH LÀ SỐ CUỐI KỲ TRƯỚC
Sửa: API lấy chỉ số cuối gần nhất của phòng (RoomMeterReferenceService: lần ghi chỉ số, lần trả/nhận phòng, lịch sử thay công tơ). Màn bàn giao hiện "Số cuối kỳ trước: X (ngày ...)", cho sửa tay và cảnh báo khi nhập thấp hơn; backend kiểm tra lại.
Mở rộng: ô chốt số khi chuyển phòng và trả phòng dùng cùng cách (ui/closingMeters.ts); ghi chỉ số định kỳ (MeterReadingService) cũng xét lịch sử thay công tơ.

5. SAU TRẢ PHÒNG / CHẤM DỨT HỢP ĐỒNG PHÒNG PHẢI LÀ TRỐNG
Sửa: ContractEndService (điểm kết thúc hợp đồng duy nhất) và đổi phòng đưa phòng về VACANT thay vì CLEANING. "Chờ dọn dẹp" vẫn còn như lựa chọn thủ công của nhân viên.
Mở rộng: sửa chữ trên giao diện, test, dữ liệu mẫu, tài liệu còn nói "chờ dọn sau trả phòng".

6 + 7. THẺ PHÒNG CHƯA HIỆN SỐ NGƯỜI TỐI ĐA VÀ LOẠI PHÒNG
Sửa: thẻ phòng hiện "tối đa N người" và loại phòng (đơn, đôi, studio hoặc "Chưa phân loại"); thêm bộ lọc theo số người và theo loại; drawer cho gán loại nhanh; form Thêm phòng yêu cầu chọn loại.

8. CÔNG NỢ CHƯA XEM ĐƯỢC CHI TIẾT
Sửa: drawer Công nợ có bảng kê theo từng hóa đơn (tiền phòng, điện, nước, dịch vụ, phụ thu, phạt, đã trả, còn nợ), tổng khớp "Tổng nợ" (DebtService tính lại từ chính các hóa đơn, có test).
Mở rộng: màn Hóa đơn của người thuê dùng cùng bảng kê; Tổng quan và Trả phòng có nút "Xem chi tiết" mở bảng kê.

9. THUÊ TRỌ CẦN ĐĂNG KÝ TẠM TRÚ
Hiện trạng trước đó: chỉ có cho người ở cùng. Sửa: thêm cho cả người đứng tên hợp đồng (lưu theo hợp đồng, patch_19), ba tình trạng Chưa khai / Đã khai / Không cần. Màn Nhận khách có mục "Khai báo tạm trú" (không chặn hoàn tất, chỉ nhắc, hạn 30 ngày theo Luật Cư trú 2020). Tổng quan, Khách hàng, Hợp đồng và bản /me hiện nhãn nhắc (vàng còn <= 7 ngày, đỏ quá hạn).

DỮ LIỆU VÔ LÝ TRONG ẢNH (phòng "-100 m²", "-100 đ", "10 đ")
Sửa: chặn khi tạo và sửa phòng (diện tích 0,01-999,99, sức chứa >= 1, cọc >= 0, giá thuê bằng 0 hoặc từ 100.000 đ/tháng). Mở rộng: quy tắc tương tự cho loại phòng, tổng số tầng, đơn giá dịch vụ, chỉ số âm, thanh toán, thiết bị; ô nhập số ở giao diện có min/step.

VIỆC PHẢI CHẠY KHI DÙNG DB THẬT
Chạy patch_19_temp_residence.sql và patch_20_repair_prices.sql, hoặc db/patch_all.sql từ thư mục db ở chế độ SQLCMD (chạy lại an toàn). Nên sao lưu DB trước.

KIỂM CHỨNG (2026-12-06)
mvn test: 592 test chạy, 0 lỗi. npm run build (tsc + vite): qua. CHƯA chạy thử trên trình duyệt và SQL Server thật.

CHƯA LÀM / CHỜ XEM LẠI
Báo cáo quyết toán trả phòng xuất Excel/PDF vẫn chỉ có số công nợ tổng hợp, chưa kèm bảng kê. Lượt quét lỗi cùng loại dừng giữa chừng vì công cụ Codex hết hạn mức, có thể còn sót chỗ cùng loại. Ngưỡng giá thuê tối thiểu 100.000 đ là lựa chọn của worker, Phi xem có hợp lý không.
