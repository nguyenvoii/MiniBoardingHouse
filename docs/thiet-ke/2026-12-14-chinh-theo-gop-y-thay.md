# Chỉnh MiniBoardingHouse theo góp ý của thầy (buổi 12/12)

Trạng thái: Phi đã duyệt 2026-12-14. Làm trên nhánh `feat/gop-y-thay-1212` (worktree `mbh-thay`), không push main, không deploy.

## 1. Vì sao làm

Thầy nhận xét: nỗi đau và đối tượng chưa rõ, nhập lưu trú quá lằng nhằng, không tra nhanh được ai đang ở và xe của ai, và không xử lý trọ thu nước giá cứng. Nhu cầu chủ trọ rất cơ bản, không cần "đao to búa lớn".

Persona (giả định, chưa phỏng vấn ai, không bịa số liệu khảo sát): chủ trọ 8-20 phòng, một khu, thuê dài hạn, tự quản hoặc có một người giúp, đang dùng sổ, Zalo, Excel, thu tiền mặt và chuyển khoản.

## 2. Mục tiêu, ngoài phạm vi, điều không được xảy ra

Mục tiêu: (a) tra cứu người đang ở, xe, tìm toàn cục; (b) nước tính được theo công tơ, cố định phòng, cố định người, công tơ tổng; (c) nhập nhanh người vào ở; (d) menu gọn; (e) dữ liệu mẫu 12 phòng; (f) kiểm thử hồi quy; (g) cập nhật báo cáo và slide.

Ngoài phạm vi: điện giá cứng (pháp lý, Thông tư 60/2025/TT-BCT Điều 12 khoản 5 chưa đối chiếu văn bản gốc), lịch sử "ai ở ngày X", xe vãng lai, tích hợp cổng công an, phân quyền nhân viên theo khu, đổi phương thức tính của hợp đồng đang hiệu lực, xóa tính năng nâng cao.

Không được xảy ra: đổi số tiền phải thu của hợp đồng cũ, bỏ âm thầm dịch vụ đang có, tính trùng nước, người đã ở mà không ai thấy, cho thuê trùng phòng, gộp hay chọn hồ sơ khách hộ chủ trọ, ghi đè điều khoản hợp đồng thay chủ trọ.

## 3. Dữ liệu (patch 34, chạy lại an toàn, có script hoàn tác)

- `rental_contracts`: `moved_in_on` DATE NULL (ngày vào ở thực tế); `electric_mode`, `water_mode` NOT NULL mặc định `BY_METER`; `water_fixed_price` NULL.
- `properties`: `electric_mode`, `water_mode` (mặc định `BY_METER`), `water_fixed_price` NULL, `shared_allocation` (`PER_RESIDENT` | `PER_ROOM`, mặc định `PER_RESIDENT`).
- `rooms`: `electric_mode`, `water_mode`, `water_fixed_price` đều NULL = theo khu.
- `tenant_vehicles`: `plate_normalized` (chữ hoa, bỏ ký tự không phải chữ/số, duy nhất), `resident_id` NULL. `tenant_id` vẫn là người đứng tên hợp đồng nên phí gửi xe (đếm theo `tenant_id`) không đổi.
- Giá trị: điện `BY_METER` | `SHARED`; nước `BY_METER` | `FIXED_ROOM` | `PER_PERSON` | `SHARED`.
- Hợp đồng cũ nhận `BY_METER`, tiền tính y như trước.

## 4. Giải quyết 7 điểm Phi nêu thêm

