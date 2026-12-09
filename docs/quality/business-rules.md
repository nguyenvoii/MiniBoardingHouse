# Confirmed Business Rules

Chỉ ghi các quy tắc có bằng chứng từ code, SQL, tài liệu nghiệp vụ hoặc hành vi đã kiểm chứng. Mục `Cần xác nhận` không được tự ý triển khai thành nghiệp vụ mới.

## Trang chủ và đăng nhập

- Stayly phục vụ một đơn vị quản lý nhà trọ. Chủ trọ cấp tài khoản cho người sử dụng. Giao diện không có mục tự đăng ký chủ trọ.
- Chủ trọ và nhân viên dùng chung form đăng nhập với người thuê. Công tắc nhóm chỉ đổi hướng dẫn và nhãn nhập. Cả hai nhóm có thể dùng email hoặc số điện thoại.
- Lần đầu, màn hình rộng tối đa 640 px chọn Người thuê. Màn hình rộng hơn chọn Chủ trọ và nhân viên. Trang ghi nhớ lần đổi nhóm gần nhất trên trình duyệt.
- Tên, địa chỉ, số điện thoại và email khu trọ công khai lấy từ `SitePublicInfo`. Trang chủ hiển thị các mục đã được cấu hình.

## Nhận khách thuê phòng

- Thứ tự nhận khách: chọn phòng và khách, lập hợp đồng và ký hai bên, bàn giao phòng và thu cọc, rồi cấp tài khoản. Bàn giao chỉ làm được khi hợp đồng đã `ACTIVE`. Không còn "ký sau". Nguồn: `frontend/src/pages/checkin.ts`, mục Hợp đồng hai bên bên dưới.
- Bước chọn khách chỉ hiển thị khách chưa có phòng đang thuê. Nguồn: `tenantPicker({ available: true })` trong `frontend/src/pages/checkin.ts`.
- Chỉ phòng có trạng thái `VACANT` được chọn để lập hợp đồng; service cũng kiểm tra trạng thái và hợp đồng còn hiệu lực. Nguồn: `ContractService.create()`.
- Hợp đồng phải có ngày kết thúc sau ngày bắt đầu; giá, cọc, chu kỳ và ngày đến hạn được kiểm tra ở service. Nguồn: `ContractService.create()` và `checkPricing()`.
- Phòng chuyển sang `RENTED` khi hợp đồng thành `ACTIVE` (hai bên đã ký), không phải lúc lập nháp; hợp đồng nháp hoặc đang chờ ký vẫn giữ chỗ phòng (xem Hợp đồng hai bên). Biên bản bàn giao yêu cầu ghi tình trạng phòng và đồ đạc. Khi biên bản gắn hợp đồng, hợp đồng phải còn ghi nhận khách đang ở và khớp phòng, khách. Mỗi cặp hợp đồng và phòng có tối đa một biên bản. Khi trả phòng, dùng biên bản của phòng đang trả. Xác nhận của khách mặc định bỏ trống. Nguồn: `ContractService.create()`, `CheckinInspectionService`, `CheckoutService`.
- Số điện và nước lúc nhận mặc định theo mốc gần nhất của từng công tơ, xét lần ghi chỉ số, biên bản trả phòng đã hoàn tất, lần nhận phòng trước và lần thay công tơ. Ngày thay chỉ lưu ngày nên ưu tiên số lúc lắp nếu trùng ngày ghi. Nếu chưa có lịch sử thì lấy số khởi đầu đã khai báo hoặc 0. Có thể sửa theo công tơ thực tế. Backend chặn số thấp hơn mốc có lịch sử và dùng số lúc lắp khi đã ghi nhận thay công tơ. Nguồn: `RoomMeterReferenceService`, `CheckinInspectionService`.
- Cọc có thể thu nhiều lần; chưa thu đủ thì không thể hoàn tất nhận phòng. Nếu cọc bằng 0 thì không cần thu. Nguồn: `frontend/src/pages/checkin.ts`, `docs/KICH_BAN_KHACH_A.md`.
- Tài khoản người thuê đăng nhập bằng số điện thoại và mật khẩu tạm chỉ hiện một lần khi cấp/cấp lại. Nguồn: tenant account service/UI và `docs/KICH_BAN_KHACH_A.md`.
- Từ lúc lập hợp đồng, có thể mở lại hồ sơ ở màn Nhận khách theo phòng, tên khách hoặc mã hợp đồng. Màn nhận khách đọc biên bản, cọc, chữ ký và tài khoản đã lưu để mở bước cần làm. Nút Hoàn tất hiển thị tổng kết dựa trên các dữ liệu đã lưu. Nguồn: `frontend/src/pages/checkin.ts`.

## Hợp đồng hai bên

