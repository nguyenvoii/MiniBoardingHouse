-- ============================================================================
-- PATCH TONG HOP 01 -> 34: nang cap CSDL Stayly/MiniBoardingHouse len ban moi nhat.
-- File nay SINH TU DONG bang db/tools/build_deploy_patch.py (khong sua tay).
--
-- TRUOC KHI CHAY (BAT BUOC):
--   1. SAO LUU CSDL (BACKUP DATABASE ... TO DISK = ...). Giu file .bak.
--   2. Chon DUNG CSDL cua ung dung (SSMS: o "Available Databases"; sqlcmd: tham so -d <ten CSDL>).
--      File KHONG co dong USE nen se chay vao CSDL dang chon.
--   3. Dung ung dung (hoac chay luc it nguoi dung) trong luc chay patch.
-- CACH CHAY:
--   SSMS/Azure Data Studio: mo file, chon dung CSDL, bam Execute (khong can che do SQLCMD).
--   Dong lenh: sqlcmd -S <may-chu> -d <ten-CSDL> -U <user> -P <mat-khau> -C -f 65001 -b -I -i patch_tong_hop_01_34.sql
--   (-I bat buoc: mot so chi muc co dieu kien can QUOTED_IDENTIFIER ON; -b dung ngay khi co loi)
-- AN TOAN: moi patch chay lai nhieu lan duoc; patch 23 se bao loi va dung neu mot phong dang co 2 hop dong
--   chiem phong cung luc (xu ly tay roi chay lai). Cuoi file in "DU" neu CSDL da day du, hoac liet ke muc con THIEU.
-- ============================================================================
SET NOCOUNT ON;
GO
-- ===== patch_01_users_unique.sql =====
-- ============================================================================
-- PATCH 01: cho phép nhiều user để trống email/SĐT (UNIQUE thường chỉ cho 1 NULL).
-- Dành cho DB ĐÃ TẠO TRƯỚC ĐÓ bằng group-7.sql cũ. DB mới tạo từ group-7.sql hiện tại không cần chạy.
-- Chạy lại nhiều lần vẫn an toàn.
-- ============================================================================
GO
SET QUOTED_IDENTIFIER ON;
GO

DECLARE @sql NVARCHAR(MAX) = N'';
SELECT @sql += N'ALTER TABLE [users] DROP CONSTRAINT [' + kc.name + N'];'
FROM sys.key_constraints kc
JOIN sys.index_columns ic ON ic.object_id = kc.parent_object_id AND ic.index_id = kc.unique_index_id
JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
WHERE kc.parent_object_id = OBJECT_ID(N'dbo.users') AND kc.type = 'UQ'
  AND c.name IN (N'email', N'phone_number');
EXEC sp_executesql @sql;
GO

IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = 'UX_users_email' AND object_id = OBJECT_ID(N'dbo.users'))
    CREATE UNIQUE INDEX UX_users_email ON [users] ([email]) WHERE [email] IS NOT NULL;
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = 'UX_users_phone' AND object_id = OBJECT_ID(N'dbo.users'))
    CREATE UNIQUE INDEX UX_users_phone ON [users] ([phone_number]) WHERE [phone_number] IS NOT NULL;
GO
GO
-- ===== patch_02_checkin_inspections.sql =====
-- ============================================================================
-- PATCH 02: thêm bảng checkin_inspections (UC124 Biên bản nhận phòng, entity CheckinInspection của Chi).
-- Dành cho DB ĐÃ TẠO TRƯỚC ĐÓ bằng group-7.sql cũ. DB mới tạo từ group-7.sql hiện tại đã có bảng này, không cần chạy.
-- Chạy lại nhiều lần vẫn an toàn.
-- ============================================================================
GO

IF OBJECT_ID(N'dbo.checkin_inspections', N'U') IS NULL
BEGIN
    CREATE TABLE [checkin_inspections] (
        [inspection_id] INT IDENTITY(1,1) PRIMARY KEY,
        [room_id] INT NOT NULL FOREIGN KEY REFERENCES [rooms]([room_id]),
        [tenant_id] INT NOT NULL FOREIGN KEY REFERENCES [tenants]([tenant_id]),
        [contract_id] INT NULL FOREIGN KEY REFERENCES [rental_contracts]([contract_id]),
        [checkin_date] DATE NOT NULL,
        [initial_electric_meter] INT NOT NULL,
        [initial_water_meter] INT NOT NULL,
        [key_handed_count] INT NOT NULL DEFAULT 1,
        [furnishings_condition] NVARCHAR(MAX) NULL,
        [inspection_photo_url] NVARCHAR(500) NULL,
        [notes] NVARCHAR(MAX) NULL,
        [tenant_confirmed] BIT NOT NULL DEFAULT 1,
        [inspected_by_name] NVARCHAR(100) NULL,
        [created_at] DATETIME2 NOT NULL DEFAULT GETDATE()
    );
    PRINT N'Đã tạo bảng checkin_inspections.';
END
ELSE
    PRINT N'Bảng checkin_inspections đã có, bỏ qua.';
GO
GO
-- ===== patch_03_must_change_password.sql =====
-- Mật khẩu tạm (cấp tài khoản người thuê, thêm nhân viên, cấp lại mật khẩu) bắt đổi ở lần đăng nhập đầu.
-- Chạy lại nhiều lần an toàn. Chạy 1 lần trên mỗi máy đã có DB cũ, TRƯỚC khi chạy app bản mới.
GO
IF COL_LENGTH('dbo.users', 'must_change_password') IS NULL
BEGIN
    ALTER TABLE [dbo].[users] ADD [must_change_password] BIT NOT NULL
        CONSTRAINT [DF_users_must_change_password] DEFAULT 0;
    PRINT N'Đã thêm cột users.must_change_password.';
END
ELSE
    PRINT N'Cột users.must_change_password đã có, bỏ qua.';
GO
GO
-- ===== patch_04_fee_per_contract.sql =====
-- Phòng đổi khách giữa tháng: cho phép mỗi hợp đồng có 1 bảng tính trong cùng kỳ (trước đây 1 bảng tính / phòng / kỳ).
-- Chạy lại nhiều lần an toàn. Chạy 1 lần trên mỗi máy đã có DB cũ, TRƯỚC khi chạy app bản mới.
GO
IF EXISTS (SELECT 1 FROM sys.key_constraints WHERE name = 'UQ_period_room_calculated'
           AND parent_object_id = OBJECT_ID('dbo.calculated_monthly_fees'))
BEGIN
    ALTER TABLE [dbo].[calculated_monthly_fees] DROP CONSTRAINT [UQ_period_room_calculated];
    PRINT N'Đã bỏ ràng buộc UQ_period_room_calculated.';
END
GO
IF NOT EXISTS (SELECT 1 FROM sys.key_constraints WHERE name = 'UQ_period_room_contract_calculated'
               AND parent_object_id = OBJECT_ID('dbo.calculated_monthly_fees'))
BEGIN
    ALTER TABLE [dbo].[calculated_monthly_fees] ADD CONSTRAINT [UQ_period_room_contract_calculated]
        UNIQUE ([billing_period_id], [room_id], [contract_id]);
    PRINT N'Đã thêm ràng buộc UQ_period_room_contract_calculated.';
END
ELSE
    PRINT N'Ràng buộc UQ_period_room_contract_calculated đã có, bỏ qua.';
GO
GO
-- ===== patch_05_incident_categories.sql =====
-- Nạp sẵn nhóm sự cố (INCIDENT) và nhóm thiết bị (EQUIPMENT). Trước đây không có dòng nào nên nút "Báo sự cố" của người thuê
-- luôn lỗi "Nhóm sự cố ... không tồn tại hoặc đã tắt". 7 mã INCIDENT khớp danh sách trong giao diện người thuê (me.ts).
-- Chạy lại nhiều lần an toàn (chỉ thêm mã chưa có, không sửa mã đã có). Chạy 1 lần trên mỗi máy đã có DB cũ.
GO
INSERT INTO [incident_categories] ([category_code], [category_name], [category_type], [description], [is_active])
SELECT v.code, v.name, v.type, v.descr, 1
FROM (VALUES
    ('ELECTRIC_ISSUE',  N'Điện: mất điện, chập, nhảy aptomat', 'INCIDENT',  N'Sự cố về điện trong phòng'),
    ('WATER_ISSUE',     N'Nước: yếu, rò rỉ, tắc',              'INCIDENT',  N'Sự cố về nước trong phòng'),
    ('AIR_CONDITIONER', N'Máy lạnh',                           'INCIDENT',  N'Máy lạnh không mát, chảy nước, kêu to'),
    ('DOOR_LOCK',       N'Cửa, ổ khóa',                        'INCIDENT',  N'Hỏng cửa, kẹt khóa, mất chìa'),
    ('INTERNET',        N'Mạng Internet',                      'INCIDENT',  N'Mất mạng, wifi yếu'),
    ('METER_CHECK',     N'Nghi ngờ công tơ tính sai',          'INCIDENT',  N'Đề nghị kiểm tra đồng hồ điện, nước'),
    ('OTHER_INCIDENT',  N'Sự cố khác',                         'INCIDENT',  N'Các sự cố không thuộc nhóm trên'),
    ('EQ_AIR_CONDITIONER', N'Máy lạnh (thiết bị)',             'EQUIPMENT', N'Lắp thêm hoặc dùng thêm máy lạnh'),
    ('EQ_FRIDGE',       N'Tủ lạnh',                            'EQUIPMENT', N'Lắp thêm hoặc dùng thêm tủ lạnh'),
    ('EQ_WASHER',       N'Máy giặt',                           'EQUIPMENT', N'Lắp thêm hoặc dùng thêm máy giặt'),
    ('EQ_WATER_HEATER', N'Bình nước nóng',                     'EQUIPMENT', N'Lắp thêm bình nước nóng'),
    ('EQ_OTHER',        N'Thiết bị khác',                      'EQUIPMENT', N'Thiết bị khác cần tính phụ phí')
) AS v(code, name, type, descr)
WHERE NOT EXISTS (SELECT 1 FROM [incident_categories] c WHERE c.[category_code] = v.code);
GO
GO
-- ===== patch_06_room_types.sql =====
IF OBJECT_ID(N'room_types', N'U') IS NULL
BEGIN
CREATE TABLE [room_types] (
 [room_type_id] INT IDENTITY(1,1) PRIMARY KEY,
 [property_id] INT NOT NULL FOREIGN KEY REFERENCES [properties]([property_id]) ON DELETE CASCADE,
 [type_name] NVARCHAR(100) NOT NULL,
 [description] NVARCHAR(255) NULL,
 [default_rent_price] DECIMAL(18,2) NOT NULL,
 [default_deposit_amount] DECIMAL(18,2) NOT NULL,
 CONSTRAINT [UQ_room_type_property_name] UNIQUE([property_id], [type_name])
);
END;
GO
-- ===== patch_07_assign_room_types.sql =====
-- Chạy trong cơ sở dữ liệu Stayly sau patch 06.
IF COL_LENGTH(N'dbo.rooms', N'room_type_id') IS NULL
    ALTER TABLE dbo.rooms ADD room_type_id INT NULL;

