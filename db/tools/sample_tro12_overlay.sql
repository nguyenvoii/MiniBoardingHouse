-- Bổ sung theo góp ý thầy 12/12 cho khu Bình Minh (12 phòng, 2 tầng): đủ các cách tính điện nước, xe của người ở cùng,
-- quỹ công tơ tổng tháng 12 và thông tin bên cho thuê để lập hợp đồng / nhập nhanh được ngay.
-- B104 và B206 để trống: dùng để làm "Nhập nhanh người vào ở" trực tiếp khi demo.
DECLARE @bm INT = (SELECT [property_id] FROM [properties] WHERE [property_name] = N'Khu trọ Bình Minh');
DECLARE @adm INT = (SELECT [user_id] FROM [users] WHERE [email] = 'admin@minihouse.local');

-- thông tin bên cho thuê và nội quy (hợp đồng đòi đủ mới lập được)
UPDATE [properties] SET [landlord_name] = N'Nguyễn Văn Chủ', [landlord_address] = N'18 đường số 9, phường Linh Trung, TP. Thủ Đức, TP.HCM',
       [landlord_identity_number] = '079100000001', [landlord_phone] = '0900000000',
       [house_rules] = N'Giữ yên lặng sau 22 giờ. Không nuôi thú cưng. Giữ vệ sinh khu vực chung.'
WHERE [landlord_name] IS NULL;

-- biển số chuẩn hóa cho xe đã có (cùng cách chuẩn hóa của ứng dụng: chỉ chữ và số, viết hoa)
UPDATE [tenant_vehicles] SET [plate_normalized] = UPPER(REPLACE(REPLACE(REPLACE([license_plate], '-', ''), '.', ''), ' ', ''))
WHERE [plate_normalized] IS NULL;

-- cách tính điện nước đã thỏa thuận trong hợp đồng đang hiệu lực (khu Bình Minh)
UPDATE c SET [water_mode] = 'FIXED_ROOM', [water_fixed_price] = 80000          -- B102: nước cố định theo phòng
FROM [rental_contracts] c JOIN [rooms] r ON r.[room_id] = c.[room_id]
WHERE r.[property_id] = @bm AND r.[room_code] = 'B102' AND c.[status] IN ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED');
UPDATE c SET [water_mode] = 'PER_PERSON', [water_fixed_price] = 50000          -- B103: nước cố định theo người (2 người, 2 xe)
FROM [rental_contracts] c JOIN [rooms] r ON r.[room_id] = c.[room_id]
WHERE r.[property_id] = @bm AND r.[room_code] = 'B103' AND c.[status] IN ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED');
UPDATE c SET [water_mode] = 'SHARED'                                          -- B105, B106: nước chia theo công tơ tổng
FROM [rental_contracts] c JOIN [rooms] r ON r.[room_id] = c.[room_id]
WHERE r.[property_id] = @bm AND r.[room_code] IN ('B105', 'B106') AND c.[status] IN ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED');
UPDATE c SET [electric_mode] = 'SHARED'                                       -- B201: điện chia theo công tơ tổng
FROM [rental_contracts] c JOIN [rooms] r ON r.[room_id] = c.[room_id]
WHERE r.[property_id] = @bm AND r.[room_code] = 'B201' AND c.[status] IN ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED');
UPDATE c SET [electric_mode] = 'SHARED', [water_mode] = 'SHARED'              -- B204: không có công tơ riêng nào
FROM [rental_contracts] c JOIN [rooms] r ON r.[room_id] = c.[room_id]
WHERE r.[property_id] = @bm AND r.[room_code] = 'B204' AND c.[status] IN ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED');

-- quỹ công tơ tổng tháng 12 (chia theo số người ở, mặc định của khu)
INSERT INTO [operating_expenses] ([property_id], [expense_category], [description], [amount], [expense_date], [recorded_by])
VALUES (@bm, N'Nước công tơ tổng', N'Hóa đơn nước tổng tháng 12', 600000, '2026-12-05', @adm),
       (@bm, N'Điện công tơ tổng', N'Hóa đơn điện của công tơ tổng tháng 12', 900000, '2026-12-05', @adm);

-- xe của người ở cùng: biển thứ hai của B103 là xe của người ở cùng phòng
UPDATE v SET [resident_id] = (SELECT TOP 1 x.[resident_id] FROM [room_residents] x WHERE x.[room_id] = r.[room_id] AND x.[is_active] = 1 ORDER BY x.[resident_id])
FROM [tenant_vehicles] v
JOIN [rental_contracts] c ON c.[tenant_id] = v.[tenant_id] AND c.[status] IN ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED')
JOIN [rooms] r ON r.[room_id] = c.[room_id] AND r.[property_id] = @bm AND r.[room_code] = 'B103'
WHERE v.[vehicle_id] = (SELECT MAX(w.[vehicle_id]) FROM [tenant_vehicles] w WHERE w.[tenant_id] = v.[tenant_id] AND w.[is_active] = 1);