- Vòng đời: `DRAFT` (nhân viên soạn) -> `PENDING_TENANT_SIGN` (gửi khách; hệ thống tạo tài khoản khách và mật khẩu tạm nếu chưa có) -> `PENDING_LANDLORD_SIGN` (khách đã ký) -> `ACTIVE` (chủ trọ đã ký) -> `EXPIRING_SOON` -> `EXPIRED` -> `TERMINATED`. Khách yêu cầu sửa: `CHANGE_REQUESTED`, nhân viên sửa điều khoản thì sinh phiên bản mới và gửi lại. `CANCELLED` chỉ từ các trạng thái trước khi có hiệu lực, cần lý do từ 10 ký tự. Nguồn: `ContractLifecycle`, `ContractWorkflowService`.
- Hợp đồng nháp không hiện cho khách. Khách ký từ xa hoặc ký tại quầy trên đúng phiên bản mới nhất; phiên bản và chữ ký từng bên được lưu (`contract_versions`, `contract_signatures`). Hợp đồng cũ đang hiệu lực trước patch 24 có phiên bản 1 và chữ ký loại `LEGACY`.
- Bên cho thuê ký bởi `LANDLORD` hoặc `MANAGER`. `CASHIER` chỉ gửi khách và làm chứng ký tại quầy, không ký thay chủ trọ. Chữ ký lần hai bị chặn.
- Khi nhân viên ký tại quầy hoặc bên cho thuê ký, giao diện mặc định mở đường ký giấy. Nhân viên in hợp đồng, để hai bên ký tay rồi tải bản đã ký cho từng bên. Ký trên màn hình là lựa chọn phụ. Cả hai cách đều ghi chữ ký cho phiên bản đang chờ và tiếp tục theo cùng vòng đời hợp đồng. Nếu phiên bản thay đổi trong lúc hộp thoại ký đang mở, nhân viên phải tải lại hợp đồng trước khi ký.
- Ảnh bản ký giấy chỉ nhận PNG hoặc JPEG tối đa 5 MB mỗi tệp và máy chủ kiểm tra dấu nhận dạng trong nội dung tệp. Ảnh ký trên màn hình giữ giới hạn 1 MB. Lịch sử phiên bản ghi phương thức ký, và ảnh bản ký giấy chỉ mở được qua tài khoản nhân viên có quyền. Dữ liệu `LEGACY` được giữ khi nâng cấp. Nếu nhân viên chủ động bổ sung bản giấy còn thiếu, hệ thống ghi `PAPER` cho chữ ký của khách ở phiên bản đó và giữ nguyên trạng thái hợp đồng.
- Gửi khách chỉ được khi đủ nội dung: thông tin bên cho thuê và nội quy ở khu trọ, mẫu hợp đồng, thiết bị phòng, phương thức thanh toán, điều khoản điện nước. Thiếu thì báo đúng mục còn thiếu.
- Mỗi phòng chỉ có một hợp đồng chiếm phòng (nháp, chờ ký, đang hiệu lực...) tại một thời điểm; lập thêm bị từ chối (409), có chỉ mục duy nhất ở DB (patch 23). Danh sách phòng chiếm lấy từ `GET /api/contracts/occupied-room-ids`.
- Mốc ngày thuộc hợp đồng, không thuộc khách: ngày bàn giao (`handover_date`), ngày kết thúc thực tế (`actual_end_date`). Ngày tạm trú của người ở cùng được kiểm tra theo mốc này.
- Gia hạn và đổi giá không sửa trực tiếp hợp đồng đang hiệu lực mà tạo phụ lục (`contract_addenda`), cần đủ chữ ký hai bên mới có hiệu lực; hóa đơn tính tiền phòng theo phụ lục hiệu lực tại tháng đó (`ContractPricing.rentOn`). Hợp đồng quá hạn mà khách còn ở hiện cảnh báo số ngày quá hạn.

## Danh sách hợp đồng: phân trang và bộ lọc

- Màn Hợp đồng lấy danh sách của khu trọ đang chọn. Tìm theo mã hợp đồng, tên người thuê hoặc mã phòng. Bộ lọc trạng thái, hạn hợp đồng, khoảng ngày và khoảng giá được áp dụng đồng thời.
- Nhóm **Đang hiệu lực** gồm `ACTIVE`, `EXPIRING_SOON`. Nhóm **Chờ ký** gồm `PENDING_TENANT_SIGN`, `PENDING_LANDLORD_SIGN`, `CHANGE_REQUESTED`. Nhóm **Đã kết thúc** gồm `EXPIRED`, `TERMINATED`, `CANCELLED`. Có thể chọn riêng từng trạng thái. Hợp đồng `EXPIRED` vẫn có thể giữ phòng cho đến khi thanh lý theo vòng đời hiện hành.
- Bộ lọc **Sắp hết hạn** xét hợp đồng đang chiếm phòng có ngày kết thúc từ hôm nay đến hôm nay cộng số ngày đã chọn, tính cả hai mốc. Giao diện có mốc 30, 60 và 90 ngày. API nhận `endingWithinDays` từ 1 đến 365. Khoảng ngày bắt đầu, ngày kết thúc và giá thuê cũng tính cả hai mốc.
- Danh sách mặc định hiển thị 20 dòng mới nhất, có thể chọn 50 hoặc 100. Sắp xếp áp dụng cho toàn bộ kết quả trước khi lấy trang, dùng `contractId` giảm dần để phân định các dòng trùng giá trị. Đổi bộ lọc, cách sắp xếp hoặc số dòng sẽ về trang đầu. URL giữ bộ lọc và số trang khi tải lại hoặc quay lại.
- `GET /api/contracts` tiếp tục nhận `keyword`, `status` đơn, `page` tính từ 0 và `size` tối đa 100. Các tham số tùy chọn gồm `propertyId`, nhiều trạng thái phân cách bằng dấu phẩy, `endingWithinDays`, `startFrom`, `startTo`, `endFrom`, `endTo`, `rentMin`, `rentMax`, `paymentMethod`, `sort` và `dir`. Các ngày dùng `yyyy-MM-dd`. API nhận `BANK_TRANSFER` để lọc phương thức chuyển khoản lưu dưới mã `TRANSFER`.
- Khi danh sách tải lỗi, màn hình hiện lỗi và nút **Thử lại**. Khi bộ lọc cho kết quả rỗng, màn hình hiển thị bộ lọc đang áp dụng và nút **Xóa lọc**.

