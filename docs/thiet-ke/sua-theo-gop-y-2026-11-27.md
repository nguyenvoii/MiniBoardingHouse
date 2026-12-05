# Sửa theo góp ý 2026-11-27

Nguồn: 5 lỗi ghi nhận khi dùng thử. Phi đã chốt hướng làm.

## 1. Ô chọn khách (hợp đồng, đổi người đứng tên, số dư trả trước, nhận khách, trang Khách hàng)

Trước: mọi ô tải toàn bộ khách rồi lọc ở trình duyệt. Khách nhiều thì chậm và danh sách dài.

Sau: `GET /api/chi/tenants?keyword=&limit=&available=&renting=` lọc ở DB, tối đa 50 dòng.
Từ khóa khớp tên, SĐT, CCCD hoặc mã phòng đang thuê. Giao diện dùng `remotePicker` (kit.ts) và `tenantPicker`: gõ xong 250ms mới hỏi, mỗi lần 15 gợi ý.
`loadLive()` không còn tải khách. Trang Khách hàng tải 50 khách đầu và lọc/tìm ở server.
Đổi người đứng tên chỉ gợi ý khách chưa có hợp đồng (`available=true`).

## 2. Người ở cùng và đăng ký tạm trú

Hợp đồng có một người đứng tên và có thể khai thêm người ở cùng. Hồ sơ người ở cùng lưu ngày vào ở, ngày sinh và địa chỉ thường trú. Chủ trọ và quản lý cập nhật ảnh căn cước hai mặt qua `POST /api/residents/{id}/id-card` (patch 18). Chọn mặt nào thì thay mặt đó, ảnh cũ của mặt đã thay được xóa khỏi ổ đĩa.

Cả hai vai trò có ba tình trạng: Chưa khai, Đã khai (ngày đăng ký và ghi chú tùy chọn về nơi tiếp nhận hoặc mã hồ sơ), Không cần khai (có thể ghi lý do, ví dụ đã thường trú tại địa chỉ trọ hoặc ở dưới 30 ngày). Chủ trọ và quản lý cập nhật và hệ thống ghi nhật ký. Dữ liệu của người đứng tên lưu trên hợp đồng để mỗi phòng thuê có tình trạng riêng.

Bước 4 Nhận khách cho phép cập nhật từng người và hiện số người chưa khai trong hồ sơ bên phải. Hoàn tất nhận phòng vẫn được khi còn việc tạm trú. Màn hoàn tất liệt kê từng người còn phải khai cùng hạn. Tổng quan đếm người sắp đến hạn hoặc đã quá hạn thuộc cả hai vai trò. Khách hàng, Hợp đồng và danh sách người ở cùng dùng nhãn chung. Người thuê đăng nhập chỉ thấy nhắc của chính mình.

Stayly dùng ngày vào ở cộng 30 ngày làm hạn nhắc nội bộ. Điều 27 Luật Cư trú 2020 quy định nghĩa vụ đăng ký khi sinh sống từ 30 ngày trở lên tại chỗ ở hợp pháp ngoài địa bàn cấp xã nơi đã đăng ký thường trú. Thông tin trong Stayly phục vụ quản lý và không thay thế giấy tờ pháp lý. [Luật số 68/2020/QH14](https://vanban.chinhphu.vn/default.aspx?docid=202609&pageid=27160)

DB cũ chạy `db/patch_19_temp_residence.sql` sau patch 17 hoặc chạy `db/patch_all.sql`. Ngày đăng ký đã lưu của người ở cùng được giữ lại.

## 3. Tình trạng phòng lúc bàn giao

Bước 3 Nhận khách: mỗi món đồ của phòng (`room_furnishings`) một ô tick kèm ghi chú. Món không tick thì bắt buộc ghi chú thiếu/hỏng.
Kết quả lưu vào `furnishings_condition` dạng từng dòng "✔ Giường (x2)" / "✖ Tủ: cánh trái hỏng bản lề", nên màn Trả phòng đọc lại được, không đổi DB.
Phòng chưa khai báo đồ đạc thì vẫn ghi tay như cũ.

## 4. QR đăng nhập cho khách vừa được cấp tài khoản

`POST /api/tenants/{id}/account/login-link` (chủ trọ/quản lý) trả mã; `POST /api/auth/qr-login` (công khai) đổi mã lấy phiên đăng nhập.
Mã hết hạn sau 24 giờ, chỉ dùng được khi tài khoản còn mật khẩu tạm; khách đổi mật khẩu hoặc được cấp lại mật khẩu tạm là mã chết.
Mã không dùng trực tiếp làm token phiên được (JwtService.parse từ chối). Link dạng `/?qr=<mã>`, trang đăng nhập đổi mã rồi xóa khỏi thanh địa chỉ.
Hộp thoại cấp tài khoản vẽ mã QR của link (thư viện qrcode-generator, ui/qr.ts) kèm nút chép link.

## 5. Đóng đăng ký chủ trọ và yêu cầu thuê của khách vãng lai

Xem commit 3f20b47.