IF OBJECT_ID(N'dbo.FK_rooms_room_type', N'F') IS NULL
    ALTER TABLE dbo.rooms ADD CONSTRAINT FK_rooms_room_type
        FOREIGN KEY (room_type_id) REFERENCES dbo.room_types(room_type_id);
GO
-- ===== patch_08_standard_furnishings.sql =====
-- Chạy trong cơ sở dữ liệu Stayly.
SET XACT_ABORT ON;
BEGIN TRANSACTION;
IF OBJECT_ID(N'dbo.standard_furnishings', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.standard_furnishings (
        standard_id INT IDENTITY(1,1) PRIMARY KEY,
        item_name NVARCHAR(100) NOT NULL,
        quantity INT NOT NULL CHECK (quantity > 0),
        condition_status NVARCHAR(100) NOT NULL,
        notes NVARCHAR(500) NULL
    );
    INSERT INTO dbo.standard_furnishings (item_name, quantity, condition_status, notes) VALUES
        (N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote điều khiển chính hãng'),
        (N'Giường ngủ gỗ tự nhiên 1m6 x 2m', 1, N'Mới / Tốt', N'Khung giường chắc chắn, vạt phản phẳng'),
        (N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', N'Có ngăn kéo và chìa khóa tủ'),
        (N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', N'Có chống giật ELCB an toàn'),
        (N'Bàn ghế làm việc / học tập', 1, N'Mới / Tốt', N'Bàn gỗ chân sắt + ghế xoay êm'),
        (N'Tủ lạnh mini 90L', 1, N'Mới / Hoạt động tốt', N'Tiết kiệm điện năng');
END;
COMMIT;
GO
-- ===== patch_09_room_meter_changes.sql =====
-- Chay trong co so du lieu Stayly.
IF OBJECT_ID(N'dbo.room_meter_changes', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.room_meter_changes (
        change_id INT IDENTITY(1,1) PRIMARY KEY,
        room_id INT NOT NULL REFERENCES dbo.rooms(room_id),
        meter_kind VARCHAR(10) NOT NULL CHECK (meter_kind IN ('ELECTRIC', 'WATER')),
        installed_on DATE NOT NULL,
        serial_number NVARCHAR(80) NOT NULL,
        previous_reading INT NULL CHECK (previous_reading >= 0),
        installed_reading INT NOT NULL CHECK (installed_reading >= 0),
        CONSTRAINT UQ_room_meter_change UNIQUE (room_id, meter_kind, installed_on, serial_number)
    );
END;
GO
-- ===== patch_10_guest_booking_holds.sql =====
IF COL_LENGTH(N'dbo.booking_requests', N'guest_name') IS NULL
BEGIN
    ALTER TABLE dbo.booking_requests ALTER COLUMN tenant_id INT NULL;
    ALTER TABLE dbo.booking_requests ADD guest_name NVARCHAR(100) NULL, guest_phone VARCHAR(20) NULL, hold_until DATETIME2 NULL;
END;
IF COL_LENGTH(N'dbo.rooms', N'held_booking_id') IS NULL
    ALTER TABLE dbo.rooms ADD held_booking_id INT NULL;
IF OBJECT_ID(N'dbo.FK_rooms_held_booking', N'F') IS NULL
    ALTER TABLE dbo.rooms ADD CONSTRAINT FK_rooms_held_booking FOREIGN KEY (held_booking_id) REFERENCES dbo.booking_requests(booking_id);
GO
-- ===== patch_11_room_cleaning_status.sql =====
SET XACT_ABORT ON;
BEGIN TRANSACTION;

IF OBJECT_ID(N'dbo.CK_rooms_status', N'C') IS NULL
BEGIN
    DECLARE @legacy SYSNAME;
    SELECT @legacy = name
    FROM sys.check_constraints
    WHERE parent_object_id = OBJECT_ID(N'dbo.rooms')
      AND parent_column_id = COLUMNPROPERTY(OBJECT_ID(N'dbo.rooms'), N'status', 'ColumnId')
      AND definition LIKE N'%REPAIRING%' AND definition LIKE N'%VACANT%';

    IF @legacy IS NOT NULL
    BEGIN
        DECLARE @drop NVARCHAR(300) = N'ALTER TABLE dbo.rooms DROP CONSTRAINT ' + QUOTENAME(@legacy);
        EXEC sys.sp_executesql @drop;
    END;

    ALTER TABLE dbo.rooms WITH CHECK ADD CONSTRAINT CK_rooms_status
        CHECK (status IN ('VACANT', 'RENTED', 'REPAIRING', 'CLEANING', 'SUSPENDED'));
END;

COMMIT TRANSACTION;
GO
-- ===== patch_12_tenant_residence_dates.sql =====
SET XACT_ABORT ON;
BEGIN TRANSACTION;

IF COL_LENGTH(N'dbo.tenants', N'residence_start_date') IS NULL
    ALTER TABLE dbo.tenants ADD residence_start_date DATE NULL;
IF COL_LENGTH(N'dbo.tenants', N'residence_end_date') IS NULL
    ALTER TABLE dbo.tenants ADD residence_end_date DATE NULL;

IF OBJECT_ID(N'dbo.CK_tenants_residence_dates', N'C') IS NULL
    EXEC(N'ALTER TABLE dbo.tenants WITH CHECK ADD CONSTRAINT CK_tenants_residence_dates
        CHECK (residence_end_date IS NULL
            OR (residence_start_date IS NOT NULL AND residence_end_date >= residence_start_date))');

COMMIT TRANSACTION;
GO
-- ===== patch_13_contract_service_terms.sql =====
IF COL_LENGTH(N'dbo.rental_contracts', N'service_terms') IS NULL
    ALTER TABLE dbo.rental_contracts ADD service_terms NVARCHAR(255) NULL;
GO
-- ===== patch_14_transfer_closing_reading.sql =====
IF COL_LENGTH(N'dbo.meter_readings', N'closing_contract_id') IS NULL
    ALTER TABLE dbo.meter_readings ADD closing_contract_id INT NULL
        CONSTRAINT FK_meter_readings_closing_contract REFERENCES dbo.rental_contracts(contract_id);
GO
-- ===== patch_15_segmented_meter_readings.sql =====
SET XACT_ABORT ON;

IF NOT EXISTS (
    SELECT 1 FROM sys.key_constraints
    WHERE parent_object_id = OBJECT_ID(N'dbo.meter_readings')
      AND name = N'UQ_period_room_contract_reading'
)
BEGIN
    BEGIN TRANSACTION;
    ALTER TABLE dbo.meter_readings ADD CONSTRAINT UQ_period_room_contract_reading
        UNIQUE (period_id, room_id, closing_contract_id);
    ALTER TABLE dbo.meter_readings DROP CONSTRAINT UQ_period_room_reading;
    COMMIT TRANSACTION;
END;
GO
-- ===== patch_16_job_settings.sql =====
SET XACT_ABORT ON;

-- UC120: lich chay cua cac tac vu tu dong, chinh duoc tren giao dien (ghi de gia tri mac dinh trong cau hinh).
IF OBJECT_ID(N'dbo.job_settings', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.job_settings (
        job_name    NVARCHAR(60)  NOT NULL CONSTRAINT PK_job_settings PRIMARY KEY,
        cron        NVARCHAR(60)  NOT NULL,
        enabled     BIT           NOT NULL CONSTRAINT DF_job_settings_enabled DEFAULT 1,
        updated_by  INT           NULL,
        updated_at  DATETIME2     NOT NULL CONSTRAINT DF_job_settings_updated DEFAULT SYSDATETIME()
    );
END;
GO
-- ===== patch_17_resident_stay_info.sql =====
-- Thong tin luu tru day du cho nguoi o ghep (khong dung ten hop dong): ngay sinh, dia chi thuong tru, ngay dang ky tam tru.
-- Chay lai an toan. Chay voi -d MiniBoardingHouseDB.
SET XACT_ABORT ON;
BEGIN TRANSACTION;

IF COL_LENGTH(N'dbo.room_residents', N'date_of_birth') IS NULL
    ALTER TABLE dbo.room_residents ADD date_of_birth DATE NULL;
IF COL_LENGTH(N'dbo.room_residents', N'permanent_address') IS NULL
    ALTER TABLE dbo.room_residents ADD permanent_address NVARCHAR(255) NULL;
IF COL_LENGTH(N'dbo.room_residents', N'temp_residence_registered_on') IS NULL
    ALTER TABLE dbo.room_residents ADD temp_residence_registered_on DATE NULL;

COMMIT TRANSACTION;
GO
-- ===== patch_18_resident_id_card.sql =====
-- Anh CCCD (mat truoc / mat sau) cua nguoi o cung. Chay lai an toan. Chay voi -d MiniBoardingHouseDB.
SET XACT_ABORT ON;
BEGIN TRANSACTION;

IF COL_LENGTH(N'dbo.room_residents', N'id_front_image_url') IS NULL
    ALTER TABLE dbo.room_residents ADD id_front_image_url NVARCHAR(500) NULL;
IF COL_LENGTH(N'dbo.room_residents', N'id_back_image_url') IS NULL
    ALTER TABLE dbo.room_residents ADD id_back_image_url NVARCHAR(500) NULL;

COMMIT TRANSACTION;
GO
-- ===== patch_19_temp_residence.sql =====
SET XACT_ABORT ON;
BEGIN TRANSACTION;

IF COL_LENGTH(N'dbo.rental_contracts', N'temp_residence_registered_on') IS NULL
    ALTER TABLE dbo.rental_contracts ADD temp_residence_registered_on DATE NULL;
IF COL_LENGTH(N'dbo.rental_contracts', N'temp_residence_move_in_on') IS NULL
    ALTER TABLE dbo.rental_contracts ADD temp_residence_move_in_on DATE NULL;
IF COL_LENGTH(N'dbo.rental_contracts', N'temp_residence_exempt') IS NULL
    ALTER TABLE dbo.rental_contracts ADD temp_residence_exempt BIT NULL;
IF COL_LENGTH(N'dbo.rental_contracts', N'temp_residence_note') IS NULL
    ALTER TABLE dbo.rental_contracts ADD temp_residence_note NVARCHAR(255) NULL;
IF COL_LENGTH(N'dbo.room_residents', N'temp_residence_exempt') IS NULL
    ALTER TABLE dbo.room_residents ADD temp_residence_exempt BIT NULL;
IF COL_LENGTH(N'dbo.room_residents', N'temp_residence_note') IS NULL
    ALTER TABLE dbo.room_residents ADD temp_residence_note NVARCHAR(255) NULL;

IF COL_LENGTH(N'dbo.room_residents', N'temp_residence_move_in_on') IS NULL
    ALTER TABLE dbo.room_residents ADD temp_residence_move_in_on DATE NULL;

COMMIT TRANSACTION;
GO
-- ===== patch_20_repair_prices.sql =====
-- Chạy sau patch_05 để có nhóm sự cố cho bảng giá mẫu.
GO
SET XACT_ABORT ON;
BEGIN TRANSACTION;
IF OBJECT_ID(N'dbo.repair_prices', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.repair_prices (
        price_id INT IDENTITY(1,1) PRIMARY KEY,
        category_id INT NOT NULL REFERENCES dbo.incident_categories(category_id),
        item_name NVARCHAR(120) NOT NULL,
        unit_price DECIMAL(14,0) NOT NULL CHECK (unit_price >= 0),
        unit NVARCHAR(20) NOT NULL CHECK (unit IN (N'lần', N'cái', N'm²')),
        payer VARCHAR(10) NOT NULL CHECK (payer IN ('LANDLORD', 'TENANT')),
        is_active BIT NOT NULL DEFAULT 1
    );
    INSERT INTO dbo.repair_prices (category_id, item_name, unit_price, unit, payer)
    SELECT c.category_id, v.item_name, v.unit_price, v.unit, v.payer
    FROM (VALUES
        ('ELECTRIC_ISSUE', N'Thay bóng đèn', 30000, N'cái', 'LANDLORD'),
        ('WATER_ISSUE', N'Sửa vòi nước', 80000, N'lần', 'LANDLORD'),
        ('WATER_ISSUE', N'Thông nghẹt cống', 150000, N'lần', 'TENANT'),
        ('AIR_CONDITIONER', N'Vệ sinh máy lạnh', 150000, N'lần', 'LANDLORD'),
        ('DOOR_LOCK', N'Sửa ổ khóa', 100000, N'lần', 'LANDLORD'),
        ('OTHER_INCIDENT', N'Sơn lại tường', 45000, N'm²', 'LANDLORD')
    ) v(category_code, item_name, unit_price, unit, payer)
    JOIN dbo.incident_categories c ON c.category_code = v.category_code AND c.category_type = 'INCIDENT';
END;
IF COL_LENGTH('dbo.maintenance_requests', 'priced_items') IS NULL
    ALTER TABLE dbo.maintenance_requests ADD priced_items NVARCHAR(MAX) NULL;
COMMIT TRANSACTION;
GO
GO
-- ===== patch_21_payment_pending_cancelled.sql =====
-- Tách giao dịch đang chờ và đã đóng khỏi giao dịch thất bại và đảo tiền.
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

    IF EXISTS (
        SELECT transaction_code
        FROM dbo.payment_transactions
        WHERE transaction_code IS NOT NULL
        GROUP BY transaction_code
        HAVING COUNT(*) > 1
    )
    BEGIN
        SELECT transaction_code, COUNT(*) AS duplicate_count
        FROM dbo.payment_transactions
        WHERE transaction_code IS NOT NULL
        GROUP BY transaction_code
        HAVING COUNT(*) > 1
        ORDER BY transaction_code;
        RAISERROR(N'Có mã giao dịch trùng. Dừng patch để kiểm tra các mã đã liệt kê.', 16, 1);
    END;

    DECLARE @paymentTable INT = OBJECT_ID(N'dbo.payment_transactions', N'U');
    -- CHECK mới đánh dấu dữ liệu cũ đã được phân loại. Các lần chạy sau giữ nguyên FAILED mới.
    IF NOT EXISTS (
        SELECT 1 FROM sys.check_constraints
        WHERE parent_object_id = @paymentTable AND name = N'CK_payment_transactions_status'
    )
    BEGIN
        DECLARE @dropChecks NVARCHAR(MAX) = N'';
        SELECT @dropChecks += N'ALTER TABLE dbo.payment_transactions DROP CONSTRAINT ' + QUOTENAME(name) + N';'
        FROM sys.check_constraints
        WHERE parent_object_id = @paymentTable
            AND (parent_column_id = COLUMNPROPERTY(@paymentTable, N'status', 'ColumnId')
                OR (parent_column_id = 0 AND definition LIKE N'%[[]status[]]%'
                    AND definition LIKE N'%''SUCCESS''%' AND definition LIKE N'%''FAILED''%'
                    AND definition LIKE N'%''REVERSED''%'));
        IF @dropChecks <> N''
            EXEC sys.sp_executesql @dropChecks;

        EXEC sys.sp_executesql N'ALTER TABLE dbo.payment_transactions WITH CHECK
            ADD CONSTRAINT CK_payment_transactions_status
            CHECK ([status] IN (''SUCCESS'', ''PENDING'', ''FAILED'', ''REVERSED'', ''CANCELLED''));';

        UPDATE dbo.payment_transactions
        SET [status] = 'PENDING'
        WHERE [status] = 'FAILED' AND payment_method IN ('QR_CODE', 'GATEWAY', 'BANK_TRANSFER');

        UPDATE t
        SET [status] = 'CANCELLED'
        FROM dbo.payment_transactions AS t
        WHERE t.[status] = 'REVERSED' AND t.payment_method IN ('QR_CODE', 'GATEWAY', 'BANK_TRANSFER')
            AND t.transaction_code IS NOT NULL AND t.transaction_code <> ''
            AND EXISTS (
                SELECT 1
                FROM dbo.user_activity_logs AS l
                WHERE l.action_type = 'CANCEL_PENDING_PAYMENT'
                    -- So khớp toàn bộ mã ở vị trí ghi mã giao dịch của nhật ký cũ.
                    AND CHARINDEX(N'Dong giao dich cho ' + t.transaction_code + N' cua hoa don ', l.[description]) = 1
            );
    END;

    IF NOT EXISTS (
        SELECT 1 FROM sys.indexes
        WHERE object_id = @paymentTable AND name = N'UX_payment_transactions_code'
    )
        CREATE UNIQUE INDEX UX_payment_transactions_code
            ON dbo.payment_transactions (transaction_code) WHERE transaction_code IS NOT NULL;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;

PRINT N'Giao dịch REVERSED qua kênh chờ còn cần đối chiếu (mã giao dịch, số tiền):';
SELECT transaction_code, amount_paid
FROM dbo.payment_transactions
WHERE [status] = 'REVERSED' AND payment_method IN ('QR_CODE', 'GATEWAY', 'BANK_TRANSFER')
ORDER BY transaction_id;
GO
GO
-- ===== patch_22_receipt_contract_link.sql =====
-- Gắn phiếu thu cọc với hợp đồng.
SET XACT_ABORT ON;

BEGIN TRY
    BEGIN TRANSACTION;

    IF COL_LENGTH(N'dbo.receipt_vouchers', N'contract_id') IS NULL
        ALTER TABLE dbo.receipt_vouchers ADD contract_id INT NULL;

    -- Biên dịch sau khi cột mới đã có trong schema.
    IF NOT EXISTS (
        SELECT 1
        FROM sys.foreign_keys
        WHERE parent_object_id = OBJECT_ID(N'dbo.receipt_vouchers')
            AND name = N'FK_receipt_vouchers_contract'
    )
        EXEC sys.sp_executesql N'ALTER TABLE dbo.receipt_vouchers WITH CHECK
            ADD CONSTRAINT FK_receipt_vouchers_contract
            FOREIGN KEY (contract_id) REFERENCES dbo.rental_contracts(contract_id);';

    EXEC sys.sp_executesql N'
        UPDATE rv
        SET contract_id = c.contract_id
        FROM dbo.receipt_vouchers rv
        JOIN dbo.rental_contracts c ON rv.note LIKE N''Thu cọc hợp đồng '' + c.contract_code + N'' phòng %''
        WHERE rv.voucher_type = ''DEPOSIT'' AND rv.contract_id IS NULL;';

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO

PRINT N'Số phiếu thu cọc còn chưa gắn hợp đồng:';
SELECT COUNT(*) AS unlinked_deposit_count
FROM dbo.receipt_vouchers
WHERE voucher_type = 'DEPOSIT' AND contract_id IS NULL;
GO
GO
-- ===== patch_23_room_one_live_contract.sql =====
-- Mỗi phòng chỉ có một hợp đồng đang chiếm phòng.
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

    DECLARE @duplicateRooms TABLE (room_id INT, contract_count INT);

    -- Giữ dữ liệu ổn định từ lúc kiểm tra trùng đến khi tạo chỉ mục.
    INSERT INTO @duplicateRooms (room_id, contract_count)
    SELECT room_id, COUNT(*)
    FROM dbo.rental_contracts WITH (TABLOCKX, HOLDLOCK)
    WHERE [status] IN ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED')
    GROUP BY room_id
    HAVING COUNT(*) > 1;

    IF EXISTS (SELECT 1 FROM @duplicateRooms)
    BEGIN
        SELECT room_id, contract_count FROM @duplicateRooms ORDER BY room_id;
        RAISERROR(N'Có phòng có nhiều hơn một hợp đồng đang chiếm phòng. Xem danh sách room_id ở trên.', 16, 1);
    END;

    IF NOT EXISTS (
        SELECT 1 FROM sys.indexes
        WHERE object_id = OBJECT_ID(N'dbo.rental_contracts') AND name = N'UX_rental_contracts_room_occupying'
    )
        CREATE UNIQUE INDEX UX_rental_contracts_room_occupying
            ON dbo.rental_contracts (room_id)
            WHERE [status] IN ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED');

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
GO
-- ===== patch_24_contract_workflow.sql =====
-- Thêm cấu trúc vòng đời hợp đồng hai bên và ghi nhận chữ ký cho hợp đồng cũ.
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

    IF COL_LENGTH(N'dbo.rental_contracts', N'handover_date') IS NULL
        ALTER TABLE dbo.rental_contracts ADD handover_date DATE NULL;
    IF COL_LENGTH(N'dbo.rental_contracts', N'actual_end_date') IS NULL
        ALTER TABLE dbo.rental_contracts ADD actual_end_date DATE NULL;
    IF COL_LENGTH(N'dbo.rental_contracts', N'payment_method') IS NULL
        ALTER TABLE dbo.rental_contracts ADD payment_method VARCHAR(20) NULL
            CONSTRAINT CK_rental_contracts_payment_method CHECK (payment_method IN ('TRANSFER', 'CASH', 'BOTH'));

    IF COL_LENGTH(N'dbo.properties', N'landlord_name') IS NULL
        ALTER TABLE dbo.properties ADD landlord_name NVARCHAR(100) NULL;
    IF COL_LENGTH(N'dbo.properties', N'landlord_address') IS NULL
        ALTER TABLE dbo.properties ADD landlord_address NVARCHAR(255) NULL;
    IF COL_LENGTH(N'dbo.properties', N'landlord_identity_number') IS NULL
        ALTER TABLE dbo.properties ADD landlord_identity_number VARCHAR(20) NULL;
    IF COL_LENGTH(N'dbo.properties', N'landlord_phone') IS NULL
        ALTER TABLE dbo.properties ADD landlord_phone VARCHAR(20) NULL;
    IF COL_LENGTH(N'dbo.properties', N'house_rules') IS NULL
        ALTER TABLE dbo.properties ADD house_rules NVARCHAR(MAX) NULL;

    IF OBJECT_ID(N'dbo.contract_versions', N'U') IS NULL
        CREATE TABLE dbo.contract_versions (
            version_id INT IDENTITY(1,1) PRIMARY KEY,
            contract_id INT NOT NULL FOREIGN KEY REFERENCES dbo.rental_contracts (contract_id),
            version_no INT NOT NULL,
            content_snapshot NVARCHAR(MAX) NOT NULL,
            created_by INT NULL FOREIGN KEY REFERENCES dbo.users (user_id),
            created_at DATETIME2 NOT NULL DEFAULT GETDATE(),
            reason NVARCHAR(255) NULL,
            CONSTRAINT UQ_contract_versions_contract_version UNIQUE (contract_id, version_no)
        );

    IF OBJECT_ID(N'dbo.contract_signatures', N'U') IS NULL
        CREATE TABLE dbo.contract_signatures (
            signature_id INT IDENTITY(1,1) PRIMARY KEY,
            contract_id INT NOT NULL FOREIGN KEY REFERENCES dbo.rental_contracts (contract_id),
            version_no INT NOT NULL,
            addendum_id INT NULL,
            party VARCHAR(10) NOT NULL CONSTRAINT CK_contract_signatures_party CHECK (party IN ('TENANT', 'LANDLORD')),
            signer_user_id INT NULL FOREIGN KEY REFERENCES dbo.users (user_id),
            signed_at DATETIME2 NOT NULL DEFAULT GETDATE(),
            ip VARCHAR(45) NULL,
            signature_url NVARCHAR(500) NULL,
            method VARCHAR(10) NOT NULL CONSTRAINT CK_contract_signatures_method CHECK (method IN ('REMOTE', 'IN_PERSON', 'LEGACY')),
            witness_user_id INT NULL FOREIGN KEY REFERENCES dbo.users (user_id),
            CONSTRAINT UQ_contract_signatures_contract_version_addendum_party
                UNIQUE (contract_id, version_no, addendum_id, party)
        );

    IF OBJECT_ID(N'dbo.contract_change_requests', N'U') IS NULL
        CREATE TABLE dbo.contract_change_requests (
            request_id INT IDENTITY(1,1) PRIMARY KEY,
            contract_id INT NOT NULL FOREIGN KEY REFERENCES dbo.rental_contracts (contract_id),
            version_no INT NOT NULL,
            requested_by INT NOT NULL FOREIGN KEY REFERENCES dbo.users (user_id),
            clause_text NVARCHAR(1000) NOT NULL,
            reason NVARCHAR(500) NOT NULL,
            status VARCHAR(10) NOT NULL CONSTRAINT CK_contract_change_requests_status CHECK (status IN ('OPEN', 'RESOLVED')),
            resolved_in_version_no INT NULL,
            created_at DATETIME2 NOT NULL DEFAULT GETDATE(),
            resolved_at DATETIME2 NULL
        );

    DROP INDEX IF EXISTS UX_rental_contracts_room_occupying ON dbo.rental_contracts;

    DECLARE @contractTable INT = OBJECT_ID(N'dbo.rental_contracts', N'U');
    IF NOT EXISTS (
        SELECT 1 FROM sys.check_constraints
        WHERE parent_object_id = @contractTable AND name = N'CK_rental_contracts_status'
    )
    BEGIN
        DECLARE @dropChecks NVARCHAR(MAX) = N'';
        SELECT @dropChecks += N'ALTER TABLE dbo.rental_contracts DROP CONSTRAINT ' + QUOTENAME(name) + N';'
        FROM sys.check_constraints
        WHERE parent_object_id = @contractTable
            AND (parent_column_id = COLUMNPROPERTY(@contractTable, N'status', 'ColumnId')
                OR (parent_column_id = 0 AND definition LIKE N'%[[]status[]]%'
                    AND definition LIKE N'%''ACTIVE''%' AND definition LIKE N'%''EXPIRED''%'
                    AND definition LIKE N'%''TERMINATED''%'));
        IF @dropChecks <> N''
            EXEC sys.sp_executesql @dropChecks;

        -- PENDING_LANDLORD_SIGN có 21 ký tự và COL_LENGTH trả số byte.
        IF COL_LENGTH(N'dbo.rental_contracts', N'status') < 42
            ALTER TABLE dbo.rental_contracts ALTER COLUMN [status] NVARCHAR(21) NOT NULL;

        EXEC sys.sp_executesql N'ALTER TABLE dbo.rental_contracts WITH CHECK
            ADD CONSTRAINT CK_rental_contracts_status
            CHECK ([status] IN (''DRAFT'', ''PENDING_TENANT_SIGN'', ''CHANGE_REQUESTED'', ''PENDING_LANDLORD_SIGN'',
                ''ACTIVE'', ''EXPIRING_SOON'', ''EXPIRED'', ''TERMINATED'', ''CANCELLED''));';
    END;

    CREATE UNIQUE INDEX UX_rental_contracts_room_occupying ON dbo.rental_contracts (room_id)
        WHERE [status] IN ('DRAFT', 'PENDING_TENANT_SIGN', 'CHANGE_REQUESTED', 'PENDING_LANDLORD_SIGN',
            'ACTIVE', 'EXPIRING_SOON', 'EXPIRED');

    -- BEGIN LEGACY BACKFILL
    DECLARE @legacyContracts TABLE (contract_id INT PRIMARY KEY);

    INSERT INTO dbo.contract_versions (contract_id, version_no, content_snapshot, created_at, reason)
    OUTPUT inserted.contract_id INTO @legacyContracts (contract_id)
    SELECT c.contract_id, 1,
        CONCAT(N'Hợp đồng ', c.contract_code, N', phòng số ', c.room_id, N', khách thuê số ', c.tenant_id,
            N', thời hạn ', CONVERT(CHAR(10), c.start_date, 23), N' đến ', CONVERT(CHAR(10), c.end_date, 23),
            N', giá thuê ', c.monthly_rent_price, N' đồng/tháng, tiền cọc ', c.deposit_amount, N' đồng.'),
        c.created_at, N'Dữ liệu cũ'
    FROM dbo.rental_contracts AS c
    WHERE c.[status] IN ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED', 'TERMINATED')
        AND NOT EXISTS (
            SELECT 1 FROM dbo.contract_versions AS v WITH (UPDLOCK, HOLDLOCK)
            WHERE v.contract_id = c.contract_id
        );

    INSERT INTO dbo.contract_signatures (contract_id, version_no, party, signed_at, signature_url, method)
    SELECT c.contract_id, 1, p.party, c.created_at,
        CASE WHEN p.party = 'TENANT' THEN c.digital_signature_url END, 'LEGACY'
    FROM @legacyContracts AS l
    JOIN dbo.rental_contracts AS c ON c.contract_id = l.contract_id
    CROSS JOIN (VALUES ('TENANT'), ('LANDLORD')) AS p(party);
    -- END LEGACY BACKFILL

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
GO
-- ===== patch_25_contract_addenda.sql =====
-- Phụ lục gia hạn, đổi giá hoặc ghi chú có chữ ký hai bên.
SET XACT_ABORT ON;
BEGIN TRANSACTION;

IF OBJECT_ID(N'dbo.contract_addenda', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.contract_addenda (
        addendum_id INT IDENTITY(1,1) PRIMARY KEY,
        contract_id INT NOT NULL CONSTRAINT FK_contract_addenda_contract REFERENCES dbo.rental_contracts(contract_id),
        addendum_no INT NOT NULL,
        [type] VARCHAR(10) NOT NULL CONSTRAINT CK_contract_addenda_type CHECK ([type] IN ('EXTENSION', 'PRICE', 'OTHER')),
        new_end_date DATE NULL,
        new_monthly_rent DECIMAL(18,2) NULL,
        effective_from DATE NULL,
        note NVARCHAR(500) NULL,
        [status] VARCHAR(25) NOT NULL CONSTRAINT CK_contract_addenda_status CHECK ([status] IN (
            'DRAFT', 'PENDING_TENANT_SIGN', 'PENDING_LANDLORD_SIGN', 'SIGNED', 'CANCELLED')),
        created_by INT NULL CONSTRAINT FK_contract_addenda_created_by REFERENCES dbo.users(user_id),
        created_at DATETIME2 NOT NULL DEFAULT GETDATE(),
        signed_at DATETIME2 NULL,
        CONSTRAINT UQ_contract_addenda_contract_no UNIQUE (contract_id, addendum_no)
    );
END;

IF NOT EXISTS (
    SELECT 1 FROM sys.foreign_keys
    WHERE parent_object_id = OBJECT_ID(N'dbo.contract_signatures') AND name = N'FK_contract_signatures_addendum'
)
BEGIN
    ALTER TABLE dbo.contract_signatures WITH CHECK ADD CONSTRAINT FK_contract_signatures_addendum
        FOREIGN KEY (addendum_id) REFERENCES dbo.contract_addenda(addendum_id);
END;

COMMIT;
GO
-- ===== patch_26_repair_charge.sql =====
-- Ghi nhận bên chịu phí sửa chữa và liên kết yêu cầu với dòng tính tiền.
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

    DECLARE @maintenanceTable INT = OBJECT_ID(N'dbo.maintenance_requests', N'U');
    IF NOT EXISTS (
        SELECT 1 FROM sys.check_constraints
        WHERE parent_object_id = @maintenanceTable AND name = N'CK_maintenance_requests_status'
    )
    BEGIN
        DECLARE @dropChecks NVARCHAR(MAX) = (
            SELECT N'ALTER TABLE dbo.maintenance_requests DROP CONSTRAINT ' + QUOTENAME(name) + N';'
            FROM sys.check_constraints
            WHERE parent_object_id = @maintenanceTable
                AND (parent_column_id = COLUMNPROPERTY(@maintenanceTable, N'status', 'ColumnId')
                    OR (parent_column_id = 0 AND definition LIKE N'%[[]status[]]%'
                        AND definition LIKE N'%''OPEN''%' AND definition LIKE N'%''ASSIGNED''%'
                        AND definition LIKE N'%''IN_PROGRESS''%' AND definition LIKE N'%''RESOLVED''%'
                        AND definition LIKE N'%''CLOSED''%'))
            FOR XML PATH(''), TYPE
        ).value('.', 'NVARCHAR(MAX)');
        IF @dropChecks <> N''
            EXEC sys.sp_executesql @dropChecks;

        EXEC sys.sp_executesql N'ALTER TABLE dbo.maintenance_requests WITH CHECK
            ADD CONSTRAINT CK_maintenance_requests_status
            CHECK ([status] IN (''OPEN'', ''ASSIGNED'', ''IN_PROGRESS'', ''RESOLVED'', ''CLOSED'', ''REJECTED''));';
    END;

    IF COL_LENGTH(N'dbo.maintenance_requests', N'charge_to') IS NULL
        ALTER TABLE dbo.maintenance_requests ADD charge_to VARCHAR(10) NOT NULL DEFAULT 'UNDECIDED'
            CONSTRAINT CK_maintenance_requests_charge_to CHECK (charge_to IN ('LANDLORD', 'TENANT', 'UNDECIDED'));
    IF COL_LENGTH(N'dbo.maintenance_requests', N'charge_reason') IS NULL
        ALTER TABLE dbo.maintenance_requests ADD charge_reason NVARCHAR(255) NULL;
    IF COL_LENGTH(N'dbo.maintenance_requests', N'charge_confirmed_by') IS NULL
        ALTER TABLE dbo.maintenance_requests ADD charge_confirmed_by INT NULL
            CONSTRAINT FK_maintenance_requests_charge_confirmed_by REFERENCES dbo.users(user_id);
    IF COL_LENGTH(N'dbo.maintenance_requests', N'charge_confirmed_at') IS NULL
        ALTER TABLE dbo.maintenance_requests ADD charge_confirmed_at DATETIME2 NULL;
    IF COL_LENGTH(N'dbo.maintenance_requests', N'reject_reason') IS NULL
        ALTER TABLE dbo.maintenance_requests ADD reject_reason NVARCHAR(255) NULL;

    IF COL_LENGTH(N'dbo.fee_item_details', N'source_request_id') IS NULL
        ALTER TABLE dbo.fee_item_details ADD source_request_id INT NULL;

    DECLARE @feeItemTable INT = OBJECT_ID(N'dbo.fee_item_details', N'U');
    IF NOT EXISTS (
        SELECT 1 FROM sys.foreign_keys
        WHERE parent_object_id = @feeItemTable AND name = N'FK_fee_item_details_source_request'
    )
        EXEC sys.sp_executesql N'ALTER TABLE dbo.fee_item_details WITH CHECK
            ADD CONSTRAINT FK_fee_item_details_source_request FOREIGN KEY (source_request_id)
            REFERENCES dbo.maintenance_requests(request_id) ON DELETE NO ACTION;';

    IF NOT EXISTS (
        SELECT 1 FROM sys.indexes
        WHERE object_id = @feeItemTable AND name = N'UX_fee_item_source_request'
    )
        EXEC sys.sp_executesql N'CREATE UNIQUE INDEX UX_fee_item_source_request
            ON dbo.fee_item_details (source_request_id) WHERE source_request_id IS NOT NULL;';

    -- BEGIN REPAIR TERMS BACKFILL
    UPDATE dbo.contract_templates
    SET terms_content = terms_content + NCHAR(13) + NCHAR(10)
        + N'Chi phí sửa chữa: hư hỏng do hao mòn tự nhiên hoặc thiết bị cũ thì bên cho thuê chịu; hư hỏng do bên thuê gây ra thì bên thuê chịu. Khoản bên thuê chịu được bên cho thuê xác nhận rồi cộng vào hóa đơn tháng.'
    WHERE is_default = 1
        AND terms_content COLLATE Latin1_General_100_CI_AS NOT LIKE N'%chi phí sửa chữa%';
    -- END REPAIR TERMS BACKFILL

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
GO
-- ===== patch_27_signed_scans.sql =====
-- Lưu bản ký tay của phiếu thu và thêm phương thức ký giấy cho hợp đồng.
SET XACT_ABORT ON;
SET QUOTED_IDENTIFIER ON;
GO

BEGIN TRY
    BEGIN TRANSACTION;

    IF OBJECT_ID(N'dbo.invoice_scans', N'U') IS NULL
        CREATE TABLE dbo.invoice_scans (
            scan_id INT IDENTITY(1,1) PRIMARY KEY,
            invoice_id INT NOT NULL CONSTRAINT FK_invoice_scans_invoice REFERENCES dbo.invoices(invoice_id),
            file_url NVARCHAR(255) NOT NULL,
            original_name NVARCHAR(120) NULL,
            uploaded_by INT NOT NULL CONSTRAINT FK_invoice_scans_uploader REFERENCES dbo.users(user_id),
            uploaded_at DATETIME2 NOT NULL DEFAULT SYSDATETIME(),
            note NVARCHAR(255) NULL
        );

    IF NOT EXISTS (
        SELECT 1 FROM sys.indexes
        WHERE object_id = OBJECT_ID(N'dbo.invoice_scans') AND name = N'IX_invoice_scans_invoice'
    )
        EXEC sys.sp_executesql N'CREATE INDEX IX_invoice_scans_invoice ON dbo.invoice_scans (invoice_id);';

    IF NOT EXISTS (
        SELECT 1 FROM sys.check_constraints
        WHERE parent_object_id = OBJECT_ID(N'dbo.contract_signatures')
            AND name = N'CK_contract_signatures_method' AND definition LIKE N'%''PAPER''%'
            AND is_disabled = 0 AND is_not_trusted = 0
    )
    BEGIN
        IF OBJECT_ID(N'dbo.CK_contract_signatures_method', N'C') IS NOT NULL
            ALTER TABLE dbo.contract_signatures DROP CONSTRAINT CK_contract_signatures_method;
        EXEC sys.sp_executesql N'ALTER TABLE dbo.contract_signatures WITH CHECK ADD CONSTRAINT CK_contract_signatures_method
            CHECK (method IN (''REMOTE'', ''IN_PERSON'', ''LEGACY'', ''PAPER''));';
    END;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
GO
-- ===== patch_28_contract_charges.sql =====
-- Khoản phát sinh một lần theo hợp đồng.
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

    IF OBJECT_ID(N'dbo.contract_charges', N'U') IS NULL
    BEGIN
        CREATE TABLE dbo.contract_charges (
            charge_id INT IDENTITY(1,1) PRIMARY KEY,
            contract_id INT NOT NULL CONSTRAINT FK_contract_charges_contract REFERENCES dbo.rental_contracts(contract_id),
            charge_type VARCHAR(20) NOT NULL CONSTRAINT CK_contract_charges_type
                CHECK (charge_type IN ('DAMAGE', 'LOST_ITEM', 'CLEANING', 'OTHER', 'DISCOUNT')),
            description NVARCHAR(200) NOT NULL,
            amount DECIMAL(18,2) NOT NULL CONSTRAINT CK_contract_charges_amount CHECK (amount > 0),
            note NVARCHAR(255) NULL,
            status VARCHAR(12) NOT NULL CONSTRAINT DF_contract_charges_status DEFAULT 'PENDING'
                CONSTRAINT CK_contract_charges_status CHECK (status IN ('PENDING', 'BILLED', 'CANCELLED')),
            created_by INT NOT NULL CONSTRAINT FK_contract_charges_created_by REFERENCES dbo.users(user_id),
            created_at DATETIME2 NOT NULL CONSTRAINT DF_contract_charges_created_at DEFAULT SYSDATETIME(),
            cancelled_by INT NULL CONSTRAINT FK_contract_charges_cancelled_by REFERENCES dbo.users(user_id),
            cancelled_at DATETIME2 NULL,
            cancel_reason NVARCHAR(255) NULL
        );
    END;

    IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = OBJECT_ID(N'dbo.contract_charges')
                   AND name = N'IX_contract_charges_contract')
        CREATE INDEX IX_contract_charges_contract ON dbo.contract_charges (contract_id, status, charge_id);

    -- Giữ đủ 200 ký tự mô tả và tiền tố trên phiếu đã phát hành.
    IF COL_LENGTH(N'dbo.fee_item_details', N'item_name') < 440
        ALTER TABLE dbo.fee_item_details ALTER COLUMN item_name NVARCHAR(220) NOT NULL;

    IF COL_LENGTH(N'dbo.fee_item_details', N'source_charge_id') IS NULL
        ALTER TABLE dbo.fee_item_details ADD source_charge_id INT NULL;

    DECLARE @feeItemTable INT = OBJECT_ID(N'dbo.fee_item_details', N'U');
    IF NOT EXISTS (SELECT 1 FROM sys.foreign_keys WHERE parent_object_id = @feeItemTable
                   AND name = N'FK_fee_item_details_source_charge')
        EXEC sys.sp_executesql N'ALTER TABLE dbo.fee_item_details WITH CHECK
            ADD CONSTRAINT FK_fee_item_details_source_charge FOREIGN KEY (source_charge_id)
            REFERENCES dbo.contract_charges(charge_id);';

    IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = @feeItemTable
                   AND name = N'UX_fee_item_source_charge')
        EXEC sys.sp_executesql N'CREATE UNIQUE INDEX UX_fee_item_source_charge
            ON dbo.fee_item_details (source_charge_id) WHERE source_charge_id IS NOT NULL;';

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
GO
-- ===== patch_29_rent_billing_mode.sql =====
-- Cách thu tiền phòng, kỳ đã tính và số tiền đã chốt khi hoàn cọc.
SET XACT_ABORT ON;
SET QUOTED_IDENTIFIER ON;
GO

BEGIN TRY
    BEGIN TRANSACTION;

    IF COL_LENGTH(N'dbo.properties', N'rent_billing_mode') IS NULL
        ALTER TABLE dbo.properties ADD rent_billing_mode VARCHAR(10) NOT NULL
            CONSTRAINT DF_properties_rent_billing_mode DEFAULT 'ARREARS'
            CONSTRAINT CK_properties_rent_billing_mode CHECK (rent_billing_mode IN ('ARREARS','ADVANCE'));
    IF COL_LENGTH(N'dbo.properties', N'refund_unused_rent') IS NULL
        ALTER TABLE dbo.properties ADD refund_unused_rent BIT NOT NULL
            CONSTRAINT DF_properties_refund_unused_rent DEFAULT 1;
    IF COL_LENGTH(N'dbo.monthly_billing_periods', N'rent_billing_mode') IS NULL
        ALTER TABLE dbo.monthly_billing_periods ADD rent_billing_mode VARCHAR(10) NOT NULL
            CONSTRAINT DF_monthly_billing_periods_rent_billing_mode DEFAULT 'ARREARS'
            CONSTRAINT CK_monthly_billing_periods_rent_billing_mode CHECK (rent_billing_mode IN ('ARREARS','ADVANCE'));
    IF COL_LENGTH(N'dbo.fee_item_details', N'meter_reading_id') IS NULL
        ALTER TABLE dbo.fee_item_details ADD meter_reading_id INT NULL;
    IF COL_LENGTH(N'dbo.deposit_refund_vouchers', N'unused_rent_credit') IS NULL
        ALTER TABLE dbo.deposit_refund_vouchers ADD unused_rent_credit DECIMAL(18,2) NULL;
    IF COL_LENGTH(N'dbo.deposit_refund_vouchers', N'unused_rent_days') IS NULL
        ALTER TABLE dbo.deposit_refund_vouchers ADD unused_rent_days INT NULL;
    IF COL_LENGTH(N'dbo.deposit_refund_vouchers', N'final_electric_amount') IS NULL
        ALTER TABLE dbo.deposit_refund_vouchers ADD final_electric_amount DECIMAL(18,2) NULL;
    IF COL_LENGTH(N'dbo.deposit_refund_vouchers', N'final_water_amount') IS NULL
        ALTER TABLE dbo.deposit_refund_vouchers ADD final_water_amount DECIMAL(18,2) NULL;
    IF COL_LENGTH(N'dbo.deposit_refund_vouchers', N'utility_from_date') IS NULL
        ALTER TABLE dbo.deposit_refund_vouchers ADD utility_from_date DATE NULL;
    IF COL_LENGTH(N'dbo.deposit_refund_vouchers', N'utility_to_date') IS NULL
        ALTER TABLE dbo.deposit_refund_vouchers ADD utility_to_date DATE NULL;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
GO
-- ===== patch_30_short_stay.sql =====
-- Khách lưu trú ngắn hạn (dưới 30 ngày) và ngày nhắc đăng ký tạm trú của hợp đồng.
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

    -- Khách ghé ngắn ngày (bạn bè qua ở): không tính vào số người ở và không tính tiền dịch vụ theo đầu người.
    IF OBJECT_ID(N'dbo.short_stay_guests', N'U') IS NULL
    BEGIN
        CREATE TABLE dbo.short_stay_guests (
            guest_id INT IDENTITY(1,1) PRIMARY KEY,
            room_id INT NOT NULL CONSTRAINT FK_short_stay_guests_room REFERENCES dbo.rooms(room_id),
            contract_id INT NOT NULL CONSTRAINT FK_short_stay_guests_contract REFERENCES dbo.rental_contracts(contract_id),
            full_name NVARCHAR(100) NOT NULL,
            identity_number VARCHAR(12) NOT NULL CONSTRAINT CK_short_stay_guests_identity
                CHECK (identity_number NOT LIKE '%[^0-9]%' AND LEN(identity_number) BETWEEN 9 AND 12),
            phone_number VARCHAR(20) NULL,
            arrival_date DATE NOT NULL,
            departure_date DATE NOT NULL,
            source VARCHAR(10) NOT NULL CONSTRAINT CK_short_stay_guests_source CHECK (source IN ('STAFF', 'TENANT')),
            created_by_user INT NULL CONSTRAINT FK_short_stay_guests_user REFERENCES dbo.users(user_id),
            created_by_tenant INT NULL CONSTRAINT FK_short_stay_guests_tenant REFERENCES dbo.tenants(tenant_id),
            created_at DATETIME2 NOT NULL CONSTRAINT DF_short_stay_guests_created_at DEFAULT SYSDATETIME(),
            notified_on DATE NULL,
            notified_note NVARCHAR(255) NULL,
            notified_by INT NULL CONSTRAINT FK_short_stay_guests_notified_by REFERENCES dbo.users(user_id),
            cancelled_at DATETIME2 NULL,
            cancel_reason NVARCHAR(255) NULL,
            CONSTRAINT CK_short_stay_guests_dates CHECK (departure_date >= arrival_date
                AND DATEDIFF(DAY, arrival_date, departure_date) <= 29)
        );
    END;

    IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = OBJECT_ID(N'dbo.short_stay_guests')
                   AND name = N'IX_short_stay_guests_room')
        CREATE INDEX IX_short_stay_guests_room ON dbo.short_stay_guests (room_id, departure_date);

    IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = OBJECT_ID(N'dbo.short_stay_guests')
                   AND name = N'IX_short_stay_guests_notice')
        EXEC sys.sp_executesql N'CREATE INDEX IX_short_stay_guests_notice
            ON dbo.short_stay_guests (notified_on, departure_date) WHERE cancelled_at IS NULL;';

    -- Ngày chủ trọ đã nhắc người thuê tự đăng ký tạm trú (tự ghi khi người thuê ký hợp đồng, hoặc khi bấm Nhắc).
    IF COL_LENGTH(N'dbo.rental_contracts', N'residence_reminded_on') IS NULL
        ALTER TABLE dbo.rental_contracts ADD residence_reminded_on DATE NULL;

    -- BEGIN RESIDENCE TERMS BACKFILL
    UPDATE dbo.contract_templates
    SET terms_content = terms_content + NCHAR(13) + NCHAR(10)
        + N'Đăng ký tạm trú: bên thuê tự đăng ký tạm trú với cơ quan công an nơi ở theo Luật Cư trú trong thời hạn 30 ngày kể từ ngày đến ở và báo lại cho bên cho thuê khi đã đăng ký. Bạn bè, người thân ở ngắn hạn dưới 30 ngày phải được báo cho bên cho thuê để thông báo lưu trú.'
    WHERE is_default = 1
        AND terms_content COLLATE Latin1_General_100_CI_AS NOT LIKE N'%đăng ký tạm trú%';
    -- END RESIDENCE TERMS BACKFILL

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
GO
-- ===== patch_31_default_utility_terms.sql =====
-- Điều khoản điện nước mặc định của khu trọ: hợp đồng mới tự điền, vẫn sửa được từng hợp đồng.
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

    IF COL_LENGTH(N'dbo.properties', N'default_electric_terms') IS NULL
        ALTER TABLE dbo.properties ADD default_electric_terms NVARCHAR(255) NULL;
    IF COL_LENGTH(N'dbo.properties', N'default_water_terms') IS NULL
        ALTER TABLE dbo.properties ADD default_water_terms NVARCHAR(255) NULL;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
GO
-- ===== patch_32_contract_utility_prices.sql =====
-- Hợp đồng ghi đơn giá điện nước, số ngày báo trước khi tăng giá, chỉ số bàn giao; phụ lục đổi giá điện nước;
-- kết cục tiền cọc giữ chỗ; tổng hóa đơn điện lực của kỳ tính tiền. Chạy lại an toàn nhiều lần.
-- Hợp đồng đã có giữ nguyên: cột đơn giá để trống thì tính tiền theo bảng giá của khu như trước.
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

    -- Hợp đồng
    IF COL_LENGTH(N'dbo.rental_contracts', N'electric_unit_price') IS NULL
        ALTER TABLE dbo.rental_contracts ADD electric_unit_price DECIMAL(18,2) NULL;
    IF COL_LENGTH(N'dbo.rental_contracts', N'water_unit_price') IS NULL
        ALTER TABLE dbo.rental_contracts ADD water_unit_price DECIMAL(18,2) NULL;
    IF COL_LENGTH(N'dbo.rental_contracts', N'rent_increase_notice_days') IS NULL
        ALTER TABLE dbo.rental_contracts ADD rent_increase_notice_days INT NOT NULL
            CONSTRAINT DF_rental_contracts_notice_days DEFAULT 30;
    IF COL_LENGTH(N'dbo.rental_contracts', N'handover_electric_meter') IS NULL
        ALTER TABLE dbo.rental_contracts ADD handover_electric_meter INT NULL;
    IF COL_LENGTH(N'dbo.rental_contracts', N'handover_water_meter') IS NULL
        ALTER TABLE dbo.rental_contracts ADD handover_water_meter INT NULL;

    -- Phụ lục đổi giá có thể kèm giá điện nước mới
    IF COL_LENGTH(N'dbo.contract_addenda', N'new_electric_price') IS NULL
        ALTER TABLE dbo.contract_addenda ADD new_electric_price DECIMAL(18,2) NULL;
    IF COL_LENGTH(N'dbo.contract_addenda', N'new_water_price') IS NULL
        ALTER TABLE dbo.contract_addenda ADD new_water_price DECIMAL(18,2) NULL;

    -- Kết cục tiền cọc khi hủy hoặc từ chối giữ chỗ
    IF COL_LENGTH(N'dbo.booking_requests', N'deposit_outcome') IS NULL
        ALTER TABLE dbo.booking_requests ADD deposit_outcome VARCHAR(25) NULL;
    IF COL_LENGTH(N'dbo.booking_requests', N'deposit_outcome_note') IS NULL
        ALTER TABLE dbo.booking_requests ADD deposit_outcome_note NVARCHAR(255) NULL;
    IF COL_LENGTH(N'dbo.booking_requests', N'deposit_outcome_at') IS NULL
        ALTER TABLE dbo.booking_requests ADD deposit_outcome_at DATETIME2 NULL;

    -- Tổng tiền trên hóa đơn của điện lực trong kỳ (tùy chọn, để đối chiếu với tiền điện đã thu)
    IF COL_LENGTH(N'dbo.monthly_billing_periods', N'utility_provider_bill') IS NULL
        ALTER TABLE dbo.monthly_billing_periods ADD utility_provider_bill DECIMAL(18,2) NULL;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO

-- Ràng buộc đặt sau khi cột đã tồn tại (batch riêng để tên cột được biên dịch lại)
IF NOT EXISTS (SELECT 1 FROM sys.check_constraints WHERE name = N'CK_rental_contracts_utility_prices')
    ALTER TABLE dbo.rental_contracts ADD CONSTRAINT CK_rental_contracts_utility_prices CHECK (
        (electric_unit_price IS NULL OR electric_unit_price > 0)
        AND (water_unit_price IS NULL OR water_unit_price > 0)
        AND rent_increase_notice_days BETWEEN 0 AND 365
        AND (handover_electric_meter IS NULL OR handover_electric_meter >= 0)
        AND (handover_water_meter IS NULL OR handover_water_meter >= 0));
GO
IF NOT EXISTS (SELECT 1 FROM sys.check_constraints WHERE name = N'CK_booking_requests_deposit_outcome')
    ALTER TABLE dbo.booking_requests ADD CONSTRAINT CK_booking_requests_deposit_outcome CHECK (
        deposit_outcome IS NULL OR deposit_outcome IN ('REFUNDED', 'FORFEITED', 'REFUNDED_WITH_PENALTY'));
GO
GO
-- ===== patch_33_contract_template_9_dieu.sql =====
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
GO
-- ===== patch_34_utility_modes_moved_in_plate.sql =====
-- Cách tính điện nước theo khu/phòng, hợp đồng chụp lại cách tính, ngày vào ở thực tế, biển số chuẩn hóa, xe của người ở cùng.
-- Chạy lại an toàn nhiều lần. Hợp đồng đã có nhận 'BY_METER' nên số tiền phải thu không đổi.
-- Biển số trùng sau chuẩn hóa: patch DỪNG và liệt kê cặp trùng, không tự gộp. Dịch vụ tên Điện/Nước chỉ được liệt kê.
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

    -- Hợp đồng: ngày vào ở thực tế (khác handover_date là ngày lập biên bản bàn giao) và cách tính điện nước đã thỏa thuận
    IF COL_LENGTH(N'dbo.rental_contracts', N'moved_in_on') IS NULL
        ALTER TABLE dbo.rental_contracts ADD moved_in_on DATE NULL;
    IF COL_LENGTH(N'dbo.rental_contracts', N'electric_mode') IS NULL
        ALTER TABLE dbo.rental_contracts ADD electric_mode VARCHAR(12) NOT NULL
            CONSTRAINT DF_rental_contracts_electric_mode DEFAULT 'BY_METER'
            CONSTRAINT CK_rental_contracts_electric_mode CHECK (electric_mode IN ('BY_METER','SHARED'));
    IF COL_LENGTH(N'dbo.rental_contracts', N'water_mode') IS NULL
        ALTER TABLE dbo.rental_contracts ADD water_mode VARCHAR(12) NOT NULL
            CONSTRAINT DF_rental_contracts_water_mode DEFAULT 'BY_METER'
            CONSTRAINT CK_rental_contracts_water_mode CHECK (water_mode IN ('BY_METER','FIXED_ROOM','PER_PERSON','SHARED'));
    IF COL_LENGTH(N'dbo.rental_contracts', N'water_fixed_price') IS NULL
        ALTER TABLE dbo.rental_contracts ADD water_fixed_price DECIMAL(18,2) NULL;

    -- Khu trọ: cách tính mặc định + cách chia công tơ tổng
    IF COL_LENGTH(N'dbo.properties', N'electric_mode') IS NULL
        ALTER TABLE dbo.properties ADD electric_mode VARCHAR(12) NOT NULL
            CONSTRAINT DF_properties_electric_mode DEFAULT 'BY_METER'
            CONSTRAINT CK_properties_electric_mode CHECK (electric_mode IN ('BY_METER','SHARED'));
    IF COL_LENGTH(N'dbo.properties', N'water_mode') IS NULL
        ALTER TABLE dbo.properties ADD water_mode VARCHAR(12) NOT NULL
            CONSTRAINT DF_properties_water_mode DEFAULT 'BY_METER'
            CONSTRAINT CK_properties_water_mode CHECK (water_mode IN ('BY_METER','FIXED_ROOM','PER_PERSON','SHARED'));
    IF COL_LENGTH(N'dbo.properties', N'water_fixed_price') IS NULL
        ALTER TABLE dbo.properties ADD water_fixed_price DECIMAL(18,2) NULL;
    IF COL_LENGTH(N'dbo.properties', N'shared_allocation') IS NULL
        ALTER TABLE dbo.properties ADD shared_allocation VARCHAR(12) NOT NULL
            CONSTRAINT DF_properties_shared_allocation DEFAULT 'PER_RESIDENT'
            CONSTRAINT CK_properties_shared_allocation CHECK (shared_allocation IN ('PER_RESIDENT','PER_ROOM'));

    -- Phòng: để trống = theo khu
    IF COL_LENGTH(N'dbo.rooms', N'electric_mode') IS NULL
        ALTER TABLE dbo.rooms ADD electric_mode VARCHAR(12) NULL
            CONSTRAINT CK_rooms_electric_mode CHECK (electric_mode IN ('BY_METER','SHARED'));
    IF COL_LENGTH(N'dbo.rooms', N'water_mode') IS NULL
        ALTER TABLE dbo.rooms ADD water_mode VARCHAR(12) NULL
            CONSTRAINT CK_rooms_water_mode CHECK (water_mode IN ('BY_METER','FIXED_ROOM','PER_PERSON','SHARED'));
    IF COL_LENGTH(N'dbo.rooms', N'water_fixed_price') IS NULL
        ALTER TABLE dbo.rooms ADD water_fixed_price DECIMAL(18,2) NULL;

    -- Xe: biển số chuẩn hóa (chữ hoa, chỉ chữ và số) và xe của người ở cùng (tenant_id vẫn là người đứng tên hợp đồng)
    IF COL_LENGTH(N'dbo.tenant_vehicles', N'plate_normalized') IS NULL
        ALTER TABLE dbo.tenant_vehicles ADD plate_normalized VARCHAR(20) NULL;
    IF COL_LENGTH(N'dbo.tenant_vehicles', N'resident_id') IS NULL
        ALTER TABLE dbo.tenant_vehicles ADD resident_id INT NULL
            CONSTRAINT FK_tenant_vehicles_resident FOREIGN KEY REFERENCES dbo.room_residents(resident_id);

    -- Câu lệnh dùng cột mới phải chạy qua EXEC (cột chưa có lúc biên dịch cả lô)
    EXEC(N'
        UPDATE v SET plate_normalized = x.p
        FROM dbo.tenant_vehicles v
        CROSS APPLY (
            SELECT (SELECT UPPER(SUBSTRING(v.license_plate, n.n, 1))
                    FROM (VALUES (1),(2),(3),(4),(5),(6),(7),(8),(9),(10),(11),(12),(13),(14),(15),(16),(17),(18),(19),(20)) n(n)
                    WHERE n.n <= LEN(v.license_plate)
                      AND SUBSTRING(v.license_plate, n.n, 1) COLLATE Latin1_General_BIN2 LIKE ''[A-Za-z0-9]''
                    ORDER BY n.n FOR XML PATH('''')) AS p
        ) x
        WHERE v.plate_normalized IS NULL;');

    IF EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = OBJECT_ID(N'dbo.tenant_vehicles') AND name = N'UX_tenant_vehicles_plate_norm')
        PRINT N'Chi muc bien so chuan hoa da co.';
    ELSE
    BEGIN
        EXEC(N'
            IF EXISTS (SELECT 1 FROM dbo.tenant_vehicles WHERE plate_normalized IS NOT NULL
                       GROUP BY plate_normalized HAVING COUNT(*) > 1)
            BEGIN
                SELECT v.vehicle_id, v.tenant_id, v.license_plate, v.plate_normalized, v.is_active
                FROM dbo.tenant_vehicles v
                WHERE v.plate_normalized IN (SELECT plate_normalized FROM dbo.tenant_vehicles
                                             WHERE plate_normalized IS NOT NULL GROUP BY plate_normalized HAVING COUNT(*) > 1)
                ORDER BY v.plate_normalized, v.vehicle_id;
                THROW 51034, N''Co bien so trung nhau sau khi chuan hoa (xem danh sach o tren). Xu ly tay roi chay lai patch.'', 1;
            END
            CREATE UNIQUE INDEX UX_tenant_vehicles_plate_norm ON dbo.tenant_vehicles(plate_normalized)
                WHERE plate_normalized IS NOT NULL;');
    END

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF @@TRANCOUNT > 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH
GO

-- Chỉ liệt kê, KHÔNG sửa: dịch vụ đặt tên Điện/Nước. Hợp đồng cũ vẫn tính 'theo công tơ', dịch vụ này vẫn tính như trước.
SELECT property_id, rate_id, service_name, charge_type, unit_price, is_active
FROM dbo.property_service_rates
WHERE LTRIM(RTRIM(service_name)) COLLATE Vietnamese_CI_AI IN (N'Điện', N'Dien', N'Nước', N'Nuoc')
ORDER BY property_id, rate_id;
GO
GO

-- KIEM TRA: moi dong ket qua = 1 muc con thieu (lien quan patch nao).
SET NOCOUNT ON;
SELECT x.patch AS patch_con_thieu, x.tbl AS bang, x.col AS cot
FROM (VALUES
    ('02', 'checkin_inspections', NULL),
    ('03', 'users', 'must_change_password'),
    ('06', 'room_types', NULL),
    ('07', 'rooms', 'room_type_id'),
    ('08', 'standard_furnishings', NULL),
    ('09', 'room_meter_changes', NULL),
    ('10', 'booking_requests', 'guest_name'),
    ('10', 'booking_requests', 'guest_phone'),
    ('10', 'booking_requests', 'hold_until'),
    ('10', 'rooms', 'held_booking_id'),
    ('12', 'tenants', 'residence_start_date'),
    ('12', 'tenants', 'residence_end_date'),
    ('13', 'rental_contracts', 'service_terms'),
    ('14', 'meter_readings', 'closing_contract_id'),
    ('16', 'job_settings', NULL),
    ('17', 'room_residents', 'date_of_birth'),
    ('17', 'room_residents', 'permanent_address'),
    ('17', 'room_residents', 'temp_residence_registered_on'),
    ('18', 'room_residents', 'id_front_image_url'),
    ('18', 'room_residents', 'id_back_image_url'),
    ('19', 'rental_contracts', 'temp_residence_registered_on'),
    ('19', 'rental_contracts', 'temp_residence_move_in_on'),
    ('19', 'rental_contracts', 'temp_residence_exempt'),
    ('19', 'rental_contracts', 'temp_residence_note'),
    ('19', 'room_residents', 'temp_residence_move_in_on'),
    ('19', 'room_residents', 'temp_residence_exempt'),
    ('19', 'room_residents', 'temp_residence_note'),
    ('20', 'repair_prices', NULL),
    ('20', 'maintenance_requests', 'priced_items'),
    ('22', 'receipt_vouchers', 'contract_id'),
    ('24', 'rental_contracts', 'handover_date'),
    ('24', 'rental_contracts', 'actual_end_date'),
    ('24', 'rental_contracts', 'payment_method'),
    ('24', 'properties', 'landlord_name'),
    ('24', 'properties', 'landlord_address'),
    ('24', 'properties', 'landlord_identity_number'),
    ('24', 'properties', 'landlord_phone'),
    ('24', 'properties', 'house_rules'),
    ('24', 'contract_versions', NULL),
    ('24', 'contract_signatures', NULL),
    ('24', 'contract_change_requests', NULL),
    ('25', 'contract_addenda', NULL),
    ('26', 'maintenance_requests', NULL),
    ('26', 'maintenance_requests', 'charge_to'),
    ('26', 'maintenance_requests', 'charge_reason'),
    ('26', 'maintenance_requests', 'charge_confirmed_by'),
    ('26', 'maintenance_requests', 'charge_confirmed_at'),
    ('26', 'maintenance_requests', 'reject_reason'),
    ('26', 'fee_item_details', NULL),
    ('26', 'fee_item_details', 'source_request_id'),
    ('26', 'contract_templates', NULL),
    ('27', 'invoice_scans', NULL),
    ('27', 'invoice_scans', 'scan_id'),
    ('27', 'invoice_scans', 'invoice_id'),
    ('27', 'invoice_scans', 'file_url'),
    ('27', 'invoice_scans', 'original_name'),
    ('27', 'invoice_scans', 'uploaded_by'),
    ('27', 'invoice_scans', 'uploaded_at'),
    ('27', 'invoice_scans', 'note'),
    ('28', 'contract_charges', 'charge_id'),
    ('28', 'fee_item_details', 'source_charge_id'),
    ('29', 'properties', 'rent_billing_mode'),
    ('29', 'properties', 'refund_unused_rent'),
    ('29', 'monthly_billing_periods', 'rent_billing_mode'),
    ('29', 'fee_item_details', 'meter_reading_id'),
    ('29', 'deposit_refund_vouchers', 'unused_rent_credit'),
    ('29', 'deposit_refund_vouchers', 'unused_rent_days'),
    ('29', 'deposit_refund_vouchers', 'final_electric_amount'),
    ('29', 'deposit_refund_vouchers', 'final_water_amount'),
    ('29', 'deposit_refund_vouchers', 'utility_from_date'),
    ('29', 'deposit_refund_vouchers', 'utility_to_date'),
    ('30', 'short_stay_guests', NULL),
    ('30', 'rental_contracts', 'residence_reminded_on'),
    ('31', 'properties', 'default_electric_terms'),
    ('31', 'properties', 'default_water_terms'),
    ('32', 'rental_contracts', 'electric_unit_price'),
    ('32', 'rental_contracts', 'water_unit_price'),
    ('32', 'rental_contracts', 'rent_increase_notice_days'),
    ('32', 'rental_contracts', 'handover_electric_meter'),
    ('32', 'rental_contracts', 'handover_water_meter'),
    ('32', 'contract_addenda', 'new_electric_price'),
    ('32', 'contract_addenda', 'new_water_price'),
    ('32', 'booking_requests', 'deposit_outcome'),
    ('32', 'booking_requests', 'deposit_outcome_note'),
    ('32', 'booking_requests', 'deposit_outcome_at'),
    ('32', 'monthly_billing_periods', 'utility_provider_bill')
) AS x(patch, tbl, col)
WHERE (x.col IS NULL AND OBJECT_ID('dbo.' + x.tbl, 'U') IS NULL)
   OR (x.col IS NOT NULL AND COL_LENGTH('dbo.' + x.tbl, x.col) IS NULL)
UNION ALL
SELECT '33', 'contract_templates', 'thieu mau Hop dong thue phong tro (mau 9 Dieu)'
WHERE EXISTS (SELECT 1 FROM contract_templates)
    AND NOT EXISTS (SELECT 1 FROM contract_templates WHERE template_name = N'Hợp đồng thuê phòng trọ (mẫu 9 Điều)')
UNION ALL
SELECT '05', 'incident_categories', 'thieu nhom su co INCIDENT (can >= 7)'
WHERE (SELECT COUNT(*) FROM incident_categories WHERE category_type = 'INCIDENT') < 7
UNION ALL
SELECT '04', 'calculated_monthly_fees', 'thieu UQ_period_room_contract_calculated'
WHERE NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = 'UQ_period_room_contract_calculated')
UNION ALL
SELECT '15', 'meter_readings', 'thieu UQ_period_room_contract_reading'
WHERE NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = 'UQ_period_room_contract_reading')
UNION ALL
SELECT '21', 'payment_transactions', 'thieu UX_payment_transactions_code'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE object_id = OBJECT_ID(N'dbo.payment_transactions') AND name = 'UX_payment_transactions_code'
        AND is_unique = 1 AND has_filter = 1 AND is_disabled = 0
)
UNION ALL
SELECT '22', 'receipt_vouchers', 'thieu FK_receipt_vouchers_contract'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.foreign_keys
    WHERE parent_object_id = OBJECT_ID(N'dbo.receipt_vouchers') AND name = N'FK_receipt_vouchers_contract'
)
UNION ALL
SELECT '24', 'rental_contracts', 'thieu status NVARCHAR(21) hoac CK_rental_contracts_status'
WHERE ISNULL(COL_LENGTH(N'dbo.rental_contracts', N'status'), 0) < 42
    OR NOT EXISTS (
        SELECT 1 FROM sys.check_constraints
        WHERE parent_object_id = OBJECT_ID(N'dbo.rental_contracts') AND name = N'CK_rental_contracts_status'
            AND is_disabled = 0 AND is_not_trusted = 0
    )
UNION ALL
SELECT '24', 'rental_contracts', 'thieu UX_rental_contracts_room_occupying voi du 7 trang thai chiem phong'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE object_id = OBJECT_ID(N'dbo.rental_contracts') AND name = N'UX_rental_contracts_room_occupying'
        AND is_unique = 1 AND has_filter = 1 AND is_disabled = 0
        AND filter_definition LIKE N'%''DRAFT''%'
        AND filter_definition LIKE N'%''PENDING_TENANT_SIGN''%'
        AND filter_definition LIKE N'%''CHANGE_REQUESTED''%'
        AND filter_definition LIKE N'%''PENDING_LANDLORD_SIGN''%'
        AND filter_definition LIKE N'%''ACTIVE''%'
        AND filter_definition LIKE N'%''EXPIRING_SOON''%'
        AND filter_definition LIKE N'%''EXPIRED''%'
        AND filter_definition NOT LIKE N'%''TERMINATED''%'
        AND filter_definition NOT LIKE N'%''CANCELLED''%'
)
UNION ALL
SELECT '24', x.tbl, 'thieu ' + x.index_name
FROM (VALUES
    ('contract_versions', 'UQ_contract_versions_contract_version'),
    ('contract_signatures', 'UQ_contract_signatures_contract_version_addendum_party')
) AS x(tbl, index_name)
WHERE NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE object_id = OBJECT_ID('dbo.' + x.tbl) AND name = x.index_name
        AND is_unique = 1 AND has_filter = 0 AND is_disabled = 0
)
UNION ALL
SELECT '25', x.tbl, 'thieu ' + x.fk_name
FROM (VALUES
    ('contract_addenda', 'rental_contracts', 'FK_contract_addenda_contract'),
    ('contract_addenda', 'users', 'FK_contract_addenda_created_by'),
    ('contract_signatures', 'contract_addenda', 'FK_contract_signatures_addendum')
) AS x(tbl, target_tbl, fk_name)
WHERE NOT EXISTS (
    SELECT 1 FROM sys.foreign_keys
    WHERE parent_object_id = OBJECT_ID('dbo.' + x.tbl) AND referenced_object_id = OBJECT_ID('dbo.' + x.target_tbl)
        AND name = x.fk_name AND is_disabled = 0 AND is_not_trusted = 0
)
UNION ALL
SELECT '25', 'contract_addenda', 'thieu UQ_contract_addenda_contract_no'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE object_id = OBJECT_ID(N'dbo.contract_addenda') AND name = N'UQ_contract_addenda_contract_no'
        AND is_unique = 1 AND has_filter = 0 AND is_disabled = 0
)
UNION ALL
SELECT '26', 'maintenance_requests', 'thieu ' + x.check_name
FROM (VALUES
    ('CK_maintenance_requests_status', N'%''REJECTED''%'),
    ('CK_maintenance_requests_charge_to', N'%''UNDECIDED''%')
) AS x(check_name, required_value)
WHERE NOT EXISTS (
    SELECT 1 FROM sys.check_constraints
    WHERE parent_object_id = OBJECT_ID(N'dbo.maintenance_requests') AND name = x.check_name
        AND is_disabled = 0 AND is_not_trusted = 0 AND definition LIKE x.required_value
)
UNION ALL
SELECT '26', x.tbl, 'thieu ' + x.fk_name
FROM (VALUES
    ('maintenance_requests', 'users', 'FK_maintenance_requests_charge_confirmed_by'),
    ('fee_item_details', 'maintenance_requests', 'FK_fee_item_details_source_request')
) AS x(tbl, target_tbl, fk_name)
WHERE NOT EXISTS (
    SELECT 1 FROM sys.foreign_keys
    WHERE parent_object_id = OBJECT_ID('dbo.' + x.tbl) AND referenced_object_id = OBJECT_ID('dbo.' + x.target_tbl)
        AND name = x.fk_name AND is_disabled = 0 AND is_not_trusted = 0 AND delete_referential_action = 0
)
UNION ALL
SELECT '26', 'fee_item_details', 'thieu UX_fee_item_source_request'
WHERE NOT EXISTS (
    SELECT 1
    FROM sys.indexes AS i
    JOIN sys.index_columns AS c ON c.object_id = i.object_id AND c.index_id = i.index_id
    WHERE i.object_id = OBJECT_ID(N'dbo.fee_item_details') AND i.name = N'UX_fee_item_source_request'
        AND i.is_unique = 1 AND i.has_filter = 1 AND i.is_disabled = 0
        AND CHARINDEX(N'[source_request_id] IS NOT NULL', i.filter_definition) > 0
        AND c.key_ordinal > 0
    GROUP BY i.object_id, i.index_id
    HAVING COUNT(*) = 1 AND MAX(COL_NAME(i.object_id, c.column_id)) = N'source_request_id'
)
UNION ALL
SELECT '26', 'contract_templates', N'thiếu điều khoản chi phí sửa chữa trong mẫu mặc định'
WHERE EXISTS (
    SELECT 1 FROM dbo.contract_templates
    WHERE is_default = 1
        AND terms_content COLLATE Latin1_General_100_CI_AS NOT LIKE N'%chi phí sửa chữa%'
)
UNION ALL
SELECT '27', 'contract_signatures', 'thieu CK_contract_signatures_method voi gia tri PAPER'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.check_constraints
    WHERE parent_object_id = OBJECT_ID(N'dbo.contract_signatures')
        AND name = N'CK_contract_signatures_method' AND definition LIKE N'%''PAPER''%'
        AND is_disabled = 0 AND is_not_trusted = 0
)
UNION ALL
SELECT '27', 'invoice_scans', 'thieu IX_invoice_scans_invoice'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE object_id = OBJECT_ID(N'dbo.invoice_scans') AND name = N'IX_invoice_scans_invoice' AND is_disabled = 0
)
UNION ALL
SELECT '27', 'invoice_scans', 'thieu ' + x.fk_name
FROM (VALUES
    ('invoices', 'FK_invoice_scans_invoice'),
    ('users', 'FK_invoice_scans_uploader')
) AS x(target_tbl, fk_name)
WHERE NOT EXISTS (
    SELECT 1 FROM sys.foreign_keys
    WHERE parent_object_id = OBJECT_ID(N'dbo.invoice_scans') AND referenced_object_id = OBJECT_ID('dbo.' + x.target_tbl)
        AND name = x.fk_name AND is_disabled = 0 AND is_not_trusted = 0
)
UNION ALL
SELECT '28', 'fee_item_details', 'thieu FK_fee_item_details_source_charge'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.foreign_keys
    WHERE parent_object_id = OBJECT_ID(N'dbo.fee_item_details')
        AND referenced_object_id = OBJECT_ID(N'dbo.contract_charges')
        AND name = N'FK_fee_item_details_source_charge' AND is_disabled = 0 AND is_not_trusted = 0
)
UNION ALL
SELECT '28', 'fee_item_details', 'thieu UX_fee_item_source_charge'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE object_id = OBJECT_ID(N'dbo.fee_item_details') AND name = N'UX_fee_item_source_charge'
        AND is_unique = 1 AND has_filter = 1 AND is_disabled = 0
)
UNION ALL
SELECT '28', 'fee_item_details', 'item_name ngan hon nvarchar(220)'
WHERE ISNULL(COL_LENGTH(N'dbo.fee_item_details', N'item_name'), 0) < 440
UNION ALL
SELECT '34', t.tbl, 'thieu cot ' + t.col
FROM (VALUES
    ('rental_contracts', 'moved_in_on'), ('rental_contracts', 'electric_mode'), ('rental_contracts', 'water_mode'),
    ('rental_contracts', 'water_fixed_price'), ('properties', 'electric_mode'), ('properties', 'water_mode'),
    ('properties', 'water_fixed_price'), ('properties', 'shared_allocation'), ('rooms', 'electric_mode'),
    ('rooms', 'water_mode'), ('rooms', 'water_fixed_price'), ('tenant_vehicles', 'plate_normalized'),
    ('tenant_vehicles', 'resident_id')
) AS t(tbl, col)
WHERE COL_LENGTH('dbo.' + t.tbl, t.col) IS NULL
UNION ALL
SELECT '34', 'tenant_vehicles', 'thieu UX_tenant_vehicles_plate_norm'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE object_id = OBJECT_ID(N'dbo.tenant_vehicles') AND name = N'UX_tenant_vehicles_plate_norm'
        AND is_unique = 1 AND has_filter = 1 AND is_disabled = 0
);

IF @@ROWCOUNT = 0 PRINT N'DU: DB da co day du doi tuong cua cac patch.';
ELSE PRINT N'THIEU: xem cac dong o tren, roi bao Phi.';
GO