## Trạng thái giao dịch thanh toán

- `SUCCESS` đã thu. `PENDING` đang chờ xác nhận (QR, chuyển khoản, cổng thanh toán), chưa cộng vào hóa đơn. `FAILED` chỉ dùng cho lỗi thật. `REVERSED` đã hoàn/đảo. `CANCELLED` nhân viên hoặc khách hủy giao dịch chờ. Mã giao dịch không trùng (chỉ mục duy nhất có điều kiện). Dữ liệu cũ: giao dịch `FAILED` thuộc QR, cổng, chuyển khoản được chuyển thành `PENDING` ở patch 21. Nguồn: `PaymentStatuses`, patch 21.
- Doanh thu tháng tính theo giao dịch `SUCCESS` (và các khoản thu đủ điều kiện) theo ngày thanh toán, không theo tháng hóa đơn. Báo cáo doanh thu có bộ nhớ đệm ngắn (mặc định 30 giây), nên số liệu có thể chậm vài chục giây sau khi thu tiền.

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

### Nhập chỉ số điện nước dạng lưới và xuất Excel

- Lưới hiển thị một dòng cho mỗi phòng có hợp đồng chiếm phòng trong kỳ, kể cả hợp đồng kết thúc giữa kỳ. Nếu có nhiều hợp đồng, lưới hiển thị người thuê của hợp đồng bắt đầu muộn nhất. Chỉ số chốt chuyển phòng vẫn xem trong phần nhập từng phòng.
- Cần đủ hai chỉ số nguyên điện và nước. Mỗi lần lưu nhận tối đa 200 dòng, từng dòng có giao dịch và kết quả riêng. Lưới dùng cùng mốc và kiểm tra chỉ số với form ghi từng phòng. Kỳ đóng chỉ cho xem và xuất.
- Dòng chưa xác nhận có thể được sửa trên lưới bởi người đã ghi hoặc chủ trọ/quản lý. Hệ thống ghi nhật ký, tính lại cảnh báo và giữ trạng thái chờ xác nhận. Sửa số đã xác nhận dùng chức năng Điều chỉnh. Gửi lại đúng hai số đã lưu không tạo bản ghi hoặc cảnh báo trùng.
- Chủ trọ và quản lý có thể xác nhận các bản ghi chưa xác nhận của kỳ. Các bản ghi còn cảnh báo chưa xử lý được liệt kê để kiểm tra.
- Tiền ước tính dùng kế hoạch giá có hiệu lực trong tháng bắt đầu kỳ ghi chỉ số, theo cách màn Tính tiền chọn kế hoạch. Bản xuất giữ dòng cho phòng chưa nhập và để trống phần chỉ số, giá, tiền và ngày ghi. Các chỉ số, sản lượng, đơn giá và thành tiền có dữ liệu là ô số Excel.
- Màn Tính tiền mở kỳ ghi chỉ số có ngày bắt đầu muộn nhất trong tháng điện nước của kỳ tính tiền. Đóng lưới làm mới phần kiểm tra. Việc tính tiền vẫn theo thao tác Tính tiền hoặc Tính lại.

## Cách thu tiền phòng: trả trước và trả sau

