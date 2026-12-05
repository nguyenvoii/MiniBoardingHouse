# Confirmed Business Rules

Chỉ ghi các quy tắc có bằng chứng từ code, SQL, tài liệu nghiệp vụ hoặc hành vi đã kiểm chứng. Mục `Cần xác nhận` không được tự ý triển khai thành nghiệp vụ mới.

## Nhận khách thuê phòng

- Chủ trọ hoặc quản lý chọn khách, lập hợp đồng, bàn giao phòng rồi thu đủ cọc nếu hợp đồng có cọc. Khách tự ký trên màn hình, có thể ký và nhận tài khoản sau. Nguồn: `frontend/src/pages/checkin.ts`, `docs/KICH_BAN_KHACH_A.md`.
- Bước chọn khách chỉ hiển thị khách chưa có phòng đang thuê. Nguồn: `tenantPicker({ available: true })` trong `frontend/src/pages/checkin.ts`.
- Chỉ phòng có trạng thái `VACANT` được chọn để lập hợp đồng; service cũng kiểm tra trạng thái và hợp đồng còn hiệu lực. Nguồn: `ContractService.create()`.
- Hợp đồng phải có ngày kết thúc sau ngày bắt đầu; giá, cọc, chu kỳ và ngày đến hạn được kiểm tra ở service. Nguồn: `ContractService.create()` và `checkPricing()`.
- Phòng chuyển sang `RENTED` khi lập hợp đồng. Biên bản bàn giao yêu cầu ghi tình trạng phòng và đồ đạc. Khi biên bản gắn hợp đồng, hợp đồng phải còn ghi nhận khách đang ở và khớp phòng, khách. Mỗi cặp hợp đồng và phòng có tối đa một biên bản. Khi trả phòng, dùng biên bản của phòng đang trả. Xác nhận của khách mặc định bỏ trống. Nguồn: `ContractService.create()`, `CheckinInspectionService`, `CheckoutService`.
- Số điện và nước lúc nhận mặc định theo mốc gần nhất của từng công tơ, xét lần ghi chỉ số, biên bản trả phòng đã hoàn tất, lần nhận phòng trước và lần thay công tơ. Ngày thay chỉ lưu ngày nên ưu tiên số lúc lắp nếu trùng ngày ghi. Nếu chưa có lịch sử thì lấy số khởi đầu đã khai báo hoặc 0. Có thể sửa theo công tơ thực tế. Backend chặn số thấp hơn mốc có lịch sử và dùng số lúc lắp khi đã ghi nhận thay công tơ. Nguồn: `RoomMeterReferenceService`, `CheckinInspectionService`.
- Cọc có thể thu nhiều lần; chưa thu đủ thì không thể hoàn tất nhận phòng. Nếu cọc bằng 0 thì không cần thu. Nguồn: `frontend/src/pages/checkin.ts`, `docs/KICH_BAN_KHACH_A.md`.
- Tài khoản người thuê đăng nhập bằng số điện thoại và mật khẩu tạm chỉ hiện một lần khi cấp/cấp lại. Nguồn: tenant account service/UI và `docs/KICH_BAN_KHACH_A.md`.
- Từ lúc lập hợp đồng, có thể mở lại hồ sơ ở màn Nhận khách theo phòng, tên khách hoặc mã hợp đồng. Màn nhận khách đọc biên bản, cọc, chữ ký và tài khoản đã lưu để mở bước cần làm. Nút Hoàn tất hiển thị tổng kết dựa trên các dữ liệu đã lưu. Nguồn: `frontend/src/pages/checkin.ts`.

## Tạm trú

