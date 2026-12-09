THIẾT KẾ: LẬP HỢP ĐỒNG THEO MẪU AOM ROOMI VÀ SỬA CÁC LỖI TỪ FEEDBACK (10/12/2026)

MỤC ĐÍCH
Phi muốn màn lập hợp đồng dễ dùng như AOM Roomi (form có xem trước, tờ hợp đồng chuyên nghiệp) và sửa các lỗi nghiệp vụ nhóm test tìm ra (Toàn 07/12, Việt 08/12). Mọi chỗ lỗi phải có lời giải thích cách khắc phục.

KHÔNG LÀM
Ký điện tử có chứng chỉ, nhập Excel, tính thuế, phân quyền theo khu, đổi hành vi của hoàn cọc khi trả phòng (chờ Toàn thử lại).

NGUYÊN TẮC
- Làm trên nhánh feat/hop-dong-aom, không push main. DB gửi riêng để chạy lên server trước khi deploy code.
- Hợp đồng đã tạo trước đó không bị đổi: cột giá mới để trống thì tính tiền như cũ (theo bảng giá khu).
- Không chép nguyên văn của AOM. Giữ cấu trúc 9 Điều, viết lời văn riêng, bỏ các điều lệch một phía (thu hồi phòng không hoàn cọc, "Bên A không chịu trách nhiệm", tự thanh lý).
- Câu chữ pháp lý chỉ là bản tham khảo cho đồ án, nên nhờ người am hiểu pháp lý xem lại.

CĂN CỨ THỰC TẾ (nguồn báo/luật sư, đã đối chiếu 10/12/2026)
- Thông tư 60/2025/TT-BCT Điều 12 khoản 5: tổng tiền điện chủ trọ thu không vượt hóa đơn điện lực; điện chung phải tách thành phí dịch vụ.
- Luật Cư trú 2020 Điều 27: người thuê đăng ký tạm trú trong 30 ngày; chủ trọ thông báo lưu trú, hỗ trợ, không cản trở.
- Bộ luật Dân sự Điều 328: khách bỏ cọc thì mất cọc; bên nhận cọc từ chối thì trả cọc và một khoản tương đương, trừ khi có thỏa thuận khác.
- Luật Nhà ở 2023 Điều 163 (nội dung hợp đồng), Điều 172 khoản 3b (bên thuê được chấm dứt nếu tăng giá không báo trước theo thỏa thuận). Luật không đặt thời hạn báo trước: mặc định 30 ngày là lựa chọn của nhóm.

THIẾT KẾ

1. DB (patch_32, chạy lại an toàn)
- rental_contracts: electric_unit_price, water_unit_price (số, trống = dùng bảng giá khu), rent_increase_notice_days (mặc định 30), handover_electric_meter, handover_water_meter.
- contract_addenda: new_electric_price, new_water_price (phụ lục đổi giá có thể đổi cả giá điện nước).
- booking_requests: deposit_outcome (REFUNDED, FORFEITED, REFUNDED_WITH_PENALTY), deposit_outcome_note, deposit_outcome_at.
- monthly_billing_periods: utility_provider_bill (tổng hóa đơn điện lực của kỳ, tùy chọn).
- Mẫu hợp đồng mặc định: viết lại nội dung Điều 6-7 (quyền nghĩa vụ hai bên, tạm trú hai chiều).

2. Tính tiền
- ContractPricing có electricOn/waterOn(contract, ngày): phụ lục đã ký mới nhất có hiệu lực, rồi giá ghi trên hợp đồng, rồi bảng giá khu. BillingService và CheckoutService dùng chung.

3. Tờ hợp đồng
- ContractDocument (mô hình có cấu trúc: đầu trang, các Điều, khối ký). Một nguồn dựng cho PDF và cho khung xem trước, nên hai nơi luôn khớp.
- Điều 1 địa điểm và phòng; 2 thời hạn và gia hạn, tăng giá; 3 giá, cọc, điện nước, phụ phí, thanh toán; 4 bàn giao; 5 số người ở, tạm trú, lưu trú, PCCC, nội quy; 6-7 quyền nghĩa vụ (từ mẫu); 8 thi hành; 9 thỏa thuận khác.
- Điểm kiểm trước khi gửi khách: đơn giá điện nước phải là số lớn hơn 0.

4. Form lập hợp đồng (giao diện)
- Hai cột: trái là form, phải là xem trước hợp đồng, ô nào đổi thì dòng đó sáng lên.
- Cọc nhanh 1, 2, 3 tháng hoặc không cọc; công tắc "đã nhận cọc lúc ký"; đơn giá điện nước điền sẵn từ bảng giá khu; phụ phí SL × đơn giá; chỉ số bàn giao; chân form báo tiền mỗi tháng, cọc và hóa đơn đầu tiên theo số ngày lẻ.
- Lỗi luôn kèm cách khắc phục ngay cạnh ô đó.

5. Giữ chỗ và cọc
- Không nhận cọc khi phòng đã có người giữ; khi hủy hoặc từ chối phải chọn kết cục cọc (hoàn, tịch thu, hoàn cộng phạt) và ghi lý do.
- Người ở cùng: CCCD nếu nhập phải 9 hoặc 12 số; cảnh báo khi trùng với khách khác.

6. Điện nước
- Chặn tạo hoặc duyệt kỳ tháng tương lai với chế độ thu sau (chế độ thu trước vẫn cho tháng kế tiếp). Bỏ nút "Vẫn duyệt" khi thiếu chỉ số. Đổi nhãn chia điện nước chung. Màn nhập chỉ số có nút "Ghi thay công tơ". Ô tổng hóa đơn điện lực và cảnh báo khi tổng tiền điện thu vượt.

7. Thông báo lỗi
- Mọi lỗi mới theo mẫu: điều gì sai, vì sao, bấm đâu để sửa.

CÁC QUYẾT ĐỊNH CỦA TÔI (Phi có thể đổi)
- Mặc định báo trước tăng giá 30 ngày.
- Chỉ số bàn giao lưu trên hợp đồng và điền sẵn cho bước nhận phòng.
- Chia điện nước chung giữ nguyên hành vi, chỉ đổi nhãn.