- Kỳ tính tiền tháng T và kỳ chỉ số tháng T là hai kỳ riêng. Khu trọ đã tồn tại dùng `ARREARS`, thu tiền phòng T và điện nước từ kỳ chỉ số T. Khu tạo qua API mặc định `ADVANCE`, thu tiền phòng, dịch vụ và các khoản phát sinh theo tháng T, điện nước riêng và chi phí chung theo tháng T−1. Đơn giá điện nước lấy theo tháng chỉ số.
- Hợp đồng bắt đầu trong T có tiền phòng theo ngày ở và dịch vụ theo quy tắc hiện hành. Phiếu đầu chưa có điện nước. Hợp đồng đã bắt đầu trước T mà thiếu kỳ chỉ số hoặc chỉ số của phòng nhận cảnh báo ghi rõ tháng T−1. Kỳ đã tất toán trả phòng trước T loại hợp đồng ra khỏi kỳ T.
- Chủ trọ hoặc quản lý đổi cách thu và tùy chọn hoàn tiền trong Cài đặt → Khu trọ và tầng. Thay đổi được ghi nhật ký. Kỳ đã duyệt và phiếu đã phát hành dùng cách thu đã lưu trên kỳ. Kỳ nháp có cách thu cũ cần Tính lại trước khi duyệt. Khi chuyển từ trả sau sang trả trước, bỏ qua điện nước đã nằm trong kỳ trả sau đã duyệt của tháng trước. Nếu phát hiện điện nước đã có ở một kỳ khác, hệ thống chặn duyệt. Khi đổi từ trả trước sang trả sau, cần đối chiếu thủ công nếu một tháng chỉ số bị bỏ qua.
- Khi tất toán trả trước, cần hóa đơn còn hiệu lực của tháng trả phòng. Nếu bật hoàn tiền, lấy tiền phòng đã lập hóa đơn trừ tiền phòng theo số ngày ở tính cả ngày trả. Đếm từ ngày bắt đầu hợp đồng nếu bắt đầu trong tháng. Tiền phòng theo ngày làm tròn half-up đến đồng. Hoàn tối thiểu 0 đồng và bằng 0 vào ngày cuối tháng.
- Điện nước cuối dùng mốc T−1 đã tính trên hóa đơn của chính phòng và hợp đồng, hoặc biên bản nhận phòng nếu hợp đồng bắt đầu trong T. Sản lượng là chỉ số cuối trừ mốc, nhân đơn giá có hiệu lực tháng trả phòng. Thiếu chỉ số, thiếu mốc, chỉ số giảm hoặc thay công tơ giữa hai mốc thì hồ sơ cần đối chiếu trước khi chi hoàn. Trả sau tiếp tục đưa điện nước cuối vào hóa đơn tháng cuối.
- Tất toán trả trước lấy cọc đã thu cộng tín dụng tiền phòng, rồi trừ công nợ, điện nước cuối, bồi thường và khoản sửa chữa/phát sinh chưa có hóa đơn hiệu lực. Kết quả dương là tiền hoàn. Kết quả âm là số khách còn phải trả, được ghi vào lịch sử khi thanh lý. Phiếu đã chi giữ số liệu tất toán, và chỉ số trả phòng trở thành mốc cho lần ghi tiếp theo.
- Ví dụ hợp đồng bắt đầu 10/11/2026, thuê 3.000.000 đồng/tháng, cọc đã thu 3.000.000 đồng. Tháng 11 tính 21/30 ngày, tức 2.100.000 đồng. Tháng 12 thu tiền phòng 3.000.000 đồng, điện tháng 11 (160−100) × 3.500 = 210.000 đồng, nước tháng 11 (14−10) × 15.000 = 60.000 đồng, tổng 3.270.000 đồng. Nếu đã thu đủ và trả phòng 14/12 với chỉ số 190 và 20, tiền phòng đã ở là 1.354.839 đồng, tín dụng 1.645.161 đồng, điện cuối 105.000 đồng và nước cuối 90.000 đồng. Tiền hoàn là 4.450.161 đồng. Tắt tùy chọn hoàn tiền, hoặc trả phòng 31/12 với cùng chỉ số cuối, thì hoàn 2.805.000 đồng.
- Mỗi phòng vẫn có một lần ghi định kỳ trong mỗi kỳ chỉ số, bên cạnh các bản ghi chốt chuyển phòng. Khi đổi khách hoặc chuyển phòng nhiều lần quanh điểm giao tháng, cần kiểm tra đoạn chỉ số và người chịu phí. Tất toán trả trước yêu cầu mốc đã tính ở phòng hiện tại nếu hợp đồng bắt đầu trước tháng trả phòng.

## Quản lý phòng

- Form Thêm phòng chọn sẵn bộ nội thất chuẩn. Có thể bỏ chọn, và khi chọn thì phòng và nội thất phải được lưu trong cùng giao dịch. Nếu danh mục chuẩn trống, người dùng có thể bổ sung danh mục hoặc bỏ chọn để tạo phòng.
- Form Thêm phòng yêu cầu chọn loại khi khu trọ đã có danh mục loại phòng.
- Khi tạo hoặc sửa phòng, diện tích từ 0,01 đến 999,99 m², số người tối đa từ 1, tầng thuộc đúng khu trọ, tiền cọc không âm và giá thuê bằng 0 hoặc từ 100.000 ₫/tháng. Tiền và diện tích nhận tối đa hai chữ số thập phân. Quy tắc tiền cũng áp dụng cho giá và cọc mặc định của loại phòng. Tổng số tầng của khu trọ phải từ 1 nếu có nhập.

## Bảng kê công nợ