- Dùng chung tình trạng Chưa khai, Đã khai (có ngày) và Không cần khai (nhân viên xác nhận, ví dụ đã thường trú tại địa chỉ trọ hoặc chỉ ở dưới 30 ngày). Có thể ghi chú tối đa 255 ký tự. Chủ trọ và quản lý sửa tình trạng, có nhật ký thao tác. Ngày đăng ký đã lưu trước patch 19 được tính là Đã khai.
- Mốc nhắc bằng ngày vào ở cộng 30 ngày. Tình trạng của người đứng tên được lưu theo hợp đồng vì một khách có thể thuê nhiều phòng. Mốc bắt đầu lấy ngày trên biên bản bàn giao nếu có, dự phòng bằng ngày bắt đầu hợp đồng. Người ở cùng dùng ngày vào ở đã khai. Khi đổi người đứng tên hoặc chuyển sang khu trọ khác, bắt đầu theo dõi ở mốc mới. Đổi phòng trong cùng khu và gia hạn giữ tình trạng. Hợp đồng hết hạn mà khách còn ở vẫn được nhắc.
- Chưa khai thì hiện vàng khi còn tối đa 7 ngày, đỏ kể từ ngày sau hạn. Tổng quan đếm hai vai trò theo khu trọ. Bước 4 Nhận khách nhắc và cho cập nhật từng người, màn hoàn tất hiện các việc tạm trú còn tồn. Người thuê chỉ thấy nhắc của chính mình theo tài khoản đang đăng nhập.
- Điều 27 Luật Cư trú 2020 dùng ngưỡng sinh sống từ 30 ngày trở lên tại chỗ ở hợp pháp ngoài địa bàn cấp xã nơi đã đăng ký thường trú để xác định nghĩa vụ đăng ký. Stayly dùng mốc này để nhắc quản lý. Ghi nhận trên Stayly không thay thế giấy tờ pháp lý. [Luật số 68/2020/QH14](https://vanban.chinhphu.vn/default.aspx?docid=202609&pageid=27160)

## Trả phòng và tiền

- Khi thanh lý trả phòng hoặc chấm dứt sớm, phòng chuyển sang `VACANT` và có thể được cho thuê hoặc giữ chỗ ngay. Khi đổi phòng, phòng cũ cũng về `VACANT`. Nhân viên có thể đặt `CLEANING` thủ công và xác nhận dọn xong để mở lại cho thuê. Phòng đang được giữ chỗ vẫn theo quy tắc đặt phòng hiện hành. Nguồn: `ContractEndService.finalize()`, `ContractService.transfer()`, `RoomService`.

- Trả phòng bình thường đi qua menu Trả phòng; chấm dứt sớm là luồng riêng với lý do tối thiểu, mã phòng xác nhận và điều kiện công nợ theo tài liệu nghiệp vụ. Nguồn: `docs/KICH_BAN_KHACH_A.md` và service tương ứng.
- Khi quyết toán, phần cọc đã thu là cơ sở hoàn cọc; công nợ và hư hỏng được trừ trước khi hoàn. Nguồn: `docs/KICH_BAN_KHACH_A.md`, `DepositLedger`/checkout services.
- Tiền phòng tháng không thu tại bước nhận phòng; phát hành hóa đơn theo luồng tính tiền hằng tháng. Nguồn: `docs/KICH_BAN_KHACH_A.md` và UI checkin.
- Số tiền xác nhận thực nhận phải lớn hơn 0. Đơn giá, phụ phí thiết bị, chi phí vận hành, chi phí sửa chữa và bồi thường nhập bằng đồng có tối đa hai chữ số thập phân và phải vừa cột lưu. Đơn giá riêng của phòng và dòng điều chỉnh giảm trừ trên bảng tính tiền vẫn nhận giá trị âm theo nghiệp vụ.

## Ghi chỉ số điện nước

- Chỉ số cũ, mới và chỉ số nhập để điều chỉnh phải từ 0 trở lên. Khi ghi định kỳ, dùng mốc kỳ trước hoặc chỉ số chốt chuyển phòng trong kỳ. Nếu có thay công tơ kể từ mốc đó đến ngày ghi trong kỳ, dùng chỉ số lúc lắp làm mốc riêng cho công tơ đã thay. Trùng ngày thì ưu tiên mốc lắp. Ghi số cuối khi trả phòng xét đến ngày bàn giao. Nguồn: `MeterReadingService`, `RoomMeterReferenceService`.

## Quản lý phòng

- Form Thêm phòng chọn sẵn bộ nội thất chuẩn. Có thể bỏ chọn, và khi chọn thì phòng và nội thất phải được lưu trong cùng giao dịch. Nếu danh mục chuẩn trống, người dùng có thể bổ sung danh mục hoặc bỏ chọn để tạo phòng.
- Form Thêm phòng yêu cầu chọn loại khi khu trọ đã có danh mục loại phòng.
- Khi tạo hoặc sửa phòng, diện tích từ 0,01 đến 999,99 m², số người tối đa từ 1, tầng thuộc đúng khu trọ, tiền cọc không âm và giá thuê bằng 0 hoặc từ 100.000 ₫/tháng. Tiền và diện tích nhận tối đa hai chữ số thập phân. Quy tắc tiền cũng áp dụng cho giá và cọc mặc định của loại phòng. Tổng số tầng của khu trọ phải từ 1 nếu có nhập.

## Bảng kê công nợ

- Dư nợ theo phòng và người thuê là tổng số tiền còn phải trả trên các hóa đơn chưa tất toán. Kỳ này là hóa đơn mới nhất còn nợ theo hạn thanh toán, nợ kỳ trước là phần còn lại. Drawer lấy dư nợ từ hóa đơn tại thời điểm mở. Nguồn `DebtService`.
- Bảng kê ưu tiên từng dòng đã lưu, dùng các cột thành phần khi hóa đơn cũ thiếu toàn bộ dòng chi tiết và hiện riêng chênh lệch với tổng hóa đơn nếu có. Phạt trong nhật ký theo dõi chỉ được tính vào công nợ khi đã ghi vào hóa đơn. Nguồn `DebtService`, `BillingService`.

## Quyền và dữ liệu

- Khi bật `app.security.enabled`, API yêu cầu JWT trừ các đường dẫn công khai được cấu hình; quyền endpoint cần kiểm tra riêng bằng test/security audit. Nguồn: `SecurityConfig`, README.
- Database dùng `ddl-auto=validate`; entity lệch schema phải làm app báo lỗi khi khởi động. Nguồn: README và cấu hình.
- `created_at` là cột bắt buộc ở nhiều bảng; không được phụ thuộc mù quáng vào database default khi entity còn tiếp tục bị dirty-check/update. Nguồn: SQL schema và regression lesson RL-002.

## Yêu cầu sửa chữa

- Nhân viên chọn từ phòng có hợp đồng đang ở. Người thuê chỉ gửi cho phòng của chính mình, với phòng được điền sẵn nếu chỉ có một phòng.
- Chủ trọ quản lý đơn giá theo nhóm sự cố. Nhân viên và người thuê thấy các hạng mục đang niêm yết thuộc nhóm đang dùng. Một yêu cầu có thể chọn nhiều hạng mục cùng nhóm, hoặc chọn nhóm và mô tả sự cố ngoài bảng giá.
- Nhật ký ghi người tạo phòng, có ghi kèm bộ nội thất chuẩn nếu được chọn, và người thêm, cập nhật hoặc đổi trạng thái hạng mục trong bảng giá sửa chữa.
- Máy chủ tính dự kiến từ đơn giá niêm yết nhân số lượng, làm tròn từng dòng đến đồng. Yêu cầu lưu tên, đơn giá, đơn vị, số lượng và bên chịu phí mặc định tại thời điểm tạo. Yêu cầu ngoài bảng giá và yêu cầu cũ chưa có chi phí dự kiến.
- Bên chịu phí là nhãn mặc định. Chi phí thực tế được nhập khi ghi kết quả xử lý. Việc báo sự cố không tự tạo khoản thu.

## Cần xác nhận trước khi thay đổi

- Quy tắc chính thức về số người ở cùng, phí dịch vụ và thời điểm bắt đầu tính trong mọi loại hợp đồng.
- Quyền cụ thể của từng vai trò cho các endpoint còn thiếu hoặc chưa có browser verification.
- Ngưỡng số lượng bản ghi để chuyển select nhỏ sang search/autocomplete/pagination.
- Có bắt buộc tìm kiếm tiếng Việt không dấu trên mọi màn hình hay chỉ các màn hình có danh sách lớn.
- Chính sách xử lý khi người dùng refresh sau một phần thao tác nhưng request trước đó đang pending.
