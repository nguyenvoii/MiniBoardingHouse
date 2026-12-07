# Regression Lessons

Tài liệu này ghi lại các lỗi đã xảy ra hoặc đã được xác minh, kèm tình huống tái hiện và biện pháp phòng tránh. Không xem tài liệu này là bằng chứng rằng toàn bộ phần mềm không còn lỗi.

## RL-001 — Customer Creation: Step 2 Deadlock

- Mức độ: P1 — workflow tạo hồ sơ khách bị kẹt.
- Nguồn phát hiện: báo cáo hồi quy của người dùng trong đợt audit ngày 22/11/2026.
- Phạm vi: luồng tạo khách hàng nhiều bước, đặc biệt bước 2; cần kiểm tra cả màn Khách hàng và các workflow nhiều bước có cùng cơ chế chuyển bước.
- Tình huống tái hiện được yêu cầu: mở luồng thêm khách hàng, hoàn thành bước 1, chuyển sang bước 2, sau đó thao tác theo điều kiện làm bước 2 không thể tiếp tục hoặc quay lại đúng cách. Exact payload, API response và commit gây lỗi chưa được lưu trong repository hiện tại.
- Root cause: chưa được kết luận từ code hiện tại. Không được ghi nhận là đã xác định chỉ dựa trên tên hàm hoặc giả định về state.
- Vì sao review/test bỏ sót: chưa có bằng chứng lịch sử đủ chi tiết; giả thuyết cần kiểm tra là test tập trung vào API/unit hoặc happy path, chưa kiểm tra state sau back/refresh/API failure bằng giao diện thật.
- Phòng tránh bắt buộc: browser check cho bước 1→2, back, refresh, double-click, API failure và retry; test phải kiểm tra hành vi rendered của người dùng, không chỉ mock callback.
- Trạng thái: cần tái hiện và truy root cause trong Task 2–3 của kế hoạch audit.

## RL-002 — Tạo hợp đồng: `created_at` bị NULL sau dirty checking

- Mức độ: P1 — bước Lập hợp đồng trong Nhận khách thất bại trên DB thật.
- Tình huống tái hiện: từ màn Nhận khách, chọn khách/phòng hợp lệ và bấm Lập hợp đồng. App trả thông báo chung về dữ liệu trùng/ràng buộc.
- Bằng chứng: log Spring Boot ghi `Cannot insert the value NULL into column 'created_at', table ... rental_contracts`; DB thật có cột `created_at NOT NULL DEFAULT getdate()` và không có bản ghi null.
- Root cause: `ContractService.create()` tạo `RentalContract` với `createdAt == null`, lưu entity rồi cập nhật `pdfContractUrl`. Hibernate dirty checking phát sinh UPDATE với `created_at = NULL`; SQL Server từ chối. Database default chỉ giúp INSERT bỏ cột, không sửa được entity state khi UPDATE.
- Đã sửa local: gán `c.setCreatedAt(LocalDateTime.now())` trước `repo.save(c)` tại `ContractService`; thêm assertion regression trong `ContractServiceTest`.
- Bằng chứng sau sửa: focused test PASS; full Maven suite PASS 426 tests, 0 failures, 0 errors; app boot và HTTP 200 đã được kiểm tra. Chưa commit/push.
- Vì sao review/test bỏ sót: test cũ mock repository, không chạy Hibernate dirty checking và SQL Server default/NOT NULL; review không có integration test cho create-then-update trên schema thật.
- Phòng tránh: entity có cột bắt buộc phải được khởi tạo ở application layer khi service tạo entity; integration/browser smoke cần bao phủ create-then-update; không coi unit test mock là kiểm chứng DB boundary.

## RL-004 — Nuốt lỗi khi tải tiến độ nhận phòng

- Mức độ: P2 — người vận hành có thể hiểu nhầm trạng thái đã lưu.
- Tái hiện: mở `#/checkin?contract=<id>`; giả lập `GET /api/contracts/{id}/deposit` hoặc `GET /api/chi/checkin-inspections` trả 503. Bản cũ dùng `.catch(() => null/[])`, tiếp tục hiển thị checklist như thể dữ liệu chỉ đang thiếu.
- Root cause: `loadProgress()` dùng `Promise.all` với fallback im lặng, không phân biệt “chưa có dữ liệu” và “không tải được dữ liệu”.
- Khắc phục: dùng `Promise.allSettled()`, đặt `progressLoadFailed`, hiển thị cảnh báo rõ trong summary khi bất kỳ API tiến độ thất bại.
- Verification: browser route-interception test PASS; calls tới deposit/inspection bị giả lập 503 và UI hiển thị `Không thể kiểm tra tiến độ nhận phòng`.
- Phòng tránh: API failure test phải là một phần của workflow browser regression; không fallback lỗi mạng thành dữ liệu nghiệp vụ mặc định.