- Dư nợ theo phòng và người thuê là tổng số tiền còn phải trả trên các hóa đơn chưa tất toán. Kỳ này là hóa đơn mới nhất còn nợ theo hạn thanh toán, nợ kỳ trước là phần còn lại. Drawer lấy dư nợ từ hóa đơn tại thời điểm mở. Nguồn `DebtService`.
- Bảng kê ưu tiên từng dòng đã lưu, dùng các cột thành phần khi hóa đơn cũ thiếu toàn bộ dòng chi tiết và hiện riêng chênh lệch với tổng hóa đơn nếu có. Phạt trong nhật ký theo dõi chỉ được tính vào công nợ khi đã ghi vào hóa đơn. Nguồn `DebtService`, `BillingService`.

## Phiếu thu tiền phòng

- Phiếu ghi bên cho thuê theo thông tin đã khai ở khu trọ, người thuê, phòng, mã hợp đồng, mã phiếu, ngày lập và hạn thanh toán. Phiếu trả sau ghi cùng tháng cho hai nhóm. Phiếu trả trước ghi “Tiền phòng tháng T (trả trước)” và “Điện nước tháng T−1”. Từng dòng ghi kỳ tương ứng.
- Bảng kê dùng dòng tiền phòng, điện nước, dịch vụ, phụ thu, khoản một lần, sửa chữa và giảm trừ đã lưu. Phiếu lấy tổng đã phát hành, số đã thanh toán, số phải trả và trạng thái từ hóa đơn. Nợ các kỳ khác được theo dõi riêng ở công nợ. Tài khoản nhận tiền lấy theo tài khoản mặc định đang hoạt động của khu trọ.
- Chỉ số cũ và mới lấy từ bản ghi điện nước khớp phòng, kỳ và đoạn đã tính tiền. Dòng chỉ số chốt khớp hợp đồng và giữ riêng từng đoạn đã tính. Sản lượng và đơn giá lấy từ dòng tính tiền đã lưu để khớp số đã phát hành. Dữ liệu cũ thiếu bản ghi hoặc không đối chiếu được thì để trống chỉ số.
- Phiếu A4 có chỗ cho người thuê và bên cho thuê ký, ghi rõ họ tên. Đây là phiếu thu/bảng kê, không phải hóa đơn điện tử.
- `LANDLORD`, `MANAGER` và `CASHIER` có thể lưu và xem tối đa hai ảnh bản ký tay của một phiếu thu. Mỗi tệp phải là PNG hoặc JPEG tối đa 5 MB và được kiểm tra dấu nhận dạng trong nội dung tệp. Chỉ `LANDLORD` và `MANAGER` được xóa ảnh. Hệ thống ghi nhật ký khi tải lên và xóa.
- Sau khi hủy hóa đơn, nhân viên vẫn xem được ảnh đã lưu và hệ thống chặn tải thêm. Bảng kê nhân viên hiển thị số ảnh. Người thuê xem phiếu của mình chỉ thấy cờ “Đã có bản ký tay” khi có ảnh.
- Người thuê chỉ xem và in phiếu của chính mình qua tài khoản đã đăng nhập. Liên kết chia sẻ cung cấp bảng kê và thông tin nhận tiền, ẩn thông tin cá nhân, mã hợp đồng và mã phòng. Nguồn `InvoiceService` và `TenantInvoiceStatementController`.

## Quyền và dữ liệu

- Khi bật `app.security.enabled`, API yêu cầu JWT trừ các đường dẫn công khai được cấu hình; quyền endpoint cần kiểm tra riêng bằng test/security audit. Nguồn: `SecurityConfig`, README.
- Database dùng `ddl-auto=validate`; entity lệch schema phải làm app báo lỗi khi khởi động. Nguồn: README và cấu hình.
- `created_at` là cột bắt buộc ở nhiều bảng; không được phụ thuộc mù quáng vào database default khi entity còn tiếp tục bị dirty-check/update. Nguồn: SQL schema và regression lesson RL-002.

## Yêu cầu sửa chữa