1. **Đang ở nhưng hợp đồng chưa xong.** Hợp đồng nháp đã chiếm phòng (`OCCUPYING_ALL` có `DRAFT`, `countLiveByRoom`, chỉ mục một hợp đồng sống mỗi phòng của patch 23) nên không cho thuê trùng. Ngày bắt đầu tính tiền chính là `start_date` của hợp đồng; nhập nhanh đặt nó bằng ngày vào ở. Nếu chủ trọ sửa `start_date` muộn hơn ngày vào ở thì hệ thống hiện rõ "N ngày đã ở không tính tiền (khoảng X đ)", bắt xác nhận và ghi nhật ký. Không tự bỏ khoảng đó.
2. **Hai ngày khác nghĩa.** `moved_in_on` = ngày khách thực tế vào ở. `handover_date` giữ nguyên nghĩa hiện tại: ngày lập biên bản bàn giao (do `CheckinInspectionService` đặt, tính tiền dùng để chọn mốc chỉ số). Hai ngày có thể khác nhau (ở 5/12, lập biên bản 9/12).
3. **SĐT và CCCD trỏ hai hồ sơ.** Trả 409 kèm tên, SĐT, CCCD che và phòng hiện tại của cả hai hồ sơ, không tạo gì, không gộp. Nếu chỉ khớp một hồ sơ mà họ tên khác thì hiện tên cũ và yêu cầu chủ trọ xác nhận dùng lại hồ sơ đó. Giữ `UNIQUE` SĐT vì tài khoản người thuê nối hồ sơ bằng SĐT.
4. **Hợp đồng cũ có dịch vụ nước cố định.** Dữ liệu mẫu không có, nhưng DB thật có thể có dịch vụ đặt tên "Nước"/"Điện" (hiện tên này rơi vào cột tiền nước/điện). Patch chỉ liệt kê, không sửa, không tắt. Hợp đồng cũ giữ `BY_METER` nên số tiền y như cũ (kể cả nếu trước đó đã tính cả hai). Màn Cài đặt hiện cảnh báo cho dịch vụ trùng tên và chặn đặt mới tên trùng. Tên chỉ còn là nhãn cột báo cáo; phương thức tính do `water_mode`/`electric_mode` quyết định.
5. **Công tơ tổng.** Thêm hai loại chi phí vận hành "Điện công tơ tổng" và "Nước công tơ tổng", chỉ phân bổ cho các phòng có phương thức `SHARED` của loại đó. "Điện nước chung" cũ vẫn chia cho mọi phòng như hiện nay. Mẫu số: số người ở (`PER_RESIDENT`, tính tại thời điểm tính kỳ, tối thiểu 1 mỗi phòng) hoặc số phòng (`PER_ROOM`), chỉ của phòng có hợp đồng sống trong tháng, tính theo hợp đồng cuối của phòng. Giữ cách làm tròn tích lũy hiện có để tổng chia ra đúng bằng tổng chi phí. Nếu không phòng nào đủ điều kiện (mẫu số 0) thì không chia và báo rõ "chi phí chung chưa phân bổ cho phòng nào", không bỏ âm thầm. Người ở đổi giữa kỳ thì kỳ nháp lấy số người tại lúc tính; kỳ đã duyệt thì đóng băng trong hóa đơn.
6. **Quyền truy cập.** Hệ thống chưa có phân quyền nhân viên theo khu (người dùng không gắn với khu), nên API mới theo vai trò như phần còn lại và bắt buộc có/kiểm tra `propertyId`. Tra cứu người ở và xe: chủ trọ, quản lý. Xem CCCD đầy đủ và xuất danh sách: chỉ chủ trọ, quản lý, có ghi nhật ký. Thu ngân, người ghi công tơ, người thuê không xem được CCCD và không xuất được. Test chứng minh từng vai trò. Phân quyền theo khu là giới hạn đã biết.
7. **Nhập nhanh an toàn.** Một giao dịch duy nhất (khách, hợp đồng nháp, người ở cùng, xe, ngày vào ở); lỗi giữa chừng thì hoàn tác hết. Khóa dòng phòng (`PESSIMISTIC_WRITE`) như `ContractService.create`. Bấm lưu nhiều lần: nếu phòng đã có hợp đồng nháp của đúng khách đó vừa tạo thì trả lại hợp đồng đó, không tạo thêm. Khách khác thì 409. Khách tìm theo CCCD/SĐT, không tạo bản sao.

## 5. Từng phần

**a. Tra cứu.** Màn "Người ở và xe" (hai tab) và API gộp: người đứng tên (hợp đồng sống hoặc đã có `moved_in_on`), người ở cùng đang ở, khách ngắn ngày còn hạn (gắn nhãn riêng). Cột: tên, phòng, vai trò, ngày vào, SĐT, CCCD che, tạm trú, xe. Tìm theo tên, SĐT, CCCD, phòng. Tra xe: biển số đầy đủ hoặc từ 3 ký tự, đã chuẩn hóa, ra chủ xe, loại xe, phòng; không có thì "chưa tìm thấy trong hệ thống". Xuất Excel/in dùng `TableExporter`. Ô tìm trên cùng gợi ý theo nhóm Người, Xe, Phòng, Hóa đơn. Người ở cùng đăng ký xe được. Migration biển số: chuẩn hóa, liệt kê cặp trùng, nếu có thì dừng và báo, không tự gộp.