- Mức độ: P2 — hiệu năng/UX, tăng mạnh số request khi danh sách khách lớn.
- Tái hiện: đăng nhập chủ trọ, mở `#/tenants` với dữ liệu hiện có 114 khách; bản cũ gửi 114 request `GET /api/tenants/{id}/account` song song trước khi render danh sách. Browser audit bắt lỗi với `Tenant list made too many account requests: 114`.
- Root cause: `tenantsPage()` dùng `Promise.all(tenants.map(...))` để tải trạng thái account cho toàn bộ dòng, dù trạng thái chỉ cần khi mở drawer chi tiết.
- Khắc phục: bỏ preload account khỏi list; khi mở hồ sơ mới gọi đúng một API, có trạng thái đang tải và thông báo lỗi riêng.
- Verification: frontend build PASS; browser audit PASS trên 114 khách, search render được, 0 request account lúc mở list, không có console error/HTTP >= 400 trong run.
- Phòng tránh: không gọi endpoint chi tiết theo từng dòng trong list; browser test phải đếm request và kiểm tra rendered list với dữ liệu nhiều dòng.


- Finding chỉ được gọi là confirmed bug khi có tái hiện, log/data evidence hoặc test chứng minh.
- Risk/design issue/business decision phải ghi nhãn riêng, không trộn với confirmed bug.
- Sau mỗi nhóm audit phải tự-review: workflow nào chưa chạy thật, test nào chỉ kiểm tra mock, và pattern tương tự đã được tìm ở đâu.

## RL-005 — Dùng `FAILED` và `REVERSED` để biểu diễn giao dịch đang chờ hoặc đã hủy

- Mức độ: P1 — số liệu thu tiền và báo cáo sai ngữ nghĩa.
- Tái hiện: khách tạo thanh toán QR; giao dịch được lưu `FAILED` dù chưa có lỗi gì (ghi chú trong `docs/API_PHI.md` từng nói rõ "DB chỉ có SUCCESS/FAILED/REVERSED"). Hủy giao dịch chờ cũng đi qua `REVERSED`, lẫn với hoàn tiền thật.
- Root cause: CHECK constraint của DB chỉ có 3 giá trị nên code mượn `FAILED`/`REVERSED` cho trạng thái nghiệp vụ khác; mọi báo cáo và màn hình phải đoán nghĩa.
- Khắc phục: patch 21 thêm `PENDING` và `CANCELLED`, chuyển dữ liệu cũ, thêm chỉ mục duy nhất cho mã giao dịch; service và UI dùng `PaymentStatuses`.
- Verification: kịch bản `audit/e2e/payments-pending-flow.mjs`; patch chạy hai lần trên bản sao DB thật cho cùng số liệu; hai kịch bản cũ còn khẳng định `FAILED` đã được sửa thành `PENDING`.
- Phòng tránh: không mượn giá trị trạng thái cho nghĩa khác; khi enum không đủ thì sửa schema bằng patch có kiểm số liệu trước và sau.
- Còn mở: cách tính tổng thu thuần của báo cáo thanh toán (thành công trừ đảo) có thể trừ hai lần với khoản đảo thật; chưa có tái hiện nên chưa gọi là bug.

## RL-006 — `USE [MiniBoardingHouseDB]` trong patch ghi vào DB thật

- Mức độ: P1 — thay đổi schema ngoài ý muốn lên DB thật khi chỉ định thử trên DB tạm.
- Tái hiện: chạy `db/patch_all.sql` với `-d <DB tạm>`; file này có dòng `USE [MiniBoardingHouseDB]` nên lệnh vẫn thực thi trên DB thật. Patch 01-05 và 20 cũng chứa dòng `USE`, và `patch_all.sql` gọi chúng bằng `:r`.
- Root cause: tham số `-d` của `sqlcmd` bị câu lệnh `USE` bên trong script ghi đè.
- Khắc phục (quy trình): chạy từng patch qua một script bọc, loại dòng `USE`, từ chối chạy nếu còn tên DB thật ngoài chú thích; dùng DB tên `MBH_P123_*`. Các cột của patch 19 đã vô tình được thêm vào DB thật trong một lần chạy sai và được giữ lại vì chỉ thêm cột, việc xóa bị coi là rủi ro hơn.
- Phòng tránh: tìm dòng `USE [` trong patch trước khi chạy lên DB không phải đích; dùng DB tạm và so số liệu trước/sau; không dùng `patch_all.sql` để thử.