- Nhân viên chọn từ phòng có hợp đồng đang ở. Người thuê chỉ gửi cho phòng của chính mình, với phòng được điền sẵn nếu chỉ có một phòng.
- Chủ trọ quản lý đơn giá theo nhóm sự cố. Nhân viên và người thuê thấy các hạng mục đang niêm yết thuộc nhóm đang dùng. Một yêu cầu có thể chọn nhiều hạng mục cùng nhóm, hoặc chọn nhóm và mô tả sự cố ngoài bảng giá.
- Nhật ký ghi người tạo phòng, có ghi kèm bộ nội thất chuẩn nếu được chọn, và người thêm, cập nhật hoặc đổi trạng thái hạng mục trong bảng giá sửa chữa.
- Máy chủ tính dự kiến từ đơn giá niêm yết nhân số lượng, làm tròn từng dòng đến đồng. Yêu cầu lưu tên, đơn giá, đơn vị, số lượng và bên chịu phí mặc định tại thời điểm tạo. Yêu cầu ngoài bảng giá và yêu cầu cũ chưa có chi phí dự kiến.
- Bên chịu phí (`LANDLORD`, `TENANT`, `UNDECIDED`) mặc định theo bảng giá khi hoàn tất; đổi khác mặc định phải ghi lý do từ 10 ký tự. Chủ trọ hoặc quản lý đổi được cho đến khi đã xác nhận, kể cả khi yêu cầu đã đóng.
- Chi phí thực tế nhập khi ghi kết quả xử lý. Khoản khách chịu chỉ vào hóa đơn khi `LANDLORD` hoặc `MANAGER` bấm xác nhận, với điều kiện bên chịu là khách, yêu cầu `RESOLVED` hoặc `CLOSED`, chi phí lớn hơn 0 và có hợp đồng chiếm phòng của đúng khách và phòng đó (không thì 409 và không ghi xác nhận). Báo sự cố, hoàn tất hay đóng không tự tạo khoản thu.
- Khi xác nhận, hệ thống thêm một dòng "Sửa chữa: ..." (nằm ở phụ thu) vào bảng tính của kỳ `DRAFT` sớm nhất từ tháng xác nhận, chưa có hóa đơn. Kỳ đã duyệt hoặc đã phát hành không bao giờ bị sửa: khi đó khoản chờ kỳ sau hoặc quyết toán trả phòng (cộng vào đền bù, ghi dấu `REPAIR_SETTLED` để không tính lại). Mỗi yêu cầu chỉ có tối đa một dòng (chỉ mục duy nhất `source_request_id`); tính lại kỳ giữ dòng này.
- Từ chối: chỉ khi `OPEN` hoặc `ASSIGNED`, lý do 10 đến 255 ký tự; khách thấy lý do; không phát sinh chi phí.

## Phụ thu hàng tháng và khoản phát sinh một lần

- Phụ thu hàng tháng là khoản cộng hoặc giảm riêng của phòng, lặp mỗi tháng đến khi xóa. Dịch vụ hàng tháng tính theo cách tính của dịch vụ, ví dụ theo phòng, số người hoặc số xe.
- Chủ trọ hoặc quản lý có thể ghi khoản phát sinh cho hợp đồng `ACTIVE`, `EXPIRING_SOON` hoặc `EXPIRED` chưa hoàn cọc hay chốt trả phòng. Với hợp đồng `TERMINATED`, ghi bồi thường trong quyết toán trả phòng. Mô tả từ 3 đến 200 ký tự, số tiền dương đến 100.000.000 đồng, tối đa hai chữ số thập phân. Loại `DISCOUNT` được tính âm.
- Khoản chờ vào kỳ `DRAFT` đã tính sớm nhất từ tháng ghi khoản trở đi, có bảng tính của đúng hợp đồng và phòng và chưa có hóa đơn. Khi tính kỳ, chỉ xét các khoản ghi trước đầu tháng kế tiếp của kỳ. Mỗi khoản có tối đa một dòng theo `source_charge_id`. Các dòng đã gắn nguồn được giữ khi tính lại nếu vẫn hợp lệ và chỉ thao tác hủy từ Hợp đồng.
- Giảm trừ một lần chỉ vào bảng tính nếu tổng của phòng sau khi áp dụng còn từ 0 đồng trở lên. Ghi khoản vượt tổng trả 409 và giữ khoản ở trạng thái chờ. Khi tính kỳ, khoản giảm trừ đang chờ mà vượt tổng vẫn chờ, kèm cảnh báo nêu phòng và số tiền. Nếu các dòng có sẵn làm tổng tính lại bị âm, lần tính bị từ chối để người quản lý kiểm tra giảm trừ.
- Có thể hủy khoản còn chờ hoặc khoản đã vào kỳ `DRAFT` chưa từng có hóa đơn, với lý do từ 10 đến 255 ký tự. Hủy khoản đã vào kỳ xóa dòng tương ứng và tính lại tổng. Nếu hủy khoản thu làm tổng phòng âm, cần xử lý các dòng giảm trừ trước. Kỳ đã duyệt hoặc có hóa đơn, kể cả hóa đơn đã hủy, trả 409 và hướng dẫn dùng Điều chỉnh tổng tiền của hóa đơn.
- Khoản nhập tay từ Tính tiền áp dụng cho kỳ đang mở và giữ khi tính lại. Trên phiếu thu, khoản từ Hợp đồng hiện với tên “Khoản phát sinh: …”, khoản nhập tay hiện với nhãn “Khoản một lần”.
- Khi hoàn cọc, khoản còn chờ được cộng vào đền bù (giảm trừ làm giảm số ròng), đánh dấu đã xử lý và lưu `CHARGE_SETTLED` theo mã khoản. Bản quyết toán sau hoàn cọc đọc lại dấu đã lưu. Các bảng tính đã duyệt hoặc đã phát hành không nhận khoản phát sinh tự động.

## Xác nhận trước thao tác dễ nhầm