**b. Điện nước.** Cấu hình ở Cài đặt (khu) và chi tiết phòng (ghi đè). Hợp đồng chụp phương thức và đơn giá lúc lập, như đơn giá điện nước hiện nay; đổi cấu hình khu/phòng về sau không đổi hợp đồng đang hiệu lực hay hóa đơn cũ. Dòng nước sinh theo phương thức của hợp đồng (`FIXED_ROOM`: 1 x giá; `PER_PERSON`: số người x giá, chia theo ngày khi phòng đổi khách giữa tháng như các dịch vụ hiện có), nên không thể trùng với tiền nước theo chỉ số. Thiếu chỉ số của phòng `BY_METER` hiện "chưa có chỉ số", không phải 0 đ; bước chặn duyệt kỳ giữ nguyên. Phòng không dùng công tơ nào không bị đòi chỉ số, không có cảnh báo thiếu chỉ số, ô nước ẩn trên màn chỉ số. Tờ hợp đồng in điều khoản điện nước theo phương thức đã chốt (`ContractDocumentBuilder`). Đối chiếu hóa đơn điện lực giữ nguyên, cộng cả phần điện phân bổ.

**c. Nhập nhanh.** Màn một trang: phòng, họ tên, SĐT, CCCD (bắt buộc), ngày vào ở, thời hạn hợp đồng (đề xuất 12 tháng, luôn hiện ngày kết thúc và sửa được), thêm người ở cùng và xe. Hợp đồng nháp điền sẵn từ giá phòng, công thức cọc, kỳ thanh toán, cấu hình điện nước và mẫu mặc định; không tự kích hoạt; chủ trọ thấy và sửa được mọi điều khoản trước khi ký. Người đứng tên hiện ngay trong danh sách ở với nhãn "Đang ở, chưa tính tiền" cho đến khi nhận phòng xong (có cọc hoặc biên bản bàn giao). Nhãn cũng hiện ở Tổng quan và chi tiết phòng; trang tính tiền đã có cảnh báo "chưa nhận phòng". Chi tiết phòng có danh sách việc còn thiếu (ký, cọc, biên bản, tài khoản), mỗi mục mở đúng bước của luồng nhận phòng đầy đủ hiện tại (giữ nguyên). Chọn loại "Khách ở tạm" thì mở form `short_stay_guests` hiện có (bảng không đổi).

**d. Menu.** Tổng quan, Phòng trọ, Người ở và xe, Điện nước và dịch vụ, Hóa đơn và thu tiền, Cài đặt. Báo cáo, chi phí, sửa chữa, mẫu hợp đồng, nhật ký... gom vào nhóm "Nâng cao". Giữ nguyên URL.

**e. Dữ liệu mẫu 12 phòng** (mở rộng `db/tools/gen_sample_data.py`, không dùng dữ liệu thật): đủ 4 kiểu tính nước, người ở cùng, xe của người ở cùng, một người đang ở chưa tính tiền, công nợ, lịch sử.

**f. Kiểm thử.** Test đơn vị cho tính tiền (không trùng, hợp đồng cũ không đổi, mẫu số 0, thiếu chỉ số), test quyền theo vai trò, test nhập nhanh (hoàn tác, bấm hai lần, xung đột hồ sơ), giữ toàn bộ test hiện có xanh (569 ở lần ghi gần nhất). Patch SQL chạy trên DB tạm dựng từ `group-7.sql` và dữ liệu mẫu. App thật chạy cổng 18080 trở lên bằng DB tạm rồi xóa, Playwright cho các luồng chính.

**g. Tài liệu.** Persona giả định, bảng nỗi đau → chức năng, báo cáo và slide.

## 6. Cách triển khai

Mỗi phần a-e là một đợt: viết test trước cho logic nghiệp vụ, code, chạy `mvn test` và `npm run build`, commit nhỏ trên nhánh (tiếng Việt có dấu). Không push, không merge, không deploy. Phần giao với code của Chi (`tenants`, `rooms`) và Toàn (đơn giá) ghi rõ để Phi báo nhóm trước khi merge.

## 7. Quyết định tự chọn (kỹ thuật thông thường)

Tên cột và giá trị enum như mục 3. Hai loại chi phí công tơ tổng mới thay vì dùng lại "Điện nước chung" để tránh đổi nghĩa khoản đang có. Tìm xe từ 3 ký tự. Phòng đổi khách giữa kỳ giữ quy tắc hiện tại (điện nước tính cho hợp đồng cuối).