- **Cao.** Hủy, xóa, chấm dứt, thanh lý, khóa hoặc cấp lại thông tin đăng nhập, từ chối, chốt hoặc mở lại kỳ, tính lại, phát hành hóa đơn, xác nhận tiền, hoàn cọc, gửi hàng loạt và thay đổi điều khoản thu tiền cần một bước xem lại trước khi gửi. Với thao tác có form nghiệp vụ riêng, form phải nêu rõ đối tượng và tác động, rồi mới cho bấm nút thực hiện.
- **Trung bình.** Xác nhận khi một cú bấm làm đổi trạng thái phòng, chỉ số, yêu cầu, thiết bị, người ở hoặc cấu hình có ảnh hưởng đến người khác hay kỳ tính tiền. Form có nút gửi riêng có thể đảm nhiệm bước này.
- Hộp thoại nêu đúng hành động, đối tượng và hệ quả bằng dữ liệu hiện có như mã phòng, tên khách, mã chứng từ, kỳ và số tiền. Nút thực hiện ghi đúng động từ. Với thao tác phá hủy, dùng kiểu nguy hiểm và đặt focus ban đầu ở nút hủy. Yêu cầu gõ lại mã đối tượng khi xóa ảnh chứng từ, hủy hợp đồng có cọc hoặc chấm dứt hợp đồng sớm. Phục hồi hệ thống giữ bước nhập chuỗi xác nhận hiện có.
- Bấm Hủy, Esc hoặc nền trước khi gửi phải giữ nguyên dữ liệu và không phát sinh request ghi. Khóa nút thực hiện trong khi gửi. Nếu máy chủ báo lỗi, giữ hộp thoại và hiển thị thông điệp gốc để người dùng xử lý. Sau thành công, báo ngắn và tải lại trạng thái liên quan.
- Đọc, lọc, sắp xếp, xem trước và lưu form thông thường không cần thêm xác nhận. Mở màn Công nợ đọc tổng hợp hiện có. Muốn chạy tính lại ngay, chủ trọ hoặc quản lý dùng nút Tính lại công nợ.

## CCCD, tạm trú và khách lưu trú ngắn hạn

- CCCD là bắt buộc với mọi khách thuê: chỉ gồm chữ số, từ 9 đến 12 số (12 số là căn cước hiện hành, 9 số là CMND cũ, nhận cả hai để không khóa khách cũ). Kiểm khi tạo và sửa khách và khi gửi hợp đồng cho khách; mã tạm "GUEST-..." của yêu cầu thuê công khai không hợp lệ. Chỉ cần số, không bắt buộc ảnh. Nguồn: `TenantService.isValidIdentity`, `ContractCompleteness`.
- Tạm trú là việc của NGƯỜI THUÊ (Luật Cư trú 2020, Điều 27: ở từ 30 ngày trở lên phải đăng ký tạm trú; nguồn pháp lý chưa đối chiếu văn bản gốc). Chủ trọ chỉ nhắc và theo dõi đã đăng ký hay chưa. Mẫu hợp đồng mặc định có điều khoản người thuê tự đăng ký tạm trú trong 30 ngày; khi người thuê ký hợp đồng, hệ thống tự ghi "đã nhắc đăng ký tạm trú" (cột `rental_contracts.residence_reminded_on`). Hợp đồng cũ chưa có điều khoản hiện "Chưa nhắc" và có nút "Nhắc người thuê" (gửi thông báo trong ứng dụng, không nhắc lại trong 3 ngày). Trạng thái đăng ký tạm trú chưa thấy chỉ là thông tin theo dõi, không báo đỏ như lỗi của chủ trọ.
- Khách lưu trú ngắn hạn (bạn bè, người thân qua ở dưới 30 ngày) là việc chủ trọ phải thông báo lưu trú (Luật Cư trú Điều 30, thời hạn cụ thể chưa xác minh nên ứng dụng không hứa hạn). Mỗi lượt ghi họ tên, số CCCD (bắt buộc), số điện thoại (tùy chọn), ngày đến và đi; tối đa 29 đêm, từ 30 ngày trở lên phải thêm làm người ở cùng. Không tính vào số người ở và không tính tiền dịch vụ theo đầu người. Nhân viên (LANDLORD, MANAGER, CASHIER) ghi và đánh dấu "đã thông báo lưu trú" kèm ngày và ghi chú, hoàn tác được; người thuê tự báo bạn qua ở trong ứng dụng (chỉ ngày hôm nay trở đi), hủy được khi chủ trọ chưa thông báo. Nguồn: `ShortStayService`, bảng `short_stay_guests` (patch 30).

## Cần xác nhận trước khi thay đổi

- Quy tắc chính thức về số người ở cùng, phí dịch vụ và thời điểm bắt đầu tính trong mọi loại hợp đồng.
- Quyền cụ thể của từng vai trò cho các endpoint còn thiếu hoặc chưa có browser verification.
- Ngưỡng số lượng bản ghi để chuyển select nhỏ sang search/autocomplete/pagination.
- Có bắt buộc tìm kiếm tiếng Việt không dấu trên mọi màn hình hay chỉ các màn hình có danh sách lớn.
- Chính sách xử lý khi người dùng refresh sau một phần thao tác nhưng request trước đó đang pending.

## Hợp đồng theo mẫu 9 Điều (10/12/2026)

- Hợp đồng ghi đơn giá điện, đơn giá nước (đ/kWh, đ/m³) và số ngày báo trước khi tăng giá (mặc định 30). Hợp đồng mới tự lấy giá từ bảng giá hiện hành của khu; hợp đồng lập trước patch 32 để trống giá thì tính tiền theo bảng giá khu như cũ. Nguồn: `ContractService.create()`, `ContractPricing.electricOn/waterOn`.
- Giá điện nước áp dụng theo thứ tự: phụ lục đổi giá đã ký (mới nhất có ghi giá đó), giá ghi trên hợp đồng, bảng giá của khu. Tính tiền hàng tháng, tất toán trả phòng dùng chung thứ tự này. Phụ lục đổi giá có thể kèm giá điện, nước mới.
- Gửi hợp đồng cho khách cần đơn giá điện và đơn giá nước lớn hơn 0 (không còn chỉ cần có chữ ở ô điều khoản). Mọi mục còn thiếu hiện kèm chỗ sửa (`ContractCompleteness.withHints`).
- Tờ hợp đồng (PDF và khung xem trước trên form) dựng từ cùng một nguồn `ContractDocumentBuilder`: Quốc hiệu, Bên A, Bên B, Điều 1-5 từ dữ liệu hợp đồng, Điều 6-7 từ mẫu hợp đồng (mẫu cũ không có "Điều" được gói vào Điều 6), Điều thi hành, Thỏa thuận khác, khối chữ ký hai bên.
- Điều 5 nêu nghĩa vụ đăng ký tạm trú của Bên B trong 30 ngày, trách nhiệm phối hợp của Bên A, và mỗi bên chịu trách nhiệm về nghĩa vụ của mình (Luật Cư trú 2020).
- Mẫu "Hợp đồng thuê phòng trọ (mẫu 9 Điều)" do patch 33 thêm và đặt mặc định cho khu đã có mẫu; mẫu cũ giữ nguyên. Câu chữ là bản tham khảo, cần người am hiểu pháp lý xem lại trước khi dùng thật.
- Form lập hợp đồng có xem trước bên phải (`POST /api/contracts/preview`, không ghi DB, thiếu thông tin thì in dòng chấm), cọc nhanh 1, 2, 3 tháng hoặc không cọc, công tắc "đã nhận đủ cọc lúc ký" (lập phiếu thu cọc ngay sau khi lập hợp đồng), chỉ số công tơ bàn giao (tùy chọn), tóm tắt tiền tháng đầu theo số ngày lẻ.

## Giữ chỗ và cọc (Điều 328 Bộ luật Dân sự)

- Một phòng chỉ nhận cọc của một yêu cầu giữ chỗ còn hiệu lực (chờ duyệt hoặc đã duyệt) tại một thời điểm; yêu cầu thứ hai vẫn gửi được nhưng chưa nhận cọc cho đến khi yêu cầu trước được duyệt hoặc từ chối. Nguồn: `BookingRequestService.requireNoCompetingDeposit`.
- Hủy hoặc từ chối yêu cầu đã nhận cọc bắt buộc chọn cách xử lý: hoàn lại, tịch thu (chỉ khi hủy, khách bỏ), hoặc hoàn kèm khoản tương đương (chủ trọ hủy/từ chối). Hệ thống chỉ ghi kết cục (`deposit_outcome`), chưa tự chi tiền.
- CCCD người ở cùng vẫn không bắt buộc; đã nhập thì phải đúng 9 hoặc 12 chữ số, không trùng người ở cùng khác đang ở và không trùng khách thuê đang có hợp đồng.

## Kỳ tính tiền và điện nước

- Kỳ tính tiền chỉ lập và duyệt cho tháng hiện tại hoặc các tháng trước; khu thu tiền phòng trả trước được thêm tháng kế tiếp. Nguồn: `BillingService.requireMonthReached`.
- Duyệt kỳ khi còn phòng thiếu chỉ số bị chặn hoàn toàn trên giao diện (không còn nút "Vẫn duyệt"). Phòng không dùng điện nước thì ghi chỉ số mới bằng chỉ số cũ.
- Màn nhập chỉ số khi số mới nhỏ hơn số cũ báo cách xử lý và có nút "Ghi thay công tơ".
- Có thể nhập tổng tiền trên hóa đơn của điện lực cho kỳ nháp; nếu tổng tiền điện thu của các phòng vượt số này thì mục "Cần xem lại" cảnh báo (Thông tư 60/2025/TT-BCT Điều 12 khoản 5). Tùy chọn "chia chi phí chung" chỉ áp dụng cho điện nước dùng chung, không áp dụng cho điện nước trong phòng.

## Cần xác nhận / chưa làm

- Xem trước giá điện nước từng hợp đồng ở lưới nhập chỉ số nhanh: lưới vẫn hiện thành tiền theo bảng giá khu.
- Kịch bản thay công tơ giữa kỳ (cộng phần công tơ cũ và công tơ mới) chưa kiểm bằng dữ liệu thật.
