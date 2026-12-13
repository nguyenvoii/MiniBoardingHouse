-- ============================================================================
-- MINIBOARDINGHOUSE - FILE SQL CHUẨN (GỘP): TẠO DATABASE + BẢNG + NÂNG CẤP + DỮ LIỆU
-- Nhóm 7. Chạy MỘT file này là đủ (SSMS bấm F5, hoặc: sqlcmd -S localhost -E -C -f 65001 -I -i minihouse-full.sql).
--   Phần 1:  tạo database MiniBoardingHouseDB và toàn bộ bảng (nội dung group-7.sql)
--   Phần 1B: nâng cấp database đã tạo từ bản cũ: patch 01 đến 34 (chạy lại an toàn)
--   Phần 2:  dữ liệu nền: vai trò, quyền, tài khoản admin, nhóm sự cố (nội dung seed.sql)
--   Phần 3:  bộ dữ liệu giả định dày để test (nội dung sample-data-test.sql), CHỈ nạp khi database còn trống
-- Chạy lại nhiều lần vẫn an toàn: có bảng rồi thì bỏ qua phần tạo bảng, seed không nhân đôi, dữ liệu test không nạp lại.
-- File này được GHÉP bằng db/tools/gen_sample_data.py: sửa ở group-7.sql, patch_NN, seed.sql rồi chạy lại script, đừng sửa riêng ở đây.
-- Muốn tạo lại từ đầu: DROP DATABASE [MiniBoardingHouseDB] rồi chạy lại file này.
-- Tài khoản mặc định (CHỈ DÙNG DEV/DEMO): admin@minihouse.local / Admin@123. Không nạp bản có dữ liệu test lên máy chủ công khai.
-- ============================================================================

-- ============================================================================
-- DATABASE CREATION: WEBSITE QUẢN LÝ NHÀ TRỌ MINI FOR RENT (56 TABLES)
-- Target RDBMS: SQL Server 2016+ / Azure SQL Database
-- ============================================================================

IF DB_ID(N'MiniBoardingHouseDB') IS NULL
    CREATE DATABASE [MiniBoardingHouseDB];
GO

USE [MiniBoardingHouseDB];
GO

-- Chạy lại an toàn: nếu schema đã có (bảng users tồn tại) thì bỏ qua toàn bộ phần tạo bảng bên dưới.
-- Muốn tạo lại từ đầu: DROP DATABASE [MiniBoardingHouseDB] rồi chạy lại file này.
IF OBJECT_ID(N'dbo.users', N'U') IS NOT NULL
BEGIN
    PRINT N'Schema da ton tai - bo qua group-7.sql.';
    SET NOEXEC ON;
END
GO

-- ============================================================================
-- PHÂN HỆ 1: NGƯỜI DÙNG, PHÂN QUYỀN & NHẬT KÝ THAO TÁC (USER & RBAC) - 6 BẢNG
-- ============================================================================

-- 1. Bảng người dùng (Chủ nhà & Nhân viên)
CREATE TABLE [users] (
    [user_id] INT IDENTITY(1,1) PRIMARY KEY,
    [email] NVARCHAR(255) NULL, -- duy nhất khi có giá trị (xem UX_users_email cuối file)
    [phone_number] VARCHAR(20) NULL, -- duy nhất khi có giá trị (xem UX_users_phone cuối file)
    [password_hash] NVARCHAR(255) NOT NULL,
    [full_name] NVARCHAR(100) NOT NULL,
    [avatar_url] NVARCHAR(500) NULL,
    [status] NVARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK ([status] IN ('ACTIVE', 'INACTIVE', 'LOCKED')),
    [must_change_password] BIT NOT NULL DEFAULT 0, -- 1 = mật khẩu tạm do nhân viên cấp, phải đổi ở lần đăng nhập đầu
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE(),
    [updated_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 2. Mã xác thực OTP Email / SĐT
CREATE TABLE [user_verifications] (
    [verification_id] INT IDENTITY(1,1) PRIMARY KEY,
    [user_id] INT NOT NULL FOREIGN KEY REFERENCES [users]([user_id]) ON DELETE CASCADE,
    [type] NVARCHAR(20) NOT NULL CHECK ([type] IN ('EMAIL', 'PHONE', 'RECOVERY')),
    [code] VARCHAR(10) NOT NULL,
    [expires_at] DATETIME2 NOT NULL,
    [is_verified] BIT NOT NULL DEFAULT 0
);

-- 3. Vai trò hệ thống (LANDLORD, MANAGER, CASHIER, METER_READER)
CREATE TABLE [roles] (
    [role_id] INT IDENTITY(1,1) PRIMARY KEY,
    [role_code] VARCHAR(50) NOT NULL UNIQUE, 
    [role_name] NVARCHAR(100) NOT NULL,
    [description] NVARCHAR(255) NULL
);

-- 4. Quyền hệ thống chi tiết
CREATE TABLE [permissions] (
    [permission_id] INT IDENTITY(1,1) PRIMARY KEY,
    [permission_code] VARCHAR(100) NOT NULL UNIQUE,
    [permission_name] NVARCHAR(100) NOT NULL,
    [module] VARCHAR(50) NOT NULL
);

-- 5. Gán vai trò cho nhân viên
CREATE TABLE [user_roles] (
    [user_id] INT NOT NULL FOREIGN KEY REFERENCES [users]([user_id]) ON DELETE CASCADE,
    [role_id] INT NOT NULL FOREIGN KEY REFERENCES [roles]([role_id]) ON DELETE CASCADE,
    [assigned_at] DATETIME2 NOT NULL DEFAULT GETDATE(),
    PRIMARY KEY ([user_id], [role_id])
);

-- 6. Xem lịch sử đăng nhập & Thao tác hệ thống
CREATE TABLE [user_activity_logs] (
    [log_id] INT IDENTITY(1,1) PRIMARY KEY,
    [user_id] INT NOT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    [action_type] VARCHAR(50) NOT NULL, -- LOGIN, LOGOUT, CREATE_INVOICE, UPDATE_METER...
    [description] NVARCHAR(MAX) NULL,
    [ip_address] VARCHAR(45) NULL,
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- ============================================================================
-- PHÂN HỆ 2: QUẢN LÝ KHU TRỌ, TẦNG, PHÒNG & THIẾT BỊ (PROPERTIES) - 5 BẢNG
-- ============================================================================

-- 7. Khu nhà trọ
CREATE TABLE [properties] (
    [property_id] INT IDENTITY(1,1) PRIMARY KEY,
    [landlord_id] INT NOT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    [property_name] NVARCHAR(150) NOT NULL,
    [address] NVARCHAR(255) NOT NULL,
    [total_floors] INT DEFAULT 1,
    [support_phone] VARCHAR(20) NULL,
    [landlord_name] NVARCHAR(100) NULL,
    [landlord_address] NVARCHAR(255) NULL,
    [landlord_identity_number] VARCHAR(20) NULL,
    [landlord_phone] VARCHAR(20) NULL,
    [house_rules] NVARCHAR(MAX) NULL,
    [default_electric_terms] NVARCHAR(255) NULL,
    [default_water_terms] NVARCHAR(255) NULL,
    [rent_billing_mode] VARCHAR(10) NOT NULL CONSTRAINT DF_properties_rent_billing_mode DEFAULT 'ARREARS'
        CONSTRAINT CK_properties_rent_billing_mode CHECK ([rent_billing_mode] IN ('ARREARS','ADVANCE')),
    [refund_unused_rent] BIT NOT NULL CONSTRAINT DF_properties_refund_unused_rent DEFAULT 1,
    [electric_mode] VARCHAR(12) NOT NULL CONSTRAINT DF_properties_electric_mode DEFAULT 'BY_METER'
        CONSTRAINT CK_properties_electric_mode CHECK ([electric_mode] IN ('BY_METER','SHARED')),
    [water_mode] VARCHAR(12) NOT NULL CONSTRAINT DF_properties_water_mode DEFAULT 'BY_METER'
        CONSTRAINT CK_properties_water_mode CHECK ([water_mode] IN ('BY_METER','FIXED_ROOM','PER_PERSON','SHARED')),
    [water_fixed_price] DECIMAL(18,2) NULL,
    [shared_allocation] VARCHAR(12) NOT NULL CONSTRAINT DF_properties_shared_allocation DEFAULT 'PER_RESIDENT'
        CONSTRAINT CK_properties_shared_allocation CHECK ([shared_allocation] IN ('PER_RESIDENT','PER_ROOM')),
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 8. Tầng trong khu nhà trọ
CREATE TABLE [property_floors] (
    [floor_id] INT IDENTITY(1,1) PRIMARY KEY,
    [property_id] INT NOT NULL FOREIGN KEY REFERENCES [properties]([property_id]) ON DELETE CASCADE,
    [floor_number] INT NOT NULL,
    [floor_name] NVARCHAR(50) NOT NULL,
    CONSTRAINT [UQ_property_floor] UNIQUE([property_id], [floor_number])
);

-- 9. Danh mục Phòng trọ
CREATE TABLE [rooms] (
    [room_id] INT IDENTITY(1,1) PRIMARY KEY,
    [property_id] INT NOT NULL FOREIGN KEY REFERENCES [properties]([property_id]),
    [floor_id] INT NOT NULL FOREIGN KEY REFERENCES [property_floors]([floor_id]),
    [room_code] VARCHAR(50) NOT NULL, -- e.g., P101, P202
    [area_sqm] DECIMAL(5,2) NOT NULL,
    [max_occupants] INT NOT NULL DEFAULT 2,
    [base_rent_price] DECIMAL(18,2) NOT NULL,
    [deposit_amount] DECIMAL(18,2) NOT NULL,
    [initial_electric_meter] INT NOT NULL DEFAULT 0,
    [initial_water_meter] INT NOT NULL DEFAULT 0,
    [electric_mode] VARCHAR(12) NULL CONSTRAINT CK_rooms_electric_mode CHECK ([electric_mode] IN ('BY_METER','SHARED')),
    [water_mode] VARCHAR(12) NULL CONSTRAINT CK_rooms_water_mode CHECK ([water_mode] IN ('BY_METER','FIXED_ROOM','PER_PERSON','SHARED')),
    [water_fixed_price] DECIMAL(18,2) NULL,
    [status] NVARCHAR(30) NOT NULL DEFAULT 'VACANT' 
        CONSTRAINT CK_rooms_status CHECK ([status] IN ('VACANT', 'RENTED', 'REPAIRING', 'CLEANING', 'SUSPENDED')),
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE(),
    CONSTRAINT [UQ_property_room_code] UNIQUE([property_id], [room_code])
);

-- 10. Hình ảnh phòng trọ
CREATE TABLE [room_media] (
    [media_id] INT IDENTITY(1,1) PRIMARY KEY,
    [room_id] INT NOT NULL FOREIGN KEY REFERENCES [rooms]([room_id]) ON DELETE CASCADE,
    [media_url] NVARCHAR(500) NOT NULL,
    [is_cover] BIT DEFAULT 0
);

-- 11. Ghi nhận trang thiết bị & Nội thất có sẵn trong phòng
CREATE TABLE [room_furnishings] (
    [furnishing_id] INT IDENTITY(1,1) PRIMARY KEY,
    [room_id] INT NOT NULL FOREIGN KEY REFERENCES [rooms]([room_id]) ON DELETE CASCADE,
    [item_name] NVARCHAR(100) NOT NULL, -- Máy lạnh, Tủ lạnh, Giường, Bàn ghế...
    [quantity] INT DEFAULT 1,
    [condition_status] NVARCHAR(100) NOT NULL DEFAULT N'Mới / Tốt',
    [notes] NVARCHAR(255) NULL
);

-- ============================================================================
-- PHÂN HỆ 3: HỒ SƠ KHÁCH THUÊ & CƯ DÂN (TENANTS & RESIDENTS) - 4 BẢNG
-- ============================================================================

-- 12. Hồ sơ Khách thuê chính (Đứng tên hợp đồng)
CREATE TABLE [tenants] (
    [tenant_id] INT IDENTITY(1,1) PRIMARY KEY,
    [full_name] NVARCHAR(100) NOT NULL,
    [phone_number] VARCHAR(20) NOT NULL UNIQUE,
    [email] NVARCHAR(255) NULL,
    [dob] DATE NULL,
    [identity_number] VARCHAR(20) NOT NULL UNIQUE, -- CCCD/CMND
    [permanent_address] NVARCHAR(255) NULL,
    [occupation] NVARCHAR(100) NULL,
    [emergency_contact_name] NVARCHAR(100) NULL,
    [emergency_contact_phone] VARCHAR(20) NULL,
    [residence_start_date] DATE NULL,
    [residence_end_date] DATE NULL,
    CONSTRAINT CK_tenants_residence_dates CHECK (residence_end_date IS NULL
        OR (residence_start_date IS NOT NULL AND residence_end_date >= residence_start_date)),
    [is_verified] BIT DEFAULT 0,
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 13. Ảnh CCCD mặt trước/sau của khách thuê
CREATE TABLE [tenant_id_cards] (
    [card_id] INT IDENTITY(1,1) PRIMARY KEY,
    [tenant_id] INT NOT NULL UNIQUE FOREIGN KEY REFERENCES [tenants]([tenant_id]) ON DELETE CASCADE,
    [front_image_url] NVARCHAR(500) NOT NULL,
    [back_image_url] NVARCHAR(500) NOT NULL,
    [uploaded_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 14. Danh sách Người ở cùng trong phòng
CREATE TABLE [room_residents] (
    [temp_residence_move_in_on] DATE NULL,
    [temp_residence_exempt] BIT NULL,
    [temp_residence_note] NVARCHAR(255) NULL,
    [resident_id] INT IDENTITY(1,1) PRIMARY KEY,
    [room_id] INT NOT NULL FOREIGN KEY REFERENCES [rooms]([room_id]),
    [tenant_id] INT NULL FOREIGN KEY REFERENCES [tenants]([tenant_id]), -- Trống nếu là người ở cùng không làm hợp đồng
    [full_name] NVARCHAR(100) NOT NULL,
    [phone_number] VARCHAR(20) NULL,
    [identity_number] VARCHAR(20) NULL,
    [relationship_with_primary] NVARCHAR(50) NULL, -- Bạn bè, Vợ/Chồng, Anh em...
    [date_of_birth] DATE NULL,
    [permanent_address] NVARCHAR(255) NULL,
    [temp_residence_registered_on] DATE NULL, -- Ngày đăng ký tạm trú với công an khu vực
    [id_front_image_url] NVARCHAR(500) NULL, -- Ảnh CCCD mặt trước
    [id_back_image_url] NVARCHAR(500) NULL, -- Ảnh CCCD mặt sau
    [start_date] DATE NOT NULL,
    [end_date] DATE NULL,
    [is_active] BIT DEFAULT 1
);

-- 15. Tra cứu Lịch sử cư trú / ở trọ của khách
CREATE TABLE [resident_stay_histories] (
    [history_id] INT IDENTITY(1,1) PRIMARY KEY,
    [tenant_id] INT NOT NULL FOREIGN KEY REFERENCES [tenants]([tenant_id]),
    [room_id] INT NOT NULL FOREIGN KEY REFERENCES [rooms]([room_id]),
    [start_date] DATE NOT NULL,
    [end_date] DATE NULL,
    [checkout_reason] NVARCHAR(255) NULL
);

-- ============================================================================
-- PHÂN HỆ 4: TIẾP NHẬN YÊU CẦU & HỢP ĐỒNG THUÊ TRỌ (CONTRACTS) - 8 BẢNG
-- ============================================================================

-- 16. Yêu cầu đặt giữ chỗ / Thuê phòng
CREATE TABLE [booking_requests] (
    [booking_id] INT IDENTITY(1,1) PRIMARY KEY,
    [room_id] INT NOT NULL FOREIGN KEY REFERENCES [rooms]([room_id]),
    [tenant_id] INT NOT NULL FOREIGN KEY REFERENCES [tenants]([tenant_id]),
    [expected_start_date] DATE NOT NULL,
    [occupants_count] INT DEFAULT 1,
    [deposit_paid] DECIMAL(18,2) DEFAULT 0,
    [status] NVARCHAR(20) NOT NULL DEFAULT 'PENDING' 
        CHECK ([status] IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')),
    [rejection_reason] NVARCHAR(255) NULL,
    [deposit_outcome] VARCHAR(25) NULL, -- REFUNDED, FORFEITED, REFUNDED_WITH_PENALTY
    [deposit_outcome_note] NVARCHAR(255) NULL,
    [deposit_outcome_at] DATETIME2 NULL,
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

IF COL_LENGTH(N'dbo.booking_requests', N'guest_name') IS NULL
BEGIN
    ALTER TABLE dbo.booking_requests ALTER COLUMN tenant_id INT NULL;
    ALTER TABLE dbo.booking_requests ADD guest_name NVARCHAR(100) NULL, guest_phone VARCHAR(20) NULL, hold_until DATETIME2 NULL;
END;
IF COL_LENGTH(N'dbo.rooms', N'held_booking_id') IS NULL
    ALTER TABLE dbo.rooms ADD held_booking_id INT NULL;
IF OBJECT_ID(N'dbo.FK_rooms_held_booking', N'F') IS NULL
    ALTER TABLE dbo.rooms ADD CONSTRAINT FK_rooms_held_booking FOREIGN KEY (held_booking_id) REFERENCES dbo.booking_requests(booking_id);

-- 17. Mẫu điều khoản hợp đồng thuê trọ
CREATE TABLE [contract_templates] (
    [template_id] INT IDENTITY(1,1) PRIMARY KEY,
    [template_name] NVARCHAR(100) NOT NULL,
    [terms_content] NVARCHAR(MAX) NOT NULL,
    [is_default] BIT DEFAULT 0
);

-- 18. Hợp đồng Thuê phòng chính
CREATE TABLE [rental_contracts] (
    [temp_residence_registered_on] DATE NULL,
    [temp_residence_move_in_on] DATE NULL,
    [temp_residence_exempt] BIT NULL,
    [temp_residence_note] NVARCHAR(255) NULL,
    [residence_reminded_on] DATE NULL, -- ngày đã nhắc người thuê tự đăng ký tạm trú
    [contract_id] INT IDENTITY(1,1) PRIMARY KEY,
    [contract_code] VARCHAR(50) NOT NULL UNIQUE,
    [room_id] INT NOT NULL FOREIGN KEY REFERENCES [rooms]([room_id]),
    [tenant_id] INT NOT NULL FOREIGN KEY REFERENCES [tenants]([tenant_id]),
    [template_id] INT NULL FOREIGN KEY REFERENCES [contract_templates]([template_id]),
    [start_date] DATE NOT NULL,
    [end_date] DATE NOT NULL,
    [handover_date] DATE NULL,
    [actual_end_date] DATE NULL,
    [monthly_rent_price] DECIMAL(18,2) NOT NULL,
    [deposit_amount] DECIMAL(18,2) NOT NULL,
    [payment_cycle_months] INT NOT NULL DEFAULT 1, -- 1 tháng/lần, 3 tháng/lần...
    [payment_due_day] INT NOT NULL DEFAULT 5, -- Ngày hết hạn thanh toán hàng tháng (e.g., ngày 5)
    [payment_method] VARCHAR(20) NULL
        CONSTRAINT CK_rental_contracts_payment_method CHECK ([payment_method] IN ('TRANSFER', 'CASH', 'BOTH')),
    [late_fee_per_day] DECIMAL(18,2) DEFAULT 0,
    [electric_terms] NVARCHAR(255) NULL,
    [water_terms] NVARCHAR(255) NULL,
    [electric_unit_price] DECIMAL(18,2) NULL, -- trống = dùng bảng giá của khu
    [water_unit_price] DECIMAL(18,2) NULL,
    [moved_in_on] DATE NULL, -- ngày khách thực tế vào ở (khác handover_date là ngày lập biên bản bàn giao)
    [electric_mode] VARCHAR(12) NOT NULL CONSTRAINT DF_rental_contracts_electric_mode DEFAULT 'BY_METER'
        CONSTRAINT CK_rental_contracts_electric_mode CHECK ([electric_mode] IN ('BY_METER','SHARED')),
    [water_mode] VARCHAR(12) NOT NULL CONSTRAINT DF_rental_contracts_water_mode DEFAULT 'BY_METER'
        CONSTRAINT CK_rental_contracts_water_mode CHECK ([water_mode] IN ('BY_METER','FIXED_ROOM','PER_PERSON','SHARED')),
    [water_fixed_price] DECIMAL(18,2) NULL,
    [rent_increase_notice_days] INT NOT NULL CONSTRAINT DF_rental_contracts_notice_days DEFAULT 30,
    [handover_electric_meter] INT NULL,
    [handover_water_meter] INT NULL,
    [service_terms] NVARCHAR(255) NULL,
    [deposit_refund_conditions] NVARCHAR(MAX) NULL,
    [digital_signature_url] NVARCHAR(500) NULL,
    [pdf_contract_url] NVARCHAR(500) NULL,
    [status] NVARCHAR(21) NOT NULL DEFAULT 'ACTIVE'
        CONSTRAINT CK_rental_contracts_status CHECK ([status] IN ('DRAFT', 'PENDING_TENANT_SIGN',
            'CHANGE_REQUESTED', 'PENDING_LANDLORD_SIGN', 'ACTIVE', 'EXPIRING_SOON', 'EXPIRED', 'TERMINATED', 'CANCELLED')),
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- Phiên bản nội dung hợp đồng
CREATE TABLE [contract_versions] (
    [version_id] INT IDENTITY(1,1) PRIMARY KEY,
    [contract_id] INT NOT NULL FOREIGN KEY REFERENCES [rental_contracts]([contract_id]),
    [version_no] INT NOT NULL,
    [content_snapshot] NVARCHAR(MAX) NOT NULL,
    [created_by] INT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE(),
    [reason] NVARCHAR(255) NULL,
    CONSTRAINT UQ_contract_versions_contract_version UNIQUE ([contract_id], [version_no])
);

-- Chữ ký theo phiên bản hoặc phụ lục
CREATE TABLE [contract_signatures] (
    [signature_id] INT IDENTITY(1,1) PRIMARY KEY,
    [contract_id] INT NOT NULL FOREIGN KEY REFERENCES [rental_contracts]([contract_id]),
    [version_no] INT NOT NULL,
    [addendum_id] INT NULL,
    [party] VARCHAR(10) NOT NULL CONSTRAINT CK_contract_signatures_party CHECK ([party] IN ('TENANT', 'LANDLORD')),
    [signer_user_id] INT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    [signed_at] DATETIME2 NOT NULL DEFAULT GETDATE(),
    [ip] VARCHAR(45) NULL,
    [signature_url] NVARCHAR(500) NULL,
    [method] VARCHAR(10) NOT NULL CONSTRAINT CK_contract_signatures_method CHECK ([method] IN ('REMOTE', 'IN_PERSON', 'LEGACY', 'PAPER')),
    [witness_user_id] INT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    CONSTRAINT UQ_contract_signatures_contract_version_addendum_party
        UNIQUE ([contract_id], [version_no], [addendum_id], [party])
);

-- Phụ lục gia hạn, đổi giá hoặc ghi chú có chữ ký hai bên
CREATE TABLE [contract_addenda] (
    [addendum_id] INT IDENTITY(1,1) PRIMARY KEY,
    [contract_id] INT NOT NULL CONSTRAINT FK_contract_addenda_contract REFERENCES [rental_contracts]([contract_id]),
    [addendum_no] INT NOT NULL,
    [type] VARCHAR(10) NOT NULL CONSTRAINT CK_contract_addenda_type CHECK ([type] IN ('EXTENSION', 'PRICE', 'OTHER')),
    [new_end_date] DATE NULL,
    [new_monthly_rent] DECIMAL(18,2) NULL,
    [new_electric_price] DECIMAL(18,2) NULL,
    [new_water_price] DECIMAL(18,2) NULL,
    [effective_from] DATE NULL,
    [note] NVARCHAR(500) NULL,
    [status] VARCHAR(25) NOT NULL CONSTRAINT CK_contract_addenda_status CHECK ([status] IN (
        'DRAFT', 'PENDING_TENANT_SIGN', 'PENDING_LANDLORD_SIGN', 'SIGNED', 'CANCELLED')),
    [created_by] INT NULL CONSTRAINT FK_contract_addenda_created_by REFERENCES [users]([user_id]),
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE(),
    [signed_at] DATETIME2 NULL,
    CONSTRAINT UQ_contract_addenda_contract_no UNIQUE ([contract_id], [addendum_no])
);

ALTER TABLE [contract_signatures] WITH CHECK ADD CONSTRAINT FK_contract_signatures_addendum
    FOREIGN KEY ([addendum_id]) REFERENCES [contract_addenda]([addendum_id]);

-- Yêu cầu sửa điều khoản của một phiên bản
CREATE TABLE [contract_change_requests] (
    [request_id] INT IDENTITY(1,1) PRIMARY KEY,
    [contract_id] INT NOT NULL FOREIGN KEY REFERENCES [rental_contracts]([contract_id]),
    [version_no] INT NOT NULL,
    [requested_by] INT NOT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    [clause_text] NVARCHAR(1000) NOT NULL,
    [reason] NVARCHAR(500) NOT NULL,
    [status] VARCHAR(10) NOT NULL CONSTRAINT CK_contract_change_requests_status CHECK ([status] IN ('OPEN', 'RESOLVED')),
    [resolved_in_version_no] INT NULL,
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE(),
    [resolved_at] DATETIME2 NULL
);

-- Khách lưu trú ngắn hạn (dưới 30 ngày): không tính vào số người ở
CREATE TABLE [short_stay_guests] (
    [guest_id] INT IDENTITY(1,1) PRIMARY KEY,
    [room_id] INT NOT NULL CONSTRAINT FK_short_stay_guests_room REFERENCES [rooms]([room_id]),
    [contract_id] INT NOT NULL CONSTRAINT FK_short_stay_guests_contract REFERENCES [rental_contracts]([contract_id]),
    [full_name] NVARCHAR(100) NOT NULL,
    [identity_number] VARCHAR(12) NOT NULL CONSTRAINT CK_short_stay_guests_identity
        CHECK ([identity_number] NOT LIKE '%[^0-9]%' AND LEN([identity_number]) BETWEEN 9 AND 12),
    [phone_number] VARCHAR(20) NULL,
    [arrival_date] DATE NOT NULL,
    [departure_date] DATE NOT NULL,
    [source] VARCHAR(10) NOT NULL CONSTRAINT CK_short_stay_guests_source CHECK ([source] IN ('STAFF', 'TENANT')),
    [created_by_user] INT NULL CONSTRAINT FK_short_stay_guests_user REFERENCES [users]([user_id]),
    [created_by_tenant] INT NULL CONSTRAINT FK_short_stay_guests_tenant REFERENCES [tenants]([tenant_id]),
    [created_at] DATETIME2 NOT NULL CONSTRAINT DF_short_stay_guests_created_at DEFAULT SYSDATETIME(),
    [notified_on] DATE NULL,
    [notified_note] NVARCHAR(255) NULL,
    [notified_by] INT NULL CONSTRAINT FK_short_stay_guests_notified_by REFERENCES [users]([user_id]),
    [cancelled_at] DATETIME2 NULL,
    [cancel_reason] NVARCHAR(255) NULL,
    CONSTRAINT CK_short_stay_guests_dates CHECK ([departure_date] >= [arrival_date]
        AND DATEDIFF(DAY, [arrival_date], [departure_date]) <= 29)
);
CREATE INDEX IX_short_stay_guests_room ON [short_stay_guests] ([room_id], [departure_date]);
CREATE INDEX IX_short_stay_guests_notice ON [short_stay_guests] ([notified_on], [departure_date]) WHERE [cancelled_at] IS NULL;

-- Khoản phát sinh một lần theo hợp đồng
CREATE TABLE [contract_charges] (
    [charge_id] INT IDENTITY(1,1) PRIMARY KEY,
    [contract_id] INT NOT NULL CONSTRAINT FK_contract_charges_contract REFERENCES [rental_contracts]([contract_id]),
    [charge_type] VARCHAR(20) NOT NULL CONSTRAINT CK_contract_charges_type
        CHECK ([charge_type] IN ('DAMAGE', 'LOST_ITEM', 'CLEANING', 'OTHER', 'DISCOUNT')),
    [description] NVARCHAR(200) NOT NULL,
    [amount] DECIMAL(18,2) NOT NULL CONSTRAINT CK_contract_charges_amount CHECK ([amount] > 0),
    [note] NVARCHAR(255) NULL,
    [status] VARCHAR(12) NOT NULL CONSTRAINT DF_contract_charges_status DEFAULT 'PENDING'
        CONSTRAINT CK_contract_charges_status CHECK ([status] IN ('PENDING', 'BILLED', 'CANCELLED')),
    [created_by] INT NOT NULL CONSTRAINT FK_contract_charges_created_by REFERENCES [users]([user_id]),
    [created_at] DATETIME2 NOT NULL CONSTRAINT DF_contract_charges_created_at DEFAULT SYSDATETIME(),
    [cancelled_by] INT NULL CONSTRAINT FK_contract_charges_cancelled_by REFERENCES [users]([user_id]),
    [cancelled_at] DATETIME2 NULL,
    [cancel_reason] NVARCHAR(255) NULL
);

-- 19. Lịch sử điều chỉnh hợp đồng (Đổi giá, Đổi người...)
CREATE TABLE [contract_adjustments] (
    [adjustment_id] INT IDENTITY(1,1) PRIMARY KEY,
    [contract_id] INT NOT NULL FOREIGN KEY REFERENCES [rental_contracts]([contract_id]) ON DELETE CASCADE,
    [adjustment_type] VARCHAR(50) NOT NULL, -- PRICE_CHANGE, TENANT_CHANGE, EXTENSION
    [old_value] NVARCHAR(255) NULL,
    [new_value] NVARCHAR(255) NULL,
    [adjusted_by] INT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    [adjusted_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 20. Thông báo hợp đồng sắp hết hạn
CREATE TABLE [contract_notifications] (
    [notification_id] INT IDENTITY(1,1) PRIMARY KEY,
    [contract_id] INT NOT NULL FOREIGN KEY REFERENCES [rental_contracts]([contract_id]) ON DELETE CASCADE,
    [notification_type] VARCHAR(50) NOT NULL, -- EXPIRING_WARNING, EXPIRED_NOTICE
    [sent_at] DATETIME2 NOT NULL DEFAULT GETDATE(),
    [is_read] BIT DEFAULT 0
);

-- ============================================================================
-- PHÂN HỆ 5: CHỈ SỐ ĐIỆN NƯỚC & CẢNH BÁO TIÊU THỤ (UTILITY METERS) - 5 BẢNG
-- ============================================================================

-- 21. Kỳ ghi nhận chỉ số điện nước hàng tháng
CREATE TABLE [utility_reading_periods] (
    [period_id] INT IDENTITY(1,1) PRIMARY KEY,
    [property_id] INT NOT NULL FOREIGN KEY REFERENCES [properties]([property_id]),
    [period_name] NVARCHAR(50) NOT NULL, -- e.g., Tháng 03/2026
    [start_date] DATE NOT NULL,
    [end_date] DATE NOT NULL,
    [is_closed] BIT DEFAULT 0
);

-- 22. Ghi nhận chỉ số Điện & Nước từng phòng
CREATE TABLE [meter_readings] (
    [reading_id] INT IDENTITY(1,1) PRIMARY KEY,
    [period_id] INT NOT NULL FOREIGN KEY REFERENCES [utility_reading_periods]([period_id]),
    [room_id] INT NOT NULL FOREIGN KEY REFERENCES [rooms]([room_id]),
    [old_electric] INT NOT NULL,
    [new_electric] INT NOT NULL,
    [used_electric] AS ([new_electric] - [old_electric]),
    [old_water] INT NOT NULL,
    [new_water] INT NOT NULL,
    [used_water] AS ([new_water] - [old_water]),
    [reading_date] DATETIME2 NOT NULL DEFAULT GETDATE(),
    [recorded_by_user_id] INT NOT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    [is_verified] BIT DEFAULT 1,
    [closing_contract_id] INT NULL CONSTRAINT [FK_meter_readings_closing_contract] REFERENCES [rental_contracts]([contract_id]),
    CONSTRAINT [UQ_period_room_contract_reading] UNIQUE([period_id], [room_id], [closing_contract_id])
);

-- 23. Ảnh chụp công tơ điện & đồng hồ nước minh bạch
CREATE TABLE [meter_photos] (
    [photo_id] INT IDENTITY(1,1) PRIMARY KEY,
    [reading_id] INT NOT NULL FOREIGN KEY REFERENCES [meter_readings]([reading_id]) ON DELETE CASCADE,
    [meter_type] VARCHAR(10) NOT NULL CHECK ([meter_type] IN ('ELECTRIC', 'WATER')),
    [photo_url] NVARCHAR(500) NOT NULL
);

-- 24. Nhật ký điều chỉnh chỉ số điện nước
CREATE TABLE [meter_adjustment_logs] (
    [adj_id] INT IDENTITY(1,1) PRIMARY KEY,
    [reading_id] INT NOT NULL FOREIGN KEY REFERENCES [meter_readings]([reading_id]) ON DELETE CASCADE,
    [adjusted_field] VARCHAR(30) NOT NULL, -- NEW_ELECTRIC, NEW_WATER
    [old_val] INT NOT NULL,
    [new_val] INT NOT NULL,
    [reason] NVARCHAR(255) NOT NULL,
    [adjusted_by] INT NOT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    [adjusted_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 25. Cảnh báo chỉ số tiêu thụ bất thường (Tăng đột biến)
CREATE TABLE [meter_anomaly_alerts] (
    [alert_id] INT IDENTITY(1,1) PRIMARY KEY,
    [reading_id] INT NOT NULL FOREIGN KEY REFERENCES [meter_readings]([reading_id]) ON DELETE CASCADE,
    [utility_type] VARCHAR(10) NOT NULL CHECK ([utility_type] IN ('ELECTRIC', 'WATER')),
    [increase_percentage] DECIMAL(5,2) NOT NULL,
    [alert_message] NVARCHAR(255) NOT NULL,
    [is_resolved] BIT DEFAULT 0
);

-- ============================================================================
-- PHÂN HỆ 6: ĐƠN GIÁ BẢNG GIÁ & PHÍ DỊCH VỤ (PRICING & RATES) - 4 BẢNG
-- ============================================================================

-- 26. Gói đơn giá dịch vụ (Điện, Nước, Internet, Vệ sinh, Rác, Xe...)
CREATE TABLE [service_rate_plans] (
    [plan_id] INT IDENTITY(1,1) PRIMARY KEY,
    [plan_name] NVARCHAR(100) NOT NULL,
    [electric_unit_price] DECIMAL(18,2) NOT NULL, -- Giá 1 kWh
    [water_unit_price] DECIMAL(18,2) NOT NULL,    -- Giá 1 m3
    [effective_start_date] DATE NOT NULL,
    [effective_end_date] DATE NULL
);

-- 27. Đơn giá dịch vụ áp dụng riêng cho từng Khu trọ
CREATE TABLE [property_service_rates] (
    [rate_id] INT IDENTITY(1,1) PRIMARY KEY,
    [property_id] INT NOT NULL FOREIGN KEY REFERENCES [properties]([property_id]) ON DELETE CASCADE,
    [service_name] NVARCHAR(100) NOT NULL, -- Internet, Vệ sinh, Gửi xe, Rác thải...
    [charge_type] VARCHAR(30) NOT NULL 
        CHECK ([charge_type] IN ('FIXED_ROOM', 'PER_PERSON', 'PER_VEHICLE', 'PER_METER_UNIT')),
    [unit_price] DECIMAL(18,2) NOT NULL,
    [is_active] BIT DEFAULT 1
);

-- 28. Đơn giá dịch vụ / Giá thuê tùy chỉnh riêng cho từng Phòng
CREATE TABLE [room_custom_rates] (
    [custom_rate_id] INT IDENTITY(1,1) PRIMARY KEY,
    [room_id] INT NOT NULL FOREIGN KEY REFERENCES [rooms]([room_id]) ON DELETE CASCADE,
    [rate_name] NVARCHAR(100) NOT NULL,
    [custom_price] DECIMAL(18,2) NOT NULL,
    [notes] NVARCHAR(255) NULL
);

-- 29. Tra cứu Lịch sử thay đổi đơn giá
CREATE TABLE [rate_change_histories] (
    [history_id] INT IDENTITY(1,1) PRIMARY KEY,
    [property_id] INT NOT NULL FOREIGN KEY REFERENCES [properties]([property_id]),
    [service_name] NVARCHAR(100) NOT NULL,
    [old_price] DECIMAL(18,2) NOT NULL,
    [new_price] DECIMAL(18,2) NOT NULL,
    [changed_by] INT NOT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    [changed_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- ============================================================================
-- PHÂN HỆ 7: TÍNH TIỀN HÀNG THÁNG & HÓA ĐƠN (CALCULATION & INVOICES) - 6 BẢNG
-- ============================================================================

-- 30. Kỳ tính tiền hàng tháng (Billing Period)
CREATE TABLE [monthly_billing_periods] (
    [billing_period_id] INT IDENTITY(1,1) PRIMARY KEY,
    [property_id] INT NOT NULL FOREIGN KEY REFERENCES [properties]([property_id]),
    [month_year] VARCHAR(7) NOT NULL, -- Format: YYYY-MM (e.g. 2026-03)
    [rent_billing_mode] VARCHAR(10) NOT NULL CONSTRAINT DF_monthly_billing_periods_rent_billing_mode DEFAULT 'ARREARS'
        CONSTRAINT CK_monthly_billing_periods_rent_billing_mode CHECK ([rent_billing_mode] IN ('ARREARS','ADVANCE')),
    [creation_date] DATETIME2 NOT NULL DEFAULT GETDATE(),
    [status] NVARCHAR(20) NOT NULL DEFAULT 'DRAFT' 
        CHECK ([status] IN ('DRAFT', 'APPROVED', 'PUBLISHED', 'CLOSED')),
    [utility_provider_bill] DECIMAL(18,2) NULL -- tổng hóa đơn điện lực của kỳ (tùy chọn)
);

-- 31. Bảng tính tiền tổng hợp từng phòng trong kỳ
CREATE TABLE [calculated_monthly_fees] (
    [calculated_fee_id] INT IDENTITY(1,1) PRIMARY KEY,
    [billing_period_id] INT NOT NULL FOREIGN KEY REFERENCES [monthly_billing_periods]([billing_period_id]),
    [room_id] INT NOT NULL FOREIGN KEY REFERENCES [rooms]([room_id]),
    [contract_id] INT NOT NULL FOREIGN KEY REFERENCES [rental_contracts]([contract_id]),
    [rent_amount] DECIMAL(18,2) NOT NULL,
    [electric_amount] DECIMAL(18,2) NOT NULL,
    [water_amount] DECIMAL(18,2) NOT NULL,
    [service_amount] DECIMAL(18,2) NOT NULL,
    [surcharge_amount] DECIMAL(18,2) DEFAULT 0,
    [discount_amount] DECIMAL(18,2) DEFAULT 0,
    [late_penalty_amount] DECIMAL(18,2) DEFAULT 0,
    [total_calculated_amount] DECIMAL(18,2) NOT NULL,
    -- Phòng đổi khách giữa tháng có 2 hợp đồng trong cùng kỳ: mỗi hợp đồng 1 bảng tính
    CONSTRAINT [UQ_period_room_contract_calculated] UNIQUE([billing_period_id], [room_id], [contract_id])
);

-- 32. Bảng chi tiết từng khoản phí trong kỳ tính tiền
CREATE TABLE [fee_item_details] (
    [detail_id] INT IDENTITY(1,1) PRIMARY KEY,
    [calculated_fee_id] INT NOT NULL FOREIGN KEY REFERENCES [calculated_monthly_fees]([calculated_fee_id]) ON DELETE CASCADE,
    [item_name] NVARCHAR(220) NOT NULL, -- Tiền phòng, Điện, Nước, Internet, Gửi xe 2 chiếc, Phụ thu...
    [quantity] DECIMAL(10,2) NOT NULL DEFAULT 1,
    [unit_price] DECIMAL(18,2) NOT NULL,
    [subtotal] DECIMAL(18,2) NOT NULL,
    [source_request_id] INT NULL,
    [source_charge_id] INT NULL CONSTRAINT FK_fee_item_details_source_charge REFERENCES [contract_charges]([charge_id]),
    [meter_reading_id] INT NULL
);

-- 33. Hóa đơn tiền phòng hàng tháng (Issued Invoices)
CREATE TABLE [invoices] (
    [invoice_id] INT IDENTITY(1,1) PRIMARY KEY,
    [invoice_code] VARCHAR(50) NOT NULL UNIQUE,
    [calculated_fee_id] INT NOT NULL UNIQUE FOREIGN KEY REFERENCES [calculated_monthly_fees]([calculated_fee_id]),
    [tenant_id] INT NOT NULL FOREIGN KEY REFERENCES [tenants]([tenant_id]),
    [issue_date] DATE NOT NULL,
    [due_date] DATE NOT NULL,
    [total_amount] DECIMAL(18,2) NOT NULL,
    [paid_amount] DECIMAL(18,2) DEFAULT 0,
    [remaining_amount] AS ([total_amount] - [paid_amount]),
    [payment_status] NVARCHAR(20) NOT NULL DEFAULT 'UNPAID' 
        CHECK ([payment_status] IN ('UNPAID', 'PARTIALLY_PAID', 'PAID', 'OVERDUE', 'CANCELLED')),
    [share_link] NVARCHAR(500) NULL,
    [pdf_url] NVARCHAR(500) NULL
);

-- 33a. Ảnh phiếu thu đã ký tay
CREATE TABLE [invoice_scans] (
    [scan_id] INT IDENTITY(1,1) PRIMARY KEY,
    [invoice_id] INT NOT NULL CONSTRAINT FK_invoice_scans_invoice REFERENCES [invoices]([invoice_id]),
    [file_url] NVARCHAR(255) NOT NULL,
    [original_name] NVARCHAR(120) NULL,
    [uploaded_by] INT NOT NULL CONSTRAINT FK_invoice_scans_uploader REFERENCES [users]([user_id]),
    [uploaded_at] DATETIME2 NOT NULL DEFAULT SYSDATETIME(),
    [note] NVARCHAR(255) NULL
);
CREATE INDEX IX_invoice_scans_invoice ON [invoice_scans] ([invoice_id]);

-- 34. Thông báo gửi hóa đơn qua Email / App
CREATE TABLE [invoice_notifications] (
    [notification_id] INT IDENTITY(1,1) PRIMARY KEY,
    [invoice_id] INT NOT NULL FOREIGN KEY REFERENCES [invoices]([invoice_id]) ON DELETE CASCADE,
    [channel] VARCHAR(20) NOT NULL CHECK ([channel] IN ('EMAIL', 'SMS', 'SYSTEM_APP')),
    [sent_at] DATETIME2 NOT NULL DEFAULT GETDATE(),
    [status] NVARCHAR(20) NOT NULL DEFAULT 'SENT'
);

-- ============================================================================
-- PHÂN HỆ 8: THANH TOÁN, THU TIỀN & CẤN TRỪ (PAYMENTS) - 5 BẢNG
-- ============================================================================

-- 35. Giao dịch Thanh toán Hóa đơn
CREATE TABLE [payment_transactions] (
    [transaction_id] INT IDENTITY(1,1) PRIMARY KEY,
    [invoice_id] INT NOT NULL FOREIGN KEY REFERENCES [invoices]([invoice_id]),
    [payment_method] VARCHAR(20) NOT NULL CHECK ([payment_method] IN ('CASH', 'BANK_TRANSFER', 'QR_CODE', 'GATEWAY')),
    [transaction_code] VARCHAR(100) NULL,
    [amount_paid] DECIMAL(18,2) NOT NULL,
    [payment_date] DATETIME2 NOT NULL DEFAULT GETDATE(),
    [received_by_user_id] INT NOT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    [status] NVARCHAR(20) NOT NULL DEFAULT 'SUCCESS'
        CONSTRAINT CK_payment_transactions_status CHECK ([status] IN ('SUCCESS', 'PENDING', 'FAILED', 'REVERSED', 'CANCELLED'))
);

-- 36. Phiếu thu tiền phòng / Đặt cọc / Dịch vụ
CREATE TABLE [receipt_vouchers] (
    [voucher_id] INT IDENTITY(1,1) PRIMARY KEY,
    [voucher_code] VARCHAR(50) NOT NULL UNIQUE,
    [transaction_id] INT NULL FOREIGN KEY REFERENCES [payment_transactions]([transaction_id]),
    [contract_id] INT NULL CONSTRAINT [FK_receipt_vouchers_contract] REFERENCES [rental_contracts]([contract_id]),
    [voucher_type] VARCHAR(30) NOT NULL CHECK ([voucher_type] IN ('MONTHLY_RENT', 'DEPOSIT', 'EXTRA_SERVICE')),
    [amount] DECIMAL(18,2) NOT NULL,
    [note] NVARCHAR(255) NULL,
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 37. Ghi nhận thanh toán một phần / nhiều lần
CREATE TABLE [partial_payment_logs] (
    [partial_log_id] INT IDENTITY(1,1) PRIMARY KEY,
    [invoice_id] INT NOT NULL FOREIGN KEY REFERENCES [invoices]([invoice_id]) ON DELETE CASCADE,
    [installment_number] INT NOT NULL DEFAULT 1,
    [amount] DECIMAL(18,2) NOT NULL,
    [paid_date] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 38. Tài khoản dư tiền / Thanh toán thừa của Khách
CREATE TABLE [tenant_prepayments] (
    [prepayment_id] INT IDENTITY(1,1) PRIMARY KEY,
    [tenant_id] INT NOT NULL UNIQUE FOREIGN KEY REFERENCES [tenants]([tenant_id]),
    [excess_balance] DECIMAL(18,2) NOT NULL DEFAULT 0,
    [updated_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 39. Nhật ký cấn trừ tiền dư vào kỳ tiếp theo
CREATE TABLE [prepayment_deductions] (
    [deduction_id] INT IDENTITY(1,1) PRIMARY KEY,
    [prepayment_id] INT NOT NULL FOREIGN KEY REFERENCES [tenant_prepayments]([prepayment_id]),
    [target_invoice_id] INT NOT NULL FOREIGN KEY REFERENCES [invoices]([invoice_id]),
    [deducted_amount] DECIMAL(18,2) NOT NULL,
    [deducted_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- ============================================================================
-- PHÂN HỆ 9: THEO DÕI CÔNG NỢ & NHẮC NỢ (DEBT & RECEIVABLES) - 4 BẢNG
-- ============================================================================

-- 40. Sổ theo dõi Công nợ Khách thuê & Phòng trọ
CREATE TABLE [tenant_debts] (
    [debt_id] INT IDENTITY(1,1) PRIMARY KEY,
    [tenant_id] INT NOT NULL FOREIGN KEY REFERENCES [tenants]([tenant_id]),
    [room_id] INT NOT NULL FOREIGN KEY REFERENCES [rooms]([room_id]),
    [invoice_id] INT NULL FOREIGN KEY REFERENCES [invoices]([invoice_id]),
    [opening_debt_balance] DECIMAL(18,2) DEFAULT 0, -- Nợ từ kỳ trước chuyển sang
    [current_period_debt] DECIMAL(18,2) DEFAULT 0,
    [total_outstanding_debt] DECIMAL(18,2) NOT NULL,
    [overdue_days] INT DEFAULT 0,
    [debt_status] NVARCHAR(30) NOT NULL DEFAULT 'NORMAL' 
        CHECK ([debt_status] IN ('NORMAL', 'WARNING_OVERDUE', 'LONG_TERM_DEBT', 'CLEARED')),
    [updated_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 41. Nhật ký phạt tiền chậm thanh toán
CREATE TABLE [debt_penalty_logs] (
    [penalty_id] INT IDENTITY(1,1) PRIMARY KEY,
    [debt_id] INT NOT NULL FOREIGN KEY REFERENCES [tenant_debts]([debt_id]) ON DELETE CASCADE,
    [overdue_days] INT NOT NULL,
    [daily_penalty_rate] DECIMAL(18,2) NOT NULL,
    [calculated_penalty_amount] DECIMAL(18,2) NOT NULL,
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 42. Thông báo nhắc nợ (Tự động 1st, 2nd, Cảnh báo quá hạn)
CREATE TABLE [debt_reminders] (
    [reminder_id] INT IDENTITY(1,1) PRIMARY KEY,
    [debt_id] INT NOT NULL FOREIGN KEY REFERENCES [tenant_debts]([debt_id]) ON DELETE CASCADE,
    [reminder_level] VARCHAR(20) NOT NULL CHECK ([reminder_level] IN ('FIRST_REMINDER', 'SECOND_REMINDER', 'FINAL_WARNING')),
    [message_content] NVARCHAR(MAX) NOT NULL,
    [sent_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 43. Ghi nhận lịch sử cam kết & Xử lý nợ
CREATE TABLE [debt_processing_logs] (
    [proc_log_id] INT IDENTITY(1,1) PRIMARY KEY,
    [debt_id] INT NOT NULL FOREIGN KEY REFERENCES [tenant_debts]([debt_id]) ON DELETE CASCADE,
    [promised_payment_date] DATE NULL,
    [delay_reason] NVARCHAR(500) NULL,
    [staff_note] NVARCHAR(500) NULL,
    [recorded_by] INT NOT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    [recorded_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- ============================================================================
-- PHÂN HỆ 10: TRẢ PHÒNG, HOÀN CỌC, SỰ CỐ & SỬA CHỮA (CHECKOUT & REPAIRS) - 5 BẢNG
-- ============================================================================

-- 44. Tiếp nhận Yêu cầu Trả phòng & Thanh lý Hợp đồng
CREATE TABLE [checkout_requests] (
    [checkout_id] INT IDENTITY(1,1) PRIMARY KEY,
    [contract_id] INT NOT NULL FOREIGN KEY REFERENCES [rental_contracts]([contract_id]),
    [expected_checkout_date] DATE NOT NULL,
    [actual_checkout_date] DATE NULL,
    [status] NVARCHAR(30) NOT NULL DEFAULT 'PENDING' 
        CHECK ([status] IN ('PENDING', 'INSPECTING', 'FINALIZED', 'CANCELLED')),
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 45. Biên bản kiểm tra phòng & Bồi thường hư hỏng tài sản khi trả
CREATE TABLE [checkout_inspections] (
    [inspection_id] INT IDENTITY(1,1) PRIMARY KEY,
    [checkout_id] INT NOT NULL UNIQUE FOREIGN KEY REFERENCES [checkout_requests]([checkout_id]) ON DELETE CASCADE,
    [final_electric_meter] INT NOT NULL,
    [final_water_meter] INT NOT NULL,
    [damaged_equipments_description] NVARCHAR(MAX) NULL,
    [damage_compensation_amount] DECIMAL(18,2) DEFAULT 0,
    [unpaid_utilities_amount] DECIMAL(18,2) DEFAULT 0,
    [inspection_photo_url] NVARCHAR(500) NULL,
    [inspected_by] INT NOT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    [inspected_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 46. Phiếu hoàn tiền đặt cọc (Sau cấn trừ công nợ & hư hỏng)
CREATE TABLE [deposit_refund_vouchers] (
    [refund_id] INT IDENTITY(1,1) PRIMARY KEY,
    [checkout_id] INT NOT NULL UNIQUE FOREIGN KEY REFERENCES [checkout_requests]([checkout_id]),
    [original_deposit_amount] DECIMAL(18,2) NOT NULL,
    [deducted_debt_amount] DECIMAL(18,2) DEFAULT 0,
    [deducted_damage_amount] DECIMAL(18,2) DEFAULT 0,
    [actual_refund_amount] DECIMAL(18,2) NOT NULL,
    [unused_rent_credit] DECIMAL(18,2) NULL,
    [unused_rent_days] INT NULL,
    [final_electric_amount] DECIMAL(18,2) NULL,
    [final_water_amount] DECIMAL(18,2) NULL,
    [utility_from_date] DATE NULL,
    [utility_to_date] DATE NULL,
    [refund_date] DATETIME2 NULL,
    [status] NVARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK ([status] IN ('PENDING', 'REFUNDED'))
);

-- 47. Yêu cầu Sửa chữa Sự cố Điện / Nước / Thiết bị phòng
CREATE TABLE [maintenance_requests] (
    [request_id] INT IDENTITY(1,1) PRIMARY KEY,
    [room_id] INT NOT NULL FOREIGN KEY REFERENCES [rooms]([room_id]),
    [tenant_id] INT NULL FOREIGN KEY REFERENCES [tenants]([tenant_id]),
    [category] NVARCHAR(50) NOT NULL, -- ELECTRIC_ISSUE, WATER_ISSUE, APPLIANCE_REPAIR...
    [priced_items] NVARCHAR(MAX) NULL,
    [description] NVARCHAR(MAX) NOT NULL,
    [issue_photo_url] NVARCHAR(500) NULL,
    [priority] NVARCHAR(20) NOT NULL DEFAULT 'NORMAL' CHECK ([priority] IN ('LOW', 'NORMAL', 'URGENT')),
    [status] NVARCHAR(30) NOT NULL DEFAULT 'OPEN'
        CONSTRAINT [CK_maintenance_requests_status] CHECK ([status] IN ('OPEN', 'ASSIGNED', 'IN_PROGRESS', 'RESOLVED', 'CLOSED', 'REJECTED')),
    [charge_to] VARCHAR(10) NOT NULL DEFAULT 'UNDECIDED'
        CONSTRAINT [CK_maintenance_requests_charge_to] CHECK ([charge_to] IN ('LANDLORD', 'TENANT', 'UNDECIDED')),
    [charge_reason] NVARCHAR(255) NULL,
    [charge_confirmed_by] INT NULL CONSTRAINT [FK_maintenance_requests_charge_confirmed_by] REFERENCES [users]([user_id]),
    [charge_confirmed_at] DATETIME2 NULL,
    [reject_reason] NVARCHAR(255) NULL,
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

ALTER TABLE [fee_item_details] ADD CONSTRAINT [FK_fee_item_details_source_request]
    FOREIGN KEY ([source_request_id]) REFERENCES [maintenance_requests]([request_id]) ON DELETE NO ACTION;

-- 48. Phân công Nhân viên & Chi phí Sửa chữa Sự cố
CREATE TABLE [maintenance_logs] (
    [maintenance_log_id] INT IDENTITY(1,1) PRIMARY KEY,
    [request_id] INT NOT NULL FOREIGN KEY REFERENCES [maintenance_requests]([request_id]) ON DELETE CASCADE,
    [assigned_staff_id] INT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    [repair_cost] DECIMAL(18,2) DEFAULT 0,
    [tenant_rating] INT NULL CHECK ([tenant_rating] BETWEEN 1 AND 5),
    [resolution_notes] NVARCHAR(MAX) NULL,
    [completed_at] DATETIME2 NULL
);

-- ============================================================================
-- PHÂN HỆ 11: BỔ SUNG CHO CÁC USECASE CHƯA CÓ BẢNG (EXTENSIONS) - 8 BẢNG
-- ============================================================================

-- 49. Phương tiện của khách thuê (Usecase 34)
CREATE TABLE [tenant_vehicles] (
    [vehicle_id] INT IDENTITY(1,1) PRIMARY KEY,
    [tenant_id] INT NOT NULL FOREIGN KEY REFERENCES [tenants]([tenant_id]) ON DELETE CASCADE,
    [license_plate] VARCHAR(20) NOT NULL,
    [plate_normalized] VARCHAR(20) NULL, -- chữ hoa, chỉ chữ và số; duy nhất khi có giá trị
    [resident_id] INT NULL, -- xe của người ở cùng (tenant_id vẫn là người đứng tên hợp đồng)
    [vehicle_type] NVARCHAR(20) NOT NULL CHECK ([vehicle_type] IN ('MOTORBIKE', 'BICYCLE', 'ELECTRIC_BIKE', 'CAR', 'OTHER')),
    [brand] NVARCHAR(50) NULL,
    [color] NVARCHAR(30) NULL,
    [is_active] BIT NOT NULL DEFAULT 1,
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE(),
    CONSTRAINT [UQ_vehicle_plate] UNIQUE([license_plate])
);
ALTER TABLE [tenant_vehicles] ADD CONSTRAINT [FK_tenant_vehicles_resident]
    FOREIGN KEY ([resident_id]) REFERENCES [room_residents]([resident_id]);

-- 50. Danh mục nhóm sự cố & nhóm thiết bị (Usecase 113)
CREATE TABLE [incident_categories] (
    [category_id] INT IDENTITY(1,1) PRIMARY KEY,
    [category_code] VARCHAR(50) NOT NULL UNIQUE, -- ELECTRIC_ISSUE, WATER_ISSUE, AIR_CONDITIONER...
    [category_name] NVARCHAR(100) NOT NULL,
    [category_type] VARCHAR(20) NOT NULL CHECK ([category_type] IN ('INCIDENT', 'EQUIPMENT')),
    [description] NVARCHAR(255) NULL,
    [is_active] BIT NOT NULL DEFAULT 1
);

CREATE TABLE dbo.repair_prices (
    price_id INT IDENTITY(1,1) PRIMARY KEY,
    category_id INT NOT NULL REFERENCES dbo.incident_categories(category_id),
    item_name NVARCHAR(120) NOT NULL,
    unit_price DECIMAL(14,0) NOT NULL CHECK (unit_price >= 0),
    unit NVARCHAR(20) NOT NULL CHECK (unit IN (N'lần', N'cái', N'm²')),
    payer VARCHAR(10) NOT NULL CHECK (payer IN ('LANDLORD', 'TENANT')),
    is_active BIT NOT NULL DEFAULT 1
);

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

-- 51. Yêu cầu sử dụng thêm / lắp đặt thiết bị trong phòng (Usecase 108)
CREATE TABLE [room_equipment_requests] (
    [equipment_request_id] INT IDENTITY(1,1) PRIMARY KEY,
    [room_id] INT NOT NULL FOREIGN KEY REFERENCES [rooms]([room_id]),
    [tenant_id] INT NOT NULL FOREIGN KEY REFERENCES [tenants]([tenant_id]),
    [category_id] INT NULL FOREIGN KEY REFERENCES [incident_categories]([category_id]),
    [equipment_name] NVARCHAR(100) NOT NULL, -- Máy lạnh, Máy giặt, Bếp từ...
    [request_type] VARCHAR(20) NOT NULL CHECK ([request_type] IN ('INSTALL', 'EXTRA_USAGE')),
    [estimated_monthly_fee] DECIMAL(18,2) DEFAULT 0,
    [status] NVARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK ([status] IN ('PENDING', 'APPROVED', 'REJECTED', 'INSTALLED', 'REMOVED')),
    [reviewed_by] INT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    [note] NVARCHAR(255) NULL,
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 52. Phí tiện ích bổ sung theo phòng (thiết bị điện, dịch vụ theo kỳ) (Usecase 109)
CREATE TABLE [room_addon_fees] (
    [addon_fee_id] INT IDENTITY(1,1) PRIMARY KEY,
    [room_id] INT NOT NULL FOREIGN KEY REFERENCES [rooms]([room_id]) ON DELETE CASCADE,
    [equipment_request_id] INT NULL FOREIGN KEY REFERENCES [room_equipment_requests]([equipment_request_id]),
    [fee_name] NVARCHAR(100) NOT NULL,
    [amount] DECIMAL(18,2) NOT NULL,
    [billing_cycle_months] INT NOT NULL DEFAULT 1,
    [start_date] DATE NOT NULL,
    [end_date] DATE NULL,
    [is_active] BIT NOT NULL DEFAULT 1
);

-- 53. Chi phí vận hành khu trọ (bảo trì, vệ sinh, thuế...) (Usecase 117, 118)
CREATE TABLE [operating_expenses] (
    [expense_id] INT IDENTITY(1,1) PRIMARY KEY,
    [property_id] INT NOT NULL FOREIGN KEY REFERENCES [properties]([property_id]),
    [expense_category] NVARCHAR(50) NOT NULL, -- Bảo trì, Vệ sinh, Thuế, Điện nước chung...
    [description] NVARCHAR(255) NULL,
    [amount] DECIMAL(18,2) NOT NULL,
    [expense_date] DATE NOT NULL,
    [receipt_url] NVARCHAR(500) NULL,
    [recorded_by] INT NOT NULL FOREIGN KEY REFERENCES [users]([user_id]),
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 54. Tài khoản ngân hàng & mã QR nhận tiền (Usecase 119)
CREATE TABLE [bank_accounts] (
    [bank_account_id] INT IDENTITY(1,1) PRIMARY KEY,
    [property_id] INT NOT NULL FOREIGN KEY REFERENCES [properties]([property_id]) ON DELETE CASCADE,
    [bank_name] NVARCHAR(100) NOT NULL,
    [account_number] VARCHAR(30) NOT NULL,
    [account_holder] NVARCHAR(100) NOT NULL,
    [qr_image_url] NVARCHAR(500) NULL,
    [is_default] BIT NOT NULL DEFAULT 0,
    [is_active] BIT NOT NULL DEFAULT 1
);

-- 55. Mẫu thông báo & kênh gửi (email, website) (Usecase 121)
CREATE TABLE [notification_templates] (
    [notif_template_id] INT IDENTITY(1,1) PRIMARY KEY,
    [template_code] VARCHAR(50) NOT NULL, -- INVOICE_ISSUED, DEBT_REMINDER_1, CONTRACT_EXPIRING...
    [channel] VARCHAR(20) NOT NULL CHECK ([channel] IN ('EMAIL', 'SMS', 'SYSTEM_APP')),
    [subject] NVARCHAR(200) NULL,
    [content] NVARCHAR(MAX) NOT NULL,
    [is_active] BIT NOT NULL DEFAULT 1,
    CONSTRAINT [UQ_notif_template_channel] UNIQUE([template_code], [channel])
);

-- 56. Trung tâm thông báo của người dùng (xem, đánh dấu đã đọc, xóa) (Usecase 123)
CREATE TABLE [user_notifications] (
    [user_notification_id] INT IDENTITY(1,1) PRIMARY KEY,
    [user_id] INT NOT NULL FOREIGN KEY REFERENCES [users]([user_id]) ON DELETE CASCADE,
    [notif_template_id] INT NULL FOREIGN KEY REFERENCES [notification_templates]([notif_template_id]),
    [title] NVARCHAR(200) NOT NULL,
    [content] NVARCHAR(MAX) NOT NULL,
    [reference_type] VARCHAR(30) NULL, -- INVOICE, CONTRACT, DEBT, MAINTENANCE...
    [reference_id] INT NULL,
    [is_read] BIT NOT NULL DEFAULT 0,
    [created_at] DATETIME2 NOT NULL DEFAULT GETDATE()
);

-- 57. Biên bản nhận phòng / bàn giao khi bắt đầu thuê (Usecase 124)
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
GO

-- ============================================================================
-- TẠO INDEXES TỐI ƯU HIỆU NĂNG CHO BẢNG TÍNH TIỀN, HÓA ĐƠN & CÔNG NỢ
-- ============================================================================

-- Index tra cứu chỉ số điện nước theo Kỳ và Phòng
CREATE INDEX IX_meter_readings_period_room ON [meter_readings] ([period_id], [room_id]);

-- Index tra cứu Hóa đơn theo Trạng thái thanh toán & Ngày đến hạn
CREATE INDEX IX_invoices_status_duedate ON [invoices] ([payment_status], [due_date]);

-- Index tra cứu Công nợ theo Khách thuê & Trạng thái nợ
CREATE INDEX IX_tenant_debts_status ON [tenant_debts] ([tenant_id], [debt_status]);

-- Index tra cứu Hợp đồng đang hiệu lực theo Phòng
CREATE INDEX IX_rental_contracts_room_status ON [rental_contracts] ([room_id], [status]);

-- Index phục vụ lọc và tra cứu phòng trọ nhanh
CREATE INDEX IX_rooms_property_status ON [rooms] ([property_id], [status]);
GO

-- SQL Server coi nhiều NULL là trùng nhau trong UNIQUE thường => chỉ 1 user được để trống email/SĐT.
-- Dùng filtered unique index: chỉ ép duy nhất với giá trị khác NULL.
SET QUOTED_IDENTIFIER ON;
GO
CREATE UNIQUE INDEX UX_users_email ON [users] ([email]) WHERE [email] IS NOT NULL;
CREATE UNIQUE INDEX UX_users_phone ON [users] ([phone_number]) WHERE [phone_number] IS NOT NULL;
CREATE UNIQUE INDEX UX_payment_transactions_code ON [payment_transactions] ([transaction_code]) WHERE [transaction_code] IS NOT NULL;
CREATE UNIQUE INDEX UX_fee_item_source_request ON [fee_item_details] ([source_request_id]) WHERE [source_request_id] IS NOT NULL;
CREATE UNIQUE INDEX UX_fee_item_source_charge ON [fee_item_details] ([source_charge_id]) WHERE [source_charge_id] IS NOT NULL;
CREATE UNIQUE INDEX UX_tenant_vehicles_plate_norm ON [tenant_vehicles] ([plate_normalized]) WHERE [plate_normalized] IS NOT NULL;
CREATE INDEX IX_contract_charges_contract ON [contract_charges] ([contract_id], [status], [charge_id]);
-- Mỗi phòng chỉ có một hợp đồng đang chiếm phòng.
CREATE UNIQUE INDEX UX_rental_contracts_room_occupying
    ON [rental_contracts] ([room_id])
    WHERE [status] IN ('DRAFT', 'PENDING_TENANT_SIGN', 'CHANGE_REQUESTED', 'PENDING_LANDLORD_SIGN',
        'ACTIVE', 'EXPIRING_SOON', 'EXPIRED');
GO

-- 57. Loai phong (UC16)
CREATE TABLE [room_types] (
 [room_type_id] INT IDENTITY(1,1) PRIMARY KEY,
 [property_id] INT NOT NULL FOREIGN KEY REFERENCES [properties]([property_id]) ON DELETE CASCADE,
 [type_name] NVARCHAR(100) NOT NULL,
 [description] NVARCHAR(255) NULL,
 [default_rent_price] DECIMAL(18,2) NOT NULL,
 [default_deposit_amount] DECIMAL(18,2) NOT NULL,
 CONSTRAINT [UQ_room_type_property_name] UNIQUE([property_id], [type_name])
);

ALTER TABLE [rooms] ADD [room_type_id] INT NULL
    CONSTRAINT [FK_rooms_room_type] FOREIGN KEY REFERENCES [room_types]([room_type_id]);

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
GO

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

SET NOEXEC OFF;
GO

-- ============================================================================
-- PHẦN 1B: NÂNG CẤP DATABASE CŨ (patch 01 đến 34), mỗi patch chạy lại an toàn
-- ============================================================================

-- ---- patch_01_users_unique.sql
-- ============================================================================
-- PATCH 01: cho phép nhiều user để trống email/SĐT (UNIQUE thường chỉ cho 1 NULL).
-- Dành cho DB ĐÃ TẠO TRƯỚC ĐÓ bằng group-7.sql cũ. DB mới tạo từ group-7.sql hiện tại không cần chạy.
-- Chạy lại nhiều lần vẫn an toàn.
-- ============================================================================
USE [MiniBoardingHouseDB];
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

-- ---- patch_02_checkin_inspections.sql
-- ============================================================================
-- PATCH 02: thêm bảng checkin_inspections (UC124 Biên bản nhận phòng, entity CheckinInspection của Chi).
-- Dành cho DB ĐÃ TẠO TRƯỚC ĐÓ bằng group-7.sql cũ. DB mới tạo từ group-7.sql hiện tại đã có bảng này, không cần chạy.
-- Chạy lại nhiều lần vẫn an toàn.
-- ============================================================================
USE [MiniBoardingHouseDB];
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

-- ---- patch_03_must_change_password.sql
-- Mật khẩu tạm (cấp tài khoản người thuê, thêm nhân viên, cấp lại mật khẩu) bắt đổi ở lần đăng nhập đầu.
-- Chạy lại nhiều lần an toàn. Chạy 1 lần trên mỗi máy đã có DB cũ, TRƯỚC khi chạy app bản mới.
USE [MiniBoardingHouseDB];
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

-- ---- patch_04_fee_per_contract.sql
-- Phòng đổi khách giữa tháng: cho phép mỗi hợp đồng có 1 bảng tính trong cùng kỳ (trước đây 1 bảng tính / phòng / kỳ).
-- Chạy lại nhiều lần an toàn. Chạy 1 lần trên mỗi máy đã có DB cũ, TRƯỚC khi chạy app bản mới.
USE [MiniBoardingHouseDB];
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

-- ---- patch_05_incident_categories.sql
-- Nạp sẵn nhóm sự cố (INCIDENT) và nhóm thiết bị (EQUIPMENT). Trước đây không có dòng nào nên nút "Báo sự cố" của người thuê
-- luôn lỗi "Nhóm sự cố ... không tồn tại hoặc đã tắt". 7 mã INCIDENT khớp danh sách trong giao diện người thuê (me.ts).
-- Chạy lại nhiều lần an toàn (chỉ thêm mã chưa có, không sửa mã đã có). Chạy 1 lần trên mỗi máy đã có DB cũ.
USE [MiniBoardingHouseDB];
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

-- ---- patch_06_room_types.sql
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

-- ---- patch_07_assign_room_types.sql
-- Chạy trong cơ sở dữ liệu Stayly sau patch 06.
IF COL_LENGTH(N'dbo.rooms', N'room_type_id') IS NULL
    ALTER TABLE dbo.rooms ADD room_type_id INT NULL;

IF OBJECT_ID(N'dbo.FK_rooms_room_type', N'F') IS NULL
    ALTER TABLE dbo.rooms ADD CONSTRAINT FK_rooms_room_type
        FOREIGN KEY (room_type_id) REFERENCES dbo.room_types(room_type_id);
GO

-- ---- patch_08_standard_furnishings.sql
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

-- ---- patch_09_room_meter_changes.sql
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

-- ---- patch_10_guest_booking_holds.sql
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

-- ---- patch_11_room_cleaning_status.sql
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

-- ---- patch_12_tenant_residence_dates.sql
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

-- ---- patch_13_contract_service_terms.sql
IF COL_LENGTH(N'dbo.rental_contracts', N'service_terms') IS NULL
    ALTER TABLE dbo.rental_contracts ADD service_terms NVARCHAR(255) NULL;
GO

-- ---- patch_14_transfer_closing_reading.sql
IF COL_LENGTH(N'dbo.meter_readings', N'closing_contract_id') IS NULL
    ALTER TABLE dbo.meter_readings ADD closing_contract_id INT NULL
        CONSTRAINT FK_meter_readings_closing_contract REFERENCES dbo.rental_contracts(contract_id);
GO

-- ---- patch_15_segmented_meter_readings.sql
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

-- ---- patch_16_job_settings.sql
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

-- ---- patch_17_resident_stay_info.sql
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

-- ---- patch_18_resident_id_card.sql
-- Anh CCCD (mat truoc / mat sau) cua nguoi o cung. Chay lai an toan. Chay voi -d MiniBoardingHouseDB.
SET XACT_ABORT ON;
BEGIN TRANSACTION;

IF COL_LENGTH(N'dbo.room_residents', N'id_front_image_url') IS NULL
    ALTER TABLE dbo.room_residents ADD id_front_image_url NVARCHAR(500) NULL;
IF COL_LENGTH(N'dbo.room_residents', N'id_back_image_url') IS NULL
    ALTER TABLE dbo.room_residents ADD id_back_image_url NVARCHAR(500) NULL;

COMMIT TRANSACTION;
GO

-- ---- patch_19_temp_residence.sql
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

-- ---- patch_20_repair_prices.sql
-- Chạy sau patch_05 để có nhóm sự cố cho bảng giá mẫu.
USE [MiniBoardingHouseDB];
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

-- ---- patch_21_payment_pending_cancelled.sql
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

-- ---- patch_22_receipt_contract_link.sql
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

-- ---- patch_23_room_one_live_contract.sql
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

-- ---- patch_24_contract_workflow.sql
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

-- ---- patch_25_contract_addenda.sql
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

-- ---- patch_26_repair_charge.sql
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

-- ---- patch_27_signed_scans.sql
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

-- ---- patch_28_contract_charges.sql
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

-- ---- patch_29_rent_billing_mode.sql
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

-- ---- patch_30_short_stay.sql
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

-- ---- patch_31_default_utility_terms.sql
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

-- ---- patch_32_contract_utility_prices.sql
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

-- ---- patch_33_contract_template_9_dieu.sql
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

-- ---- patch_34_utility_modes_moved_in_plate.sql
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

-- ############################################################################
-- PHẦN 2: DỮ LIỆU NỀN
-- ############################################################################

-- ============================================================================
-- SEED DỮ LIỆU MẪU (chạy SAU db/group-7.sql). Chạy lại nhiều lần vẫn an toàn.
-- Tài khoản mặc định (CHỈ DÙNG DEV/DEMO): admin@minihouse.local / Admin@123
-- ============================================================================
USE [MiniBoardingHouseDB];
GO
SET QUOTED_IDENTIFIER ON; -- bắt buộc khi bảng có filtered index (sqlcmd mặc định là OFF)
GO

-- Vai trò hệ thống
INSERT INTO [roles] ([role_code], [role_name], [description])
SELECT v.code, v.name, v.descr
FROM (VALUES
    ('LANDLORD',     N'Chủ nhà',            N'Toàn quyền hệ thống'),
    ('MANAGER',      N'Quản lý',            N'Quản lý phòng, khách thuê, hợp đồng, sự cố'),
    ('CASHIER',      N'Thu ngân',           N'Lập hóa đơn, thu tiền, theo dõi công nợ'),
    ('METER_READER', N'Nhân viên ghi số',   N'Ghi chỉ số điện nước'),
    ('TENANT',       N'Người thuê',         N'Xem phòng, hợp đồng, hóa đơn, công nợ của chính mình')
) AS v(code, name, descr)
WHERE NOT EXISTS (SELECT 1 FROM [roles] r WHERE r.[role_code] = v.code);
GO

-- Quyền chi tiết (xem / quản lý theo từng phân hệ)
INSERT INTO [permissions] ([permission_code], [permission_name], [module])
SELECT v.code, v.name, v.module
FROM (VALUES
    ('USER_VIEW',        N'Xem người dùng',            'USER'),
    ('USER_MANAGE',      N'Quản lý người dùng',        'USER'),
    ('PROPERTY_VIEW',    N'Xem khu trọ',               'PROPERTY'),
    ('PROPERTY_MANAGE',  N'Quản lý khu trọ, tầng',     'PROPERTY'),
    ('ROOM_VIEW',        N'Xem phòng',                 'ROOM'),
    ('ROOM_MANAGE',      N'Quản lý phòng',             'ROOM'),
    ('TENANT_VIEW',      N'Xem khách thuê',            'TENANT'),
    ('TENANT_MANAGE',    N'Quản lý khách thuê',        'TENANT'),
    ('CONTRACT_VIEW',    N'Xem hợp đồng',              'CONTRACT'),
    ('CONTRACT_MANAGE',  N'Quản lý hợp đồng',          'CONTRACT'),
    ('METER_VIEW',       N'Xem chỉ số điện nước',      'METER'),
    ('METER_WRITE',      N'Ghi chỉ số điện nước',      'METER'),
    ('RATE_MANAGE',      N'Quản lý đơn giá, phí',      'RATE'),
    ('BILLING_MANAGE',   N'Tính tiền hàng tháng',      'BILLING'),
    ('INVOICE_VIEW',     N'Xem hóa đơn',               'INVOICE'),
    ('INVOICE_MANAGE',   N'Lập, gửi hóa đơn',          'INVOICE'),
    ('PAYMENT_MANAGE',   N'Thu tiền, cấn trừ',         'PAYMENT'),
    ('DEBT_MANAGE',      N'Quản lý công nợ',           'DEBT'),
    ('CHECKOUT_MANAGE',  N'Trả phòng, hoàn cọc',       'CHECKOUT'),
    ('MAINTENANCE_MANAGE', N'Quản lý sự cố sửa chữa',  'MAINTENANCE'),
    ('EXPENSE_MANAGE',   N'Quản lý chi phí vận hành',  'EXPENSE'),
    ('REPORT_VIEW',      N'Xem báo cáo, dashboard',    'REPORT')
) AS v(code, name, module)
WHERE NOT EXISTS (SELECT 1 FROM [permissions] p WHERE p.[permission_code] = v.code);
GO

-- Tài khoản chủ nhà mặc định (mật khẩu Admin@123, băm BCrypt)
INSERT INTO [users] ([email], [password_hash], [full_name], [status])
SELECT 'admin@minihouse.local',
       '$2a$10$Pc6uubpMhGt6uuP/TqMCyulqTZc2GQVvfgNqWPYx7ciLqNtJzs3uy',
       N'Chủ nhà (admin)', 'ACTIVE'
WHERE NOT EXISTS (SELECT 1 FROM [users] WHERE [email] = 'admin@minihouse.local');
GO

INSERT INTO [user_roles] ([user_id], [role_id])
SELECT u.[user_id], r.[role_id]
FROM [users] u CROSS JOIN [roles] r
WHERE u.[email] = 'admin@minihouse.local' AND r.[role_code] = 'LANDLORD'
  AND NOT EXISTS (SELECT 1 FROM [user_roles] ur WHERE ur.[user_id] = u.[user_id] AND ur.[role_id] = r.[role_id]);
GO

-- Nhóm sự cố (7 mã khớp giao diện người thuê me.ts) và nhóm thiết bị; chạy lại an toàn. Xem thêm db/patch_05_incident_categories.sql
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

-- ############################################################################
-- PHẦN 3: DỮ LIỆU GIẢ ĐỊNH DÀY ĐỂ TEST (chỉ nạp khi database còn trống)
-- ############################################################################

-- ============================================================================
-- DỮ LIỆU GIẢ ĐỊNH DÀY ĐỂ TEST (tự sinh bằng db/tools/gen_sample_data.py, đừng sửa tay).
-- Chạy SAU group-7.sql, patch 01 đến 34 và seed.sql, trên DATABASE TRỐNG (chưa có khu trọ, khách, hợp đồng): nếu đã có dữ liệu thì tự bỏ qua.
-- Mốc thời gian: hôm nay là 27/11/2026, hóa đơn từ tháng 06 đến 11/2026.
--
-- 2 khu trọ: Hoa Sen (24 phòng, 3 tầng) và Bình Minh (12 phòng, 2 tầng). 36 phòng, 46 khách, 36 hợp đồng
-- (ACTIVE / EXPIRING_SOON / EXPIRED / TERMINATED), 150 hóa đơn đủ trạng thái (đã trả, trả một phần, quá hạn, hủy, trả muộn,
-- giao dịch bị hoàn tác và giao dịch chờ xác nhận), công nợ (bình thường, quá hạn, nợ kéo dài, đã xong), nhắc nợ, cấn trừ trả trước,
-- sự cố, yêu cầu thiết bị + phụ phí, đặt phòng và giữ chỗ, yêu cầu trả phòng đủ 4 trạng thái, người ở cùng (đã/chưa khai tạm trú),
-- biên bản nhận phòng, chi phí vận hành, thông báo, nhật ký. Mỗi hợp đồng có một phiên bản và hai chữ ký LEGACY.
-- Hợp đồng mẫu chưa có phụ lục; chữ ký LEGACY có addendum_id NULL.
--
-- TÀI KHOẢN (mật khẩu chung Admin@123):
--   admin@minihouse.local   Chủ nhà (toàn quyền)
--   quanly@minihouse.local  Quản lý        thungan@minihouse.local  Thu ngân        ghidien@minihouse.local  Ghi điện nước
--   quanly2@minihouse.local bị KHÓA        nvcu@minihouse.local     chưa kích hoạt
--   Người thuê đăng nhập bằng SĐT: 0998470807 (H102), 0964070449 (H106), 0962467883 (H304), 0993902933 (B106)
--   (còn 8 khách khác có tài khoản, và 1 tài khoản người thuê cũ bị khóa; SĐT 0950222821 (H302) và 0927777887 (H107) đang dùng mật khẩu tạm, bắt đổi lần đầu)
--
-- TÌNH HUỐNG ĐÁNG CHÚ Ý:
--   Hoa Sen tháng 11: đã có chỉ số điện nước nhưng CHƯA tính tiền -> tự làm 5 bước "Tính tiền tháng" (3 phòng chỉ số chưa xác nhận, có điện nước chung cần phân bổ).
--   Bình Minh tháng 11: đã phát hành hóa đơn (3 đã trả, 1 trả một phần, 5 chưa trả).
--   H304: nợ kéo dài (tháng 9 + 10), có phạt trễ hạn và đủ 3 mức nhắc nợ.   H105: giao dịch bị hoàn tác rồi thu lại.
--   H301: hóa đơn có giao dịch QR chờ xác nhận.   H102: cấn trừ tiền trả trước.   H206: hóa đơn tháng 9 đã hủy.
--   H303: vừa trả phòng xong (hoàn cọc đã chi, phòng trống).   H306: đang kiểm tra trả phòng.   H203: chờ xác nhận trả phòng.
--   H101, B101: hợp đồng hết hạn khách vẫn ở.   H102, H201, H208, H305, B202: sắp hết hạn.   người ở cùng quá hạn khai tạm trú: H108, H201, H204, H306; sắp tới hạn: H304.
--   H107, H302, B205: hợp đồng hiện hành thiếu ảnh chữ ký khách.   H107: mới thu một nửa tiền cọc.   H308, H207: đang giữ chỗ.   H206 đang sửa chữa, B203 tạm ngưng.
-- ============================================================================
SET QUOTED_IDENTIFIER ON;
GO

IF (SELECT COUNT(*) FROM [users]) <> 1 OR NOT EXISTS (SELECT 1 FROM [users] WHERE [user_id] = 1 AND [email] = 'admin@minihouse.local')
   OR EXISTS (SELECT 1 FROM [properties]) OR EXISTS (SELECT 1 FROM [tenants]) OR EXISTS (SELECT 1 FROM [rental_contracts])
    PRINT N'Database đã có dữ liệu (hoặc chưa chạy seed.sql): bỏ qua dữ liệu mẫu test.';
ELSE
BEGIN
    SET XACT_ABORT ON;
    BEGIN TRAN;
    DECLARE @pwd NVARCHAR(255) = (SELECT [password_hash] FROM [users] WHERE [user_id] = 1);
    -- users: 20 dòng
    SET IDENTITY_INSERT [users] ON;
    INSERT INTO [users] ([user_id], [email], [phone_number], [password_hash], [full_name], [status], [must_change_password], [created_at], [updated_at]) VALUES
    (2, N'quanly@minihouse.local', N'0903000002', @pwd, N'Lê Thị Thu Hà', N'ACTIVE', 0, '2026-05-20 09:00:00', '2026-05-20 09:00:00'),
    (3, N'thungan@minihouse.local', N'0903000003', @pwd, N'Nguyễn Văn Tài', N'ACTIVE', 0, '2026-05-20 09:00:00', '2026-05-20 09:00:00'),
    (4, N'ghidien@minihouse.local', N'0903000004', @pwd, N'Trần Minh Khôi', N'ACTIVE', 0, '2026-05-20 09:00:00', '2026-05-20 09:00:00'),
    (5, N'quanly2@minihouse.local', N'0903000005', @pwd, N'Phạm Quốc Bảo', N'LOCKED', 0, '2026-05-20 09:00:00', '2026-05-20 09:00:00'),
    (6, N'nvcu@minihouse.local', N'0903000006', @pwd, N'Võ Thị Kim Ngân', N'INACTIVE', 0, '2026-05-20 09:00:00', '2026-05-20 09:00:00'),
    (7, NULL, N'0998470807', @pwd, N'Bùi Anh Sơn', N'ACTIVE', 0, '2025-12-11 12:00:00', '2025-12-11 12:00:00'),
    (8, NULL, N'0912517291', @pwd, N'Lý Ngọc Châu', N'ACTIVE', 0, '2026-02-01 12:00:00', '2026-02-01 12:00:00'),
    (9, NULL, N'0978874263', @pwd, N'Hoàng Gia Phong', N'ACTIVE', 0, '2026-04-10 12:00:00', '2026-04-10 12:00:00'),
    (10, NULL, N'0964070449', @pwd, N'Đặng Hoài Hoa', N'ACTIVE', 0, '2025-08-01 12:00:00', '2025-08-01 12:00:00'),
    (11, NULL, N'0993202221', @pwd, N'Võ Văn Lâm', N'ACTIVE', 0, '2025-12-02 12:00:00', '2025-12-02 12:00:00'),
    (12, NULL, N'0901338491', @pwd, N'Vũ Ngọc Vy', N'ACTIVE', 0, '2026-03-15 12:00:00', '2026-03-15 12:00:00'),
    (13, NULL, N'0962158354', @pwd, N'Phan Quốc Phúc', N'ACTIVE', 0, '2026-07-01 12:00:00', '2026-07-01 12:00:00'),
    (14, NULL, N'0962467883', @pwd, N'Nguyễn Văn Hậu', N'ACTIVE', 0, '2026-02-20 12:00:00', '2026-02-20 12:00:00'),
    (15, NULL, N'0975733080', @pwd, N'Hoàng Gia Đông', N'ACTIVE', 0, '2025-11-11 12:00:00', '2025-11-11 12:00:00'),
    (16, NULL, N'0933231884', @pwd, N'Dương Quốc Nam', N'ACTIVE', 0, '2026-03-01 12:00:00', '2026-03-01 12:00:00'),
    (17, NULL, N'0993902933', @pwd, N'Võ Văn Đông', N'ACTIVE', 0, '2026-09-15 12:00:00', '2026-09-15 12:00:00'),
    (18, NULL, N'0945638048', @pwd, N'Ngô Kim Giang', N'ACTIVE', 0, '2026-01-10 12:00:00', '2026-01-10 12:00:00'),
    (19, NULL, N'0950222821', @pwd, N'Đỗ Mai Vy', N'ACTIVE', 1, '2026-10-05 12:00:00', '2026-10-05 12:00:00'),
    (20, NULL, N'0927777887', @pwd, N'Dương Quốc Sơn', N'ACTIVE', 1, '2026-11-03 12:00:00', '2026-11-03 12:00:00'),
    (21, NULL, N'0919525189', @pwd, N'Trần Hoài Dung', N'LOCKED', 0, '2026-01-01 12:00:00', '2026-10-31 12:00:00');
    SET IDENTITY_INSERT [users] OFF;
    -- user_roles
    INSERT INTO [user_roles] ([user_id], [role_id])
    SELECT v.uid, r.[role_id] FROM (VALUES (2, 'MANAGER'), (3, 'CASHIER'), (4, 'METER_READER'), (5, 'MANAGER'), (6, 'CASHIER'), (7, 'TENANT'), (8, 'TENANT'), (9, 'TENANT'), (10, 'TENANT'), (11, 'TENANT'), (12, 'TENANT'), (13, 'TENANT'), (14, 'TENANT'), (15, 'TENANT'), (16, 'TENANT'), (17, 'TENANT'), (18, 'TENANT'), (19, 'TENANT'), (20, 'TENANT'), (21, 'TENANT')) v(uid, code) JOIN [roles] r ON r.[role_code] = v.code;
    -- properties: 2 dòng
    SET IDENTITY_INSERT [properties] ON;
    INSERT INTO [properties] ([property_id], [landlord_id], [property_name], [address], [total_floors], [support_phone], [created_at]) VALUES
    (1, 1, N'Khu trọ Hoa Sen', N'45 Huỳnh Tấn Phát, phường Tân Thuận Đông, Quận 7, TP.HCM', 3, N'0901234567', '2025-05-01 09:00:00'),
    (2, 1, N'Khu trọ Bình Minh', N'18 đường số 9, phường Linh Trung, TP. Thủ Đức, TP.HCM', 2, N'0907654321', '2025-05-01 09:00:00');
    SET IDENTITY_INSERT [properties] OFF;
    -- property_floors: 5 dòng
    SET IDENTITY_INSERT [property_floors] ON;
    INSERT INTO [property_floors] ([floor_id], [property_id], [floor_number], [floor_name]) VALUES
    (1, 1, 1, N'Tầng 1'),
    (2, 1, 2, N'Tầng 2'),
    (3, 1, 3, N'Tầng 3'),
    (4, 2, 1, N'Tầng 1'),
    (5, 2, 2, N'Tầng 2');
    SET IDENTITY_INSERT [property_floors] OFF;
    -- room_types: 5 dòng
    SET IDENTITY_INSERT [room_types] ON;
    INSERT INTO [room_types] ([room_type_id], [property_id], [type_name], [description], [default_rent_price], [default_deposit_amount]) VALUES
    (1, 1, N'Phòng đơn', N'20 m², 1 giường, ban công nhỏ', 2800000, 2800000),
    (2, 1, N'Phòng đôi', N'28 m², 2 giường, bếp riêng', 3600000, 3600000),
    (3, 1, N'Studio gác lửng', N'32 m², gác lửng, bếp và tủ lạnh', 4300000, 4300000),
    (4, 2, N'Phòng thường', N'18 m², 1 giường', 2500000, 2500000),
    (5, 2, N'Phòng rộng', N'26 m², ban công, bếp', 3200000, 3200000);
    SET IDENTITY_INSERT [room_types] OFF;
    -- rooms: 36 dòng
    SET IDENTITY_INSERT [rooms] ON;
    INSERT INTO [rooms] ([room_id], [property_id], [floor_id], [room_code], [area_sqm], [max_occupants], [base_rent_price], [deposit_amount], [initial_electric_meter], [initial_water_meter], [status], [created_at], [room_type_id]) VALUES
    (1, 1, 1, N'H101', 21, 2, 2800000, 2800000, 1000, 100, N'RENTED', '2025-05-10 09:00:00', 1),
    (2, 1, 1, N'H102', 22, 2, 2800000, 2800000, 1037, 111, N'RENTED', '2025-05-10 09:00:00', 1),
    (3, 1, 1, N'H103', 20, 2, 2800000, 2800000, 1074, 122, N'RENTED', '2025-05-10 09:00:00', 1),
    (4, 1, 1, N'H104', 21, 2, 2800000, 2800000, 1111, 133, N'VACANT', '2025-05-10 09:00:00', 1),
    (5, 1, 1, N'H105', 30, 4, 3600000, 3600000, 1148, 144, N'RENTED', '2025-05-10 09:00:00', 2),
    (6, 1, 1, N'H106', 28, 4, 3600000, 3600000, 1185, 155, N'RENTED', '2025-05-10 09:00:00', 2),
    (7, 1, 1, N'H107', 33, 3, 4300000, 4300000, 1222, 166, N'RENTED', '2025-05-10 09:00:00', 3),
    (8, 1, 1, N'H108', 34, 3, 4300000, 4300000, 1259, 177, N'RENTED', '2025-05-10 09:00:00', 3),
    (9, 1, 2, N'H201', 21, 2, 2900000, 2900000, 1296, 188, N'RENTED', '2025-05-10 09:00:00', 1),
    (10, 1, 2, N'H202', 22, 2, 2900000, 2900000, 1333, 109, N'RENTED', '2025-05-10 09:00:00', 1),
    (11, 1, 2, N'H203', 20, 2, 2900000, 2900000, 1370, 120, N'RENTED', '2025-05-10 09:00:00', 1),
    (12, 1, 2, N'H204', 21, 2, 2900000, 2900000, 1407, 131, N'RENTED', '2025-05-10 09:00:00', 1),
    (13, 1, 2, N'H205', 30, 4, 3700000, 3700000, 1444, 142, N'RENTED', '2025-05-10 09:00:00', 2),
    (14, 1, 2, N'H206', 28, 4, 3700000, 3700000, 1481, 153, N'REPAIRING', '2025-05-10 09:00:00', 2),
    (15, 1, 2, N'H207', 33, 3, 4400000, 4400000, 1518, 164, N'VACANT', '2025-05-10 09:00:00', 3),
    (16, 1, 2, N'H208', 34, 3, 4400000, 4400000, 1555, 175, N'RENTED', '2025-05-10 09:00:00', 3),
    (17, 1, 3, N'H301', 21, 2, 3000000, 3000000, 1592, 186, N'RENTED', '2025-05-10 09:00:00', 1),
    (18, 1, 3, N'H302', 22, 2, 3000000, 3000000, 1029, 107, N'RENTED', '2025-05-10 09:00:00', 1),
    (19, 1, 3, N'H303', 20, 2, 3000000, 3000000, 1066, 118, N'VACANT', '2025-05-10 09:00:00', 1),
    (20, 1, 3, N'H304', 21, 2, 3000000, 3000000, 1103, 129, N'RENTED', '2025-05-10 09:00:00', 1),
    (21, 1, 3, N'H305', 30, 4, 3800000, 3800000, 1140, 140, N'RENTED', '2025-05-10 09:00:00', 2),
    (22, 1, 3, N'H306', 28, 4, 3800000, 3800000, 1177, 151, N'RENTED', '2025-05-10 09:00:00', 2),
    (23, 1, 3, N'H307', 33, 3, 4500000, 4500000, 1214, 162, N'RENTED', '2025-05-10 09:00:00', 3),
    (24, 1, 3, N'H308', 34, 3, 4500000, 4500000, 1251, 173, N'VACANT', '2025-05-10 09:00:00', 3),
    (25, 2, 4, N'B101', 19, 2, 2500000, 2500000, 1288, 184, N'RENTED', '2025-05-10 09:00:00', 4),
    (26, 2, 4, N'B102', 20, 2, 2500000, 2500000, 1325, 105, N'RENTED', '2025-05-10 09:00:00', 4),
    (27, 2, 4, N'B103', 18, 2, 2500000, 2500000, 1362, 116, N'RENTED', '2025-05-10 09:00:00', 4),
    (28, 2, 4, N'B104', 19, 2, 2500000, 2500000, 1399, 127, N'VACANT', '2025-05-10 09:00:00', 4),
    (29, 2, 4, N'B105', 28, 3, 3200000, 3200000, 1436, 138, N'RENTED', '2025-05-10 09:00:00', 5),
    (30, 2, 4, N'B106', 26, 3, 3200000, 3200000, 1473, 149, N'RENTED', '2025-05-10 09:00:00', 5),
    (31, 2, 5, N'B201', 19, 2, 2500000, 2500000, 1510, 160, N'RENTED', '2025-05-10 09:00:00', 4),
    (32, 2, 5, N'B202', 20, 2, 2500000, 2500000, 1547, 171, N'RENTED', '2025-05-10 09:00:00', 4),
    (33, 2, 5, N'B203', 18, 2, 2500000, 2500000, 1584, 182, N'SUSPENDED', '2025-05-10 09:00:00', 4),
    (34, 2, 5, N'B204', 19, 2, 2500000, 2500000, 1021, 103, N'RENTED', '2025-05-10 09:00:00', 4),
    (35, 2, 5, N'B205', 28, 3, 3200000, 3200000, 1058, 114, N'RENTED', '2025-05-10 09:00:00', 5),
    (36, 2, 5, N'B206', 26, 3, 3200000, 3200000, 1095, 125, N'VACANT', '2025-05-10 09:00:00', 5);
    SET IDENTITY_INSERT [rooms] OFF;
    -- room_furnishings: 178 dòng
    SET IDENTITY_INSERT [room_furnishings] ON;
    INSERT INTO [room_furnishings] ([furnishing_id], [room_id], [item_name], [quantity], [condition_status], [notes]) VALUES
    (1, 1, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (2, 1, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (3, 1, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (4, 1, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (5, 1, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (6, 2, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (7, 2, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (8, 2, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (9, 2, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (10, 2, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (11, 3, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (12, 3, N'Tủ quần áo gỗ 2 cánh', 1, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (13, 3, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (14, 3, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (15, 3, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (16, 4, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (17, 4, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (18, 4, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (19, 4, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (20, 4, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (21, 5, N'Giường ngủ gỗ 1m6', 2, N'Mới / Tốt', NULL),
    (22, 5, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (23, 5, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (24, 5, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (25, 5, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (26, 6, N'Giường ngủ gỗ 1m6', 2, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (27, 6, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (28, 6, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (29, 6, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (30, 6, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (31, 7, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (32, 7, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (33, 7, N'Bàn ghế làm việc', 1, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (34, 7, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (35, 7, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (36, 7, N'Tủ lạnh mini 90L', 1, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (37, 8, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (38, 8, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (39, 8, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (40, 8, N'Bình nóng lạnh Ariston 20L', 1, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (41, 8, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (42, 8, N'Tủ lạnh mini 90L', 1, N'Mới / Hoạt động tốt', NULL),
    (43, 9, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (44, 9, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (45, 9, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (46, 9, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (47, 9, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (48, 10, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (49, 10, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (50, 10, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (51, 10, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (52, 10, N'Máy lạnh Inverter 1.5 HP', 1, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (53, 11, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (54, 11, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (55, 11, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (56, 11, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (57, 11, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (58, 12, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (59, 12, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (60, 12, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (61, 12, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (62, 12, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (63, 13, N'Giường ngủ gỗ 1m6', 2, N'Mới / Tốt', NULL),
    (64, 13, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (65, 13, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (66, 13, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (67, 13, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (68, 14, N'Giường ngủ gỗ 1m6', 2, N'Mới / Tốt', NULL),
    (69, 14, N'Tủ quần áo gỗ 2 cánh', 1, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (70, 14, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (71, 14, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (72, 14, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (73, 15, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (74, 15, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (75, 15, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (76, 15, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (77, 15, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (78, 15, N'Tủ lạnh mini 90L', 1, N'Mới / Hoạt động tốt', NULL),
    (79, 16, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (80, 16, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (81, 16, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (82, 16, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (83, 16, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (84, 16, N'Tủ lạnh mini 90L', 1, N'Mới / Hoạt động tốt', NULL),
    (85, 17, N'Giường ngủ gỗ 1m6', 1, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (86, 17, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (87, 17, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (88, 17, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (89, 17, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (90, 18, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (91, 18, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (92, 18, N'Bàn ghế làm việc', 1, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (93, 18, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (94, 18, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (95, 19, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (96, 19, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (97, 19, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (98, 19, N'Bình nóng lạnh Ariston 20L', 1, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (99, 19, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (100, 20, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (101, 20, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (102, 20, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (103, 20, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (104, 20, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (105, 21, N'Giường ngủ gỗ 1m6', 2, N'Mới / Tốt', NULL),
    (106, 21, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (107, 21, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (108, 21, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (109, 21, N'Máy lạnh Inverter 1.5 HP', 1, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (110, 22, N'Giường ngủ gỗ 1m6', 2, N'Mới / Tốt', NULL),
    (111, 22, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (112, 22, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (113, 22, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (114, 22, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (115, 23, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (116, 23, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (117, 23, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (118, 23, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (119, 23, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (120, 23, N'Tủ lạnh mini 90L', 1, N'Mới / Hoạt động tốt', NULL),
    (121, 24, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (122, 24, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (123, 24, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (124, 24, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (125, 24, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (126, 24, N'Tủ lạnh mini 90L', 1, N'Mới / Hoạt động tốt', NULL),
    (127, 25, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (128, 25, N'Tủ quần áo gỗ 2 cánh', 1, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (129, 25, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (130, 25, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (131, 26, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (132, 26, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (133, 26, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (134, 26, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (135, 27, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (136, 27, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (137, 27, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (138, 27, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (139, 28, N'Giường ngủ gỗ 1m6', 1, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (140, 28, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (141, 28, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (142, 28, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (143, 29, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (144, 29, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (145, 29, N'Bàn ghế làm việc', 1, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (146, 29, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (147, 29, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (148, 30, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (149, 30, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (150, 30, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (151, 30, N'Bình nóng lạnh Ariston 20L', 1, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (152, 30, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (153, 31, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (154, 31, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (155, 31, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (156, 31, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (157, 32, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (158, 32, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (159, 32, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (160, 32, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (161, 33, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (162, 33, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (163, 33, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (164, 33, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (165, 34, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (166, 34, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (167, 34, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (168, 34, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (169, 35, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (170, 35, N'Tủ quần áo gỗ 2 cánh', 1, N'Mới / Tốt', NULL),
    (171, 35, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (172, 35, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (173, 35, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote'),
    (174, 36, N'Giường ngủ gỗ 1m6', 1, N'Mới / Tốt', NULL),
    (175, 36, N'Tủ quần áo gỗ 2 cánh', 1, N'Đã qua sử dụng, hoạt động tốt', N'Trầy xước nhẹ'),
    (176, 36, N'Bàn ghế làm việc', 1, N'Mới / Tốt', NULL),
    (177, 36, N'Bình nóng lạnh Ariston 20L', 1, N'Mới / Hoạt động tốt', NULL),
    (178, 36, N'Máy lạnh Inverter 1.5 HP', 1, N'Mới / Hoạt động tốt', N'Kèm remote');
    SET IDENTITY_INSERT [room_furnishings] OFF;
    -- contract_templates: 1 dòng
    SET IDENTITY_INSERT [contract_templates] ON;
    INSERT INTO [contract_templates] ([template_id], [template_name], [terms_content], [is_default]) VALUES
    (1, N'Hợp đồng thuê phòng trọ (mẫu 9 Điều)', N'Điều 6. Quyền và nghĩa vụ của Bên A
    6.1. Bên A có quyền: yêu cầu Bên B thanh toán đầy đủ, đúng hạn tiền thuê và các khoản phí đã thỏa thuận; yêu cầu Bên B giữ gìn tài sản và bồi thường thiệt hại do lỗi của Bên B; kiểm tra tình trạng phòng định kỳ mỗi tháng một lần, báo trước cho Bên B ít nhất 24 giờ (trừ trường hợp khẩn cấp); đơn phương chấm dứt hợp đồng khi Bên B vi phạm nghiêm trọng nghĩa vụ đã được nhắc nhở bằng văn bản mà không khắc phục.
    6.2. Bên A có nghĩa vụ: giao phòng đúng thời hạn và đúng hiện trạng đã thỏa thuận; bảo đảm Bên B sử dụng phòng ổn định trong thời hạn thuê; sửa chữa kịp thời các hư hỏng không do lỗi của Bên B; phối hợp, hỗ trợ Bên B thực hiện thủ tục đăng ký tạm trú và thực hiện thông báo lưu trú theo quy định.
    6.3. Chi phí sửa chữa: hư hỏng do hao mòn tự nhiên hoặc thiết bị cũ thì Bên A chịu; hư hỏng do Bên B gây ra thì Bên B chịu. Khoản Bên B chịu được Bên A xác nhận rồi cộng vào hóa đơn tháng.
    Điều 7. Quyền và nghĩa vụ của Bên B
    7.1. Bên B có quyền: nhận bàn giao phòng và tài sản đúng thỏa thuận; sử dụng phòng làm nơi ở ổn định trong thời hạn thuê; yêu cầu Bên A sửa chữa kịp thời các hư hỏng không do lỗi của mình; không phải bồi thường phần hao mòn do sử dụng bình thường.
    7.2. Bên B có nghĩa vụ: thanh toán đầy đủ, đúng hạn tiền thuê và các khoản phí; giữ gìn tài sản và vệ sinh phòng; không tự ý sửa chữa, cải tạo hoặc lắp thêm thiết bị ảnh hưởng đến kết cấu phòng khi chưa được Bên A đồng ý; chấp hành nội quy, quy định về an ninh trật tự, phòng cháy chữa cháy và cư trú; không dùng phòng vào việc trái pháp luật hoặc chứa chất cấm, chất cháy nổ; bồi thường thiệt hại do sử dụng sai cách; trả phòng đúng hạn, đúng hiện trạng khi hợp đồng chấm dứt.
    7.3. Khi muốn trả phòng trước thời hạn hoặc không tiếp tục thuê, Bên B báo trước cho Bên A ít nhất 30 ngày.', 1);
    SET IDENTITY_INSERT [contract_templates] OFF;
    -- tenants: 46 dòng
    SET IDENTITY_INSERT [tenants] ON;
    INSERT INTO [tenants] ([tenant_id], [full_name], [phone_number], [email], [dob], [identity_number], [permanent_address], [occupation], [emergency_contact_name], [emergency_contact_phone], [residence_start_date], [residence_end_date], [is_verified], [created_at]) VALUES
    (1, N'Huỳnh Kim Hương', N'0909448224', N'huong.huynh1@gmail.com', '1993-06-12', N'079634127023', N'Xã Phú Mỹ, huyện Châu Thành, tỉnh Tiền Giang', N'Sinh viên', N'Đặng Hoài Oanh', N'0909720078', '2025-11-16', '2026-11-15', 1, '2025-11-11 10:00:00'),
    (2, N'Bùi Anh Sơn', N'0998470807', N'son.bui2@gmail.com', '2000-11-23', N'079382642468', N'Xã An Khánh, huyện Châu Thành, tỉnh Bến Tre', N'Công nhân', N'Dương Quốc Kiên', N'0927348814', NULL, NULL, 1, '2025-12-06 10:00:00'),
    (3, N'Lý Ngọc Châu', N'0912517291', N'chau.ly3@gmail.com', '1989-04-07', N'079109043457', N'Phường 2, thành phố Cao Lãnh, tỉnh Đồng Tháp', N'Nhân viên bán hàng', N'Phạm Mai Tuyết', N'0994301951', '2026-02-01', '2027-01-31', 1, '2026-01-27 10:00:00'),
    (4, N'Hoàng Gia Phong', N'0978874263', N'phong.hoang4@gmail.com', '1996-09-18', N'079411509409', N'Quận Ninh Kiều, thành phố Cần Thơ', N'Lập trình viên', N'Võ Văn Hiếu', N'0912083914', NULL, NULL, 1, '2026-04-05 10:00:00'),
    (5, N'Đặng Hoài Hoa', N'0964070449', N'hoa.dang5@gmail.com', '2003-02-02', N'079266418479', N'Xã Vĩnh Trạch, thành phố Long Xuyên, tỉnh An Giang', N'Giáo viên', N'Ngô Kim Nhung', N'0906125295', '2025-08-01', '2027-07-31', 1, '2025-07-27 10:00:00'),
    (6, N'Dương Quốc Sơn', N'0927777887', N'son.duong6@gmail.com', '1992-07-13', N'079462072843', N'Xã Tịnh Hà, huyện Sơn Tịnh, tỉnh Quảng Ngãi', N'Kỹ thuật viên', N'Lê Anh Trung', N'0938711281', NULL, NULL, 1, '2026-10-29 10:00:00'),
    (7, N'Phạm Mai Yến', N'0972944139', N'yen.pham7@gmail.com', '1999-12-24', N'079957884588', N'Xã Cát Tường, huyện Phù Cát, tỉnh Bình Định', N'Tài xế công nghệ', N'Vũ Ngọc Tuyết', N'0960288139', NULL, NULL, 1, '2025-12-27 10:00:00'),
    (8, N'Võ Văn Lâm', N'0993202221', N'lam.vo8@gmail.com', '1988-05-08', N'079817725452', N'Xã Diễn Hồng, huyện Diễn Châu, tỉnh Nghệ An', N'Nhân viên y tế', N'Hồ Gia Hải', N'0902007064', NULL, NULL, 1, '2025-11-27 10:00:00'),
    (9, N'Ngô Kim Hoa', N'0966738416', N'hoa.ngo9@gmail.com', '1995-10-19', N'079707033658', N'Xã Hoằng Quang, thành phố Thanh Hóa, tỉnh Thanh Hóa', N'Kế toán', N'Trần Hoài Ngân', N'0940891017', NULL, NULL, 1, '2026-08-10 10:00:00'),
    (10, N'Lê Anh Quân', N'0976839211', N'quan.le10@gmail.com', '2002-03-03', N'079101268097', N'Xã Ea Kao, thành phố Buôn Ma Thuột, tỉnh Đắk Lắk', N'Thợ làm tóc', N'Phan Quốc Trung', N'0969723647', '2026-05-01', '2027-04-30', 1, '2026-04-26 10:00:00'),
    (11, N'Vũ Ngọc Vy', N'0901338491', N'vy.vu11@gmail.com', '1991-08-14', N'079923092436', N'Phường 7, thành phố Đà Lạt, tỉnh Lâm Đồng', N'Phục vụ nhà hàng', N'Đỗ Mai Thu', N'0998371936', '2026-03-15', '2027-03-14', 1, '2026-03-10 10:00:00'),
    (12, N'Hồ Gia Lâm', N'0936962594', N'lam.ho12@gmail.com', '1998-01-25', N'079117839677', N'Xã Long Thành Bắc, thị xã Hòa Thành, tỉnh Tây Ninh', N'Thiết kế đồ họa', N'Nguyễn Văn Đạt', N'0972904199', NULL, NULL, 1, '2025-08-27 10:00:00'),
    (13, N'Trần Hoài Hạnh', N'0969019368', N'hanh.tran13@gmail.com', '1987-06-09', N'079117060493', N'Phường Lái Thiêu, thành phố Thuận An, tỉnh Bình Dương', N'Nhân viên kho', N'Huỳnh Kim Ngân', N'0950147632', NULL, NULL, 1, '2026-05-27 10:00:00'),
    (14, N'Phan Quốc Phúc', N'0962158354', N'phuc.phan14@gmail.com', '1994-11-20', N'079220764939', N'Ấp 3, xã Tân Lập, huyện Mộc Hóa, tỉnh Long An', N'Nhân viên văn phòng', N'Bùi Anh Vinh', N'0924151341', NULL, NULL, 1, '2026-06-26 10:00:00'),
    (15, N'Đỗ Mai Vy', N'0950222821', N'vy.do15@gmail.com', '2001-04-04', N'079451972111', N'Xã Phú Mỹ, huyện Châu Thành, tỉnh Tiền Giang', N'Sinh viên', N'Lý Ngọc Nga', N'0935437959', '2026-10-05', '2027-10-04', 1, '2026-09-30 10:00:00'),
    (16, N'Nguyễn Văn Hậu', N'0962467883', N'hau.nguyen16@gmail.com', '1990-09-15', N'079408523131', N'Xã An Khánh, huyện Châu Thành, tỉnh Bến Tre', N'Công nhân', N'Hoàng Gia Đạt', N'0938456990', NULL, NULL, 1, '2026-02-15 10:00:00'),
    (17, N'Huỳnh Kim Hà', N'0995759162', N'ha.huynh17@gmail.com', '1997-02-26', N'079339808218', N'Phường 2, thành phố Cao Lãnh, tỉnh Đồng Tháp', N'Nhân viên bán hàng', N'Đặng Hoài My', N'0999285981', '2025-12-21', '2026-12-20', 1, '2025-12-16 10:00:00'),
    (18, N'Bùi Anh Phúc', N'0911879262', N'phuc.bui18@gmail.com', '1986-07-10', N'079990342211', N'Quận Ninh Kiều, thành phố Cần Thơ', N'Lập trình viên', N'Dương Quốc Việt', N'0958960965', '2026-06-15', '2027-06-14', 1, '2026-06-10 10:00:00'),
    (19, N'Lý Ngọc Uyên', N'0932627677', N'uyen.ly19@gmail.com', '1993-12-21', N'079410681909', N'Xã Vĩnh Trạch, thành phố Long Xuyên, tỉnh An Giang', N'Giáo viên', N'Phạm Mai Nga', N'0922071274', NULL, NULL, 1, '2026-08-27 10:00:00'),
    (20, N'Hoàng Gia Đông', N'0975733080', N'dong.hoang20@gmail.com', '2000-05-05', N'079152817052', N'Xã Tịnh Hà, huyện Sơn Tịnh, tỉnh Quảng Ngãi', N'Kỹ thuật viên', N'Võ Văn Dũng', N'0905216197', NULL, NULL, 1, '2025-11-06 10:00:00'),
    (21, N'Đặng Hoài Hà', N'0924757957', N'ha.dang21@gmail.com', '1989-10-16', N'079722075095', N'Xã Cát Tường, huyện Phù Cát, tỉnh Bình Định', N'Tài xế công nghệ', N'Ngô Kim Mai', N'0984116998', NULL, NULL, 1, '2026-07-05 10:00:00'),
    (22, N'Dương Quốc Nam', N'0933231884', N'nam.duong22@gmail.com', '1996-03-27', N'079206793020', N'Xã Diễn Hồng, huyện Diễn Châu, tỉnh Nghệ An', N'Nhân viên y tế', N'Lê Anh Việt', N'0940637576', NULL, NULL, 1, '2026-02-24 10:00:00'),
    (23, N'Phạm Mai Trinh', N'0939432198', N'trinh.pham23@gmail.com', '2003-08-11', N'079623148873', N'Xã Hoằng Quang, thành phố Thanh Hóa, tỉnh Thanh Hóa', N'Kế toán', N'Vũ Ngọc Loan', N'0979412914', NULL, NULL, 1, '2026-05-10 10:00:00'),
    (24, N'Võ Văn Đông', N'0993902933', N'dong.vo24@gmail.com', '1992-01-22', N'079950950709', N'Xã Ea Kao, thành phố Buôn Ma Thuột, tỉnh Đắk Lắk', N'Thợ làm tóc', N'Hồ Gia Cường', N'0940172384', '2026-09-15', '2027-09-14', 1, '2026-09-10 10:00:00'),
    (25, N'Ngô Kim Giang', N'0945638048', N'giang.ngo25@gmail.com', '1999-06-06', N'079076245143', N'Phường 7, thành phố Đà Lạt, tỉnh Lâm Đồng', N'Phục vụ nhà hàng', N'Trần Hoài Mai', N'0961912669', NULL, NULL, 1, '2026-01-05 10:00:00'),
    (26, N'Lê Anh Long', N'0973355768', N'long.le26@gmail.com', '1988-11-17', N'079448093242', N'Xã Long Thành Bắc, thị xã Hòa Thành, tỉnh Tây Ninh', N'Thiết kế đồ họa', N'Phan Quốc Tuấn', N'0900698396', NULL, NULL, 1, '2025-12-11 10:00:00'),
    (27, N'Vũ Ngọc Trinh', N'0933545596', N'trinh.vu27@gmail.com', '1995-04-01', N'079093513787', N'Phường Lái Thiêu, thành phố Thuận An, tỉnh Bình Dương', N'Nhân viên kho', N'Đỗ Mai Kiều', N'0993100127', '2026-08-01', '2027-07-31', 1, '2026-07-27 10:00:00'),
    (28, N'Hồ Gia Toàn', N'0955715419', N'toan.ho28@gmail.com', '2002-09-12', N'079838068744', N'Ấp 3, xã Tân Lập, huyện Mộc Hóa, tỉnh Long An', N'Nhân viên văn phòng', N'Nguyễn Văn Cường', N'0904675130', NULL, NULL, 1, '2026-09-26 10:00:00'),
    (29, N'Trần Hoài Dung', N'0919525189', N'dung.tran29@gmail.com', '1991-02-23', N'079108969332', N'Xã Phú Mỹ, huyện Châu Thành, tỉnh Tiền Giang', N'Sinh viên', N'Huỳnh Kim Linh', N'0990850541', NULL, NULL, 1, '2025-12-27 10:00:00'),
    (30, N'Phan Quốc Long', N'0924644706', N'long.phan30@gmail.com', '1998-07-07', N'079378813250', N'Xã An Khánh, huyện Châu Thành, tỉnh Bến Tre', N'Công nhân', N'Bùi Anh Thắng', N'0909568894', NULL, NULL, 1, '2025-11-26 10:00:00'),
    (31, N'Đỗ Mai Trang', N'0944494543', N'trang.do31@gmail.com', '1987-12-18', N'079834316717', N'Phường 2, thành phố Cao Lãnh, tỉnh Đồng Tháp', N'Nhân viên bán hàng', N'Lý Ngọc Kiều', N'0954557638', NULL, NULL, 1, '2026-02-24 10:00:00'),
    (32, N'Nguyễn Văn Nghĩa', N'0984920142', N'nghia.nguyen32@gmail.com', '1994-05-02', N'079988909202', N'Quận Ninh Kiều, thành phố Cần Thơ', N'Lập trình viên', N'Hoàng Gia Bình', N'0910314376', NULL, NULL, 1, '2026-01-27 10:00:00'),
    (33, N'Huỳnh Kim Dung', N'0964807610', N'dung.huynh33@gmail.com', '2001-10-13', N'079661729231', N'Xã Vĩnh Trạch, thành phố Long Xuyên, tỉnh An Giang', N'Giáo viên', N'Đặng Hoài Lan', N'0917122343', NULL, NULL, 1, '2026-03-27 10:00:00'),
    (34, N'Bùi Anh Khoa', N'0942248084', N'khoa.bui34@gmail.com', '1990-03-24', N'079543879078', N'Xã Tịnh Hà, huyện Sơn Tịnh, tỉnh Quảng Ngãi', N'Kỹ thuật viên', N'Dương Quốc Thắng', N'0985286954', NULL, NULL, 1, '2025-09-26 10:00:00'),
    (35, N'Lý Ngọc Thảo', N'0938888205', N'thao.ly35@gmail.com', '1997-08-08', N'079213602896', N'Xã Cát Tường, huyện Phù Cát, tỉnh Bình Định', N'Tài xế công nghệ', N'Phạm Mai Diệu', N'0972581570', NULL, NULL, 1, '2025-12-27 10:00:00'),
    (36, N'Hoàng Gia Nghĩa', N'0913910892', N'nghia.hoang36@gmail.com', '1986-01-19', N'079442318625', N'Xã Diễn Hồng, huyện Diễn Châu, tỉnh Nghệ An', N'Nhân viên y tế', N'Võ Văn An', N'0945119819', NULL, NULL, 1, '2025-11-26 10:00:00'),
    (37, N'Đặng Hoài Chi', N'0925052444', N'chi.dang37@gmail.com', '1993-06-03', N'079108906969', N'Xã Hoằng Quang, thành phố Thanh Hóa, tỉnh Thanh Hóa', N'Kế toán', N'Ngô Kim Lan', N'0958084659', NULL, NULL, 1, '2026-11-01 10:00:00'),
    (38, N'Dương Quốc Khang', N'0901648754', NULL, '2000-11-14', N'079276469734', N'Xã Ea Kao, thành phố Buôn Ma Thuột, tỉnh Đắk Lắk', N'Thợ làm tóc', N'Lê Anh Tài', N'0931081266', NULL, NULL, 0, '2026-11-03 10:00:00'),
    (39, N'Phạm Mai Thảo', N'0929284566', N'thao.pham39@gmail.com', '1989-04-25', N'079833890438', N'Phường 7, thành phố Đà Lạt, tỉnh Lâm Đồng', N'Phục vụ nhà hàng', N'Vũ Ngọc Châu', N'0943950072', NULL, NULL, 0, '2026-11-05 10:00:00'),
    (40, N'Võ Văn Huy', N'0923824184', NULL, '1996-09-09', N'079019836758', N'Xã Long Thành Bắc, thị xã Hòa Thành, tỉnh Tây Ninh', N'Thiết kế đồ họa', N'Hồ Gia An', N'0977365108', NULL, NULL, 1, '2026-11-07 10:00:00'),
    (41, N'Ngô Kim Anh', N'0958146363', N'anh.ngo41@gmail.com', '2003-02-20', N'079621163878', N'Phường Lái Thiêu, thành phố Thuận An, tỉnh Bình Dương', N'Nhân viên kho', N'Trần Hoài Hương', N'0947963573', NULL, NULL, 0, '2026-11-09 10:00:00'),
    (42, N'Lê Anh Khang', N'0990290798', NULL, '1992-07-04', N'079822787176', N'Ấp 3, xã Tân Lập, huyện Mộc Hóa, tỉnh Long An', N'Nhân viên văn phòng', N'Phan Quốc Sơn', N'0972818050', NULL, NULL, 0, '2026-11-11 10:00:00'),
    (43, N'Vũ Ngọc Quyên', N'0948409013', N'quyen.vu43@gmail.com', '1999-12-15', N'079320133491', N'Xã Phú Mỹ, huyện Châu Thành, tỉnh Tiền Giang', N'Sinh viên', N'Đỗ Mai Châu', N'0983256806', NULL, NULL, 1, '2026-11-13 10:00:00'),
    (44, N'Hồ Gia Lộc', N'0962707679', NULL, '1988-05-26', N'079708827093', N'Xã An Khánh, huyện Châu Thành, tỉnh Bến Tre', N'Công nhân', N'Nguyễn Văn Phong', N'0962217370', NULL, NULL, 0, '2026-11-15 10:00:00'),
    (45, N'Trần Hoài Anh', N'0943604688', N'anh.tran45@gmail.com', '1995-10-10', N'079545014658', N'Phường 2, thành phố Cao Lãnh, tỉnh Đồng Tháp', N'Nhân viên bán hàng', N'Huỳnh Kim Hoa', N'0910328835', NULL, NULL, 0, '2026-11-17 10:00:00'),
    (46, N'Phan Quốc Hùng', N'0956783023', NULL, '2002-03-21', N'079052063994', N'Quận Ninh Kiều, thành phố Cần Thơ', N'Lập trình viên', N'Đỗ Hoài Quyên', N'0914149604', NULL, NULL, 1, '2026-11-19 10:00:00');
    SET IDENTITY_INSERT [tenants] OFF;
    -- booking_requests: 8 dòng
    SET IDENTITY_INSERT [booking_requests] ON;
    INSERT INTO [booking_requests] ([booking_id], [room_id], [tenant_id], [expected_start_date], [occupants_count], [deposit_paid], [status], [rejection_reason], [created_at], [guest_name], [guest_phone], [hold_until]) VALUES
    (1, 15, 37, '2026-12-05', 1, 0, N'PENDING', NULL, '2026-11-24 10:00:00', NULL, NULL, NULL),
    (2, 24, 38, '2026-12-10', 2, 1000000, N'APPROVED', NULL, '2026-11-22 14:00:00', NULL, NULL, '2026-12-03 18:00:00'),
    (3, 28, 39, '2026-12-01', 1, 0, N'PENDING', NULL, '2026-11-25 09:00:00', NULL, NULL, NULL),
    (4, 36, NULL, '2026-12-15', 2, 0, N'PENDING', NULL, '2026-11-26 20:00:00', N'Hoàng Thu Trang', N'0911223344', NULL),
    (5, 4, 40, '2026-11-20', 1, 0, N'REJECTED', N'Phòng đã có người đặt trước', '2026-11-12 09:00:00', NULL, NULL, NULL),
    (6, 4, 41, '2026-11-25', 2, 0, N'CANCELLED', NULL, '2026-11-08 09:00:00', NULL, NULL, NULL),
    (7, 28, NULL, '2026-12-08', 1, 0, N'PENDING', NULL, '2026-11-27 08:00:00', N'Lê Quang Huy', N'0933445566', NULL),
    (8, 15, 42, '2026-12-01', 1, 500000, N'APPROVED', NULL, '2026-11-18 11:00:00', NULL, NULL, '2026-12-01 18:00:00');
    SET IDENTITY_INSERT [booking_requests] OFF;
    -- rental_contracts: 36 dòng
    SET IDENTITY_INSERT [rental_contracts] ON;
    INSERT INTO [rental_contracts] ([contract_id], [contract_code], [room_id], [tenant_id], [template_id], [start_date], [end_date], [monthly_rent_price], [deposit_amount], [payment_cycle_months], [payment_due_day], [late_fee_per_day], [electric_terms], [water_terms], [service_terms], [deposit_refund_conditions], [digital_signature_url], [status], [created_at]) VALUES
    (1, N'HD20251116-H101', 1, 1, 1, '2025-11-16', '2026-11-15', 2800000, 2800000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'EXPIRED', '2025-11-14 10:00:00'),
    (2, N'HD20251211-H102', 2, 2, 1, '2025-12-11', '2026-12-10', 2800000, 2800000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'EXPIRING_SOON', '2025-12-09 10:00:00'),
    (3, N'HD20260201-H103', 3, 3, 1, '2026-02-01', '2027-01-31', 2800000, 2800000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2026-01-30 10:00:00'),
    (4, N'HD20260410-H105', 5, 4, 1, '2026-04-10', '2027-04-09', 3600000, 3600000, 1, 10, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2026-04-08 10:00:00'),
    (5, N'HD20250801-H106', 6, 5, 1, '2025-08-01', '2027-07-31', 3600000, 3600000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2025-07-30 10:00:00'),
    (6, N'HD20261103-H107', 7, 6, 1, '2026-11-03', '2027-11-02', 4300000, 4300000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', NULL, N'ACTIVE', '2026-11-01 10:00:00'),
    (7, N'HD20260101-H108', 8, 7, 1, '2026-01-01', '2026-12-31', 4300000, 4300000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2025-12-30 10:00:00'),
    (8, N'HD20251202-H201', 9, 8, 1, '2025-12-02', '2026-12-01', 2900000, 2900000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'EXPIRING_SOON', '2025-11-30 10:00:00'),
    (9, N'HD20260815-H202', 10, 9, 1, '2026-08-15', '2027-08-14', 2900000, 2900000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2026-08-13 10:00:00'),
    (10, N'HD20260501-H203', 11, 10, 1, '2026-05-01', '2027-04-30', 2900000, 2900000, 1, 10, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2026-04-29 10:00:00'),
    (11, N'HD20260315-H204', 12, 11, 1, '2026-03-15', '2027-03-14', 2900000, 2900000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2026-03-13 10:00:00'),
    (12, N'HD20250901-H205', 13, 12, 1, '2025-09-01', '2027-08-31', 3400000, 3400000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2025-08-30 10:00:00'),
    (13, N'HD20260601-H208', 16, 13, 1, '2026-06-01', '2026-11-30', 4400000, 4400000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'EXPIRING_SOON', '2026-05-30 10:00:00'),
    (14, N'HD20260701-H301', 17, 14, 1, '2026-07-01', '2027-06-30', 3000000, 3000000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2026-06-29 10:00:00'),
    (15, N'HD20261005-H302', 18, 15, 1, '2026-10-05', '2027-10-04', 3000000, 3000000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', NULL, N'ACTIVE', '2026-10-03 10:00:00'),
    (16, N'HD20260220-H304', 20, 16, 1, '2026-02-20', '2027-02-19', 3000000, 3000000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2026-02-18 10:00:00'),
    (17, N'HD20251221-H305', 21, 17, 1, '2025-12-21', '2026-12-20', 3800000, 3800000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'EXPIRING_SOON', '2025-12-19 10:00:00'),
    (18, N'HD20260615-H306', 22, 18, 1, '2026-06-15', '2027-06-14', 3800000, 3800000, 1, 10, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2026-06-13 10:00:00'),
    (19, N'HD20260901-H307', 23, 19, 1, '2026-09-01', '2027-08-31', 4500000, 4500000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2026-08-30 10:00:00'),
    (20, N'HD20251111-B101', 25, 20, 1, '2025-11-11', '2026-11-10', 2500000, 2500000, 1, 5, 15000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'EXPIRED', '2025-11-09 10:00:00'),
    (21, N'HD20260710-B102', 26, 21, 1, '2026-07-10', '2027-07-09', 2500000, 2500000, 1, 5, 15000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2026-07-08 10:00:00'),
    (22, N'HD20260301-B103', 27, 22, 1, '2026-03-01', '2027-02-28', 2500000, 2500000, 1, 5, 15000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2026-02-27 10:00:00'),
    (23, N'HD20260515-B105', 29, 23, 1, '2026-05-15', '2027-05-14', 3200000, 3200000, 1, 10, 15000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2026-05-13 10:00:00'),
    (24, N'HD20260915-B106', 30, 24, 1, '2026-09-15', '2027-09-14', 3200000, 3200000, 1, 5, 15000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2026-09-13 10:00:00'),
    (25, N'HD20260110-B201', 31, 25, 1, '2026-01-10', '2027-01-09', 2500000, 2500000, 1, 5, 15000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2026-01-08 10:00:00'),
    (26, N'HD20251216-B202', 32, 26, 1, '2025-12-16', '2026-12-15', 2500000, 2500000, 1, 5, 15000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'EXPIRING_SOON', '2025-12-14 10:00:00'),
    (27, N'HD20260801-B204', 34, 27, 1, '2026-08-01', '2027-07-31', 2500000, 2500000, 1, 5, 15000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'ACTIVE', '2026-07-30 10:00:00'),
    (28, N'HD20261001-B205', 35, 28, 1, '2026-10-01', '2027-09-30', 3200000, 3200000, 1, 10, 15000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', NULL, N'ACTIVE', '2026-09-29 10:00:00'),
    (29, N'HD20260101-H104', 4, 29, 1, '2026-01-01', '2026-10-31', 2800000, 2800000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'TERMINATED', '2025-12-30 10:00:00'),
    (30, N'HD20251201-H206', 14, 30, 1, '2025-12-01', '2026-09-30', 3700000, 3700000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'TERMINATED', '2025-11-29 10:00:00'),
    (31, N'HD20260301-H303', 19, 31, 1, '2026-03-01', '2026-11-24', 3000000, 3000000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'TERMINATED', '2026-02-27 10:00:00'),
    (32, N'HD20260201-B104', 28, 32, 1, '2026-02-01', '2026-08-31', 2500000, 2500000, 1, 5, 15000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'TERMINATED', '2026-01-30 10:00:00'),
    (33, N'HD20260401-B206', 36, 33, 1, '2026-04-01', '2026-07-31', 3200000, 3200000, 1, 5, 15000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'TERMINATED', '2026-03-30 10:00:00'),
    (34, N'HD20251001-H202', 10, 34, 1, '2025-10-01', '2026-07-31', 2900000, 2900000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'TERMINATED', '2025-09-29 10:00:00'),
    (35, N'HD20260101-H302', 18, 35, 1, '2026-01-01', '2026-09-30', 3000000, 3000000, 1, 5, 20000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'TERMINATED', '2025-12-30 10:00:00'),
    (36, N'HD20251201-B102', 26, 36, 1, '2025-12-01', '2026-06-30', 2500000, 2500000, 1, 5, 15000, N'Tính theo công tơ riêng của phòng, theo bảng giá của khu trọ', N'Tính theo đồng hồ nước riêng của phòng, theo bảng giá của khu trọ', N'Internet, rác và vệ sinh, gửi xe theo bảng giá dịch vụ của khu trọ', N'Hoàn cọc trong 7 ngày sau khi trả phòng, sau khi trừ công nợ và tiền hư hỏng thiết bị', N'data:image/svg+xml;utf8,<svg xmlns=''http://www.w3.org/2000/svg'' width=''120'' height=''50''><path d=''M6 34 C 20 4, 34 52, 52 24 S 86 34, 112 12'' stroke=''black'' stroke-width=''2'' fill=''none''/></svg>', N'TERMINATED', '2025-11-29 10:00:00');
    SET IDENTITY_INSERT [rental_contracts] OFF;
    -- contract_adjustments: 45 dòng
    SET IDENTITY_INSERT [contract_adjustments] ON;
    INSERT INTO [contract_adjustments] ([adjustment_id], [contract_id], [adjustment_type], [old_value], [new_value], [adjusted_by], [adjusted_at]) VALUES
    (1, 1, N'SIGNED', NULL, N'Ký điện tử', 2, '2025-11-15 15:00:00'),
    (2, 2, N'SIGNED', NULL, N'Ký điện tử', 2, '2025-12-10 15:00:00'),
    (3, 3, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-01-31 15:00:00'),
    (4, 4, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-04-09 15:00:00'),
    (5, 5, N'SIGNED', NULL, N'Ký điện tử', 2, '2025-07-31 15:00:00'),
    (6, 7, N'SIGNED', NULL, N'Ký điện tử', 2, '2025-12-31 15:00:00'),
    (7, 8, N'SIGNED', NULL, N'Ký điện tử', 2, '2025-12-01 15:00:00'),
    (8, 9, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-08-14 15:00:00'),
    (9, 10, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-04-30 15:00:00'),
    (10, 11, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-03-14 15:00:00'),
    (11, 12, N'SIGNED', NULL, N'Ký điện tử', 2, '2025-08-31 15:00:00'),
    (12, 13, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-05-31 15:00:00'),
    (13, 14, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-06-30 15:00:00'),
    (14, 16, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-02-19 15:00:00'),
    (15, 17, N'SIGNED', NULL, N'Ký điện tử', 2, '2025-12-20 15:00:00'),
    (16, 18, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-06-14 15:00:00'),
    (17, 19, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-08-31 15:00:00'),
    (18, 20, N'SIGNED', NULL, N'Ký điện tử', 2, '2025-11-10 15:00:00'),
    (19, 21, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-07-09 15:00:00'),
    (20, 22, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-02-28 15:00:00'),
    (21, 23, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-05-14 15:00:00'),
    (22, 24, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-09-14 15:00:00'),
    (23, 25, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-01-09 15:00:00'),
    (24, 26, N'SIGNED', NULL, N'Ký điện tử', 2, '2025-12-15 15:00:00'),
    (25, 27, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-07-31 15:00:00'),
    (26, 29, N'SIGNED', NULL, N'Ký điện tử', 2, '2025-12-31 15:00:00'),
    (27, 30, N'SIGNED', NULL, N'Ký điện tử', 2, '2025-11-30 15:00:00'),
    (28, 31, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-02-28 15:00:00'),
    (29, 32, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-01-31 15:00:00'),
    (30, 33, N'SIGNED', NULL, N'Ký điện tử', 2, '2026-03-31 15:00:00'),
    (31, 34, N'SIGNED', NULL, N'Ký điện tử', 2, '2025-09-30 15:00:00'),
    (32, 35, N'SIGNED', NULL, N'Ký điện tử', 2, '2025-12-31 15:00:00'),
    (33, 36, N'SIGNED', NULL, N'Ký điện tử', 2, '2025-11-30 15:00:00'),
    (34, 12, N'PRICE_CHANGE', N'3500000', N'3400000', 1, '2026-03-01 10:00:00'),
    (35, 22, N'EXTENSION', N'2026-08-31', N'2027-02-28', 1, '2026-08-10 10:00:00'),
    (36, 25, N'TENANT_CHANGE', N'Đỗ Văn Lợi', N'Ngô Kim Giang', 2, '2026-05-02 14:00:00'),
    (37, 5, N'PDF_GENERATED', NULL, N'Bản PDF hợp đồng', 2, '2025-07-30 09:00:00'),
    (38, 29, N'TERMINATED', N'ACTIVE', N'Chuyển về quê làm việc', 1, '2026-10-31 16:00:00'),
    (39, 30, N'TERMINATED', N'ACTIVE', N'Hết hạn, không gia hạn', 1, '2026-09-30 16:00:00'),
    (40, 31, N'TERMINATED', N'ACTIVE', N'Trả phòng trước hạn, chuyển công tác', 1, '2026-11-24 16:00:00'),
    (41, 32, N'TERMINATED', N'ACTIVE', N'Chuyển sang khu khác', 1, '2026-08-31 16:00:00'),
    (42, 33, N'TERMINATED', N'ACTIVE', N'Hết hạn hợp đồng 4 tháng', 1, '2026-07-31 16:00:00'),
    (43, 34, N'TERMINATED', N'ACTIVE', N'Mua nhà riêng', 1, '2026-07-31 16:00:00'),
    (44, 35, N'TERMINATED', N'ACTIVE', N'Đổi chỗ ở gần nơi làm việc', 1, '2026-09-30 16:00:00'),
    (45, 36, N'TERMINATED', N'ACTIVE', N'Hết hạn, không gia hạn', 1, '2026-06-30 16:00:00');
    SET IDENTITY_INSERT [contract_adjustments] OFF;
    -- contract_notifications: 7 dòng
    SET IDENTITY_INSERT [contract_notifications] ON;
    INSERT INTO [contract_notifications] ([notification_id], [contract_id], [notification_type], [sent_at], [is_read]) VALUES
    (1, 1, N'EXPIRED_NOTICE', '2026-11-16 08:00:00', 0),
    (2, 2, N'EXPIRING_WARNING', '2026-11-10 08:00:00', 0),
    (3, 8, N'EXPIRING_WARNING', '2026-11-01 08:00:00', 0),
    (4, 13, N'EXPIRING_WARNING', '2026-10-31 08:00:00', 0),
    (5, 17, N'EXPIRING_WARNING', '2026-11-20 08:00:00', 0),
    (6, 20, N'EXPIRED_NOTICE', '2026-11-11 08:00:00', 0),
    (7, 26, N'EXPIRING_WARNING', '2026-11-15 08:00:00', 0);
    SET IDENTITY_INSERT [contract_notifications] OFF;
    -- room_residents: 16 dòng
    SET IDENTITY_INSERT [room_residents] ON;
    INSERT INTO [room_residents] ([resident_id], [room_id], [tenant_id], [full_name], [phone_number], [identity_number], [relationship_with_primary], [date_of_birth], [permanent_address], [temp_residence_registered_on], [start_date], [end_date], [is_active]) VALUES
    (1, 3, NULL, N'Hoàng Thùy Anh', N'0929361498', N'079818847869', N'Vợ', '1990-01-03', N'Phường 2, thành phố Cao Lãnh, tỉnh Đồng Tháp', '2026-02-20', '2026-02-01', NULL, 1),
    (2, 5, NULL, N'Đặng Công Hùng', N'0990881627', N'079734339119', N'Bạn cùng phòng', '1993-02-04', N'Quận Ninh Kiều, thành phố Cần Thơ', '2026-04-25', '2026-04-10', NULL, 1),
    (3, 6, NULL, N'Dương Thanh Oanh', NULL, NULL, N'Con', '2018-06-12', N'Xã Vĩnh Trạch, thành phố Long Xuyên, tỉnh An Giang', '2025-08-15', '2025-08-01', NULL, 1),
    (4, 8, NULL, N'Phạm Đức Lộc', N'0912479707', N'079485374664', N'Anh em', '1999-04-06', N'Xã Tịnh Hà, huyện Sơn Tịnh, tỉnh Quảng Ngãi', NULL, '2026-01-01', NULL, 1),
    (5, 12, NULL, N'Võ Văn Phong', N'0981073653', N'079472586179', N'Bạn cùng phòng', '1990-05-07', N'Xã Cát Tường, huyện Phù Cát, tỉnh Bình Định', '2026-04-01', '2026-03-15', NULL, 1),
    (6, 12, NULL, N'Ngô Hữu Hiếu', N'0989888006', N'079256045183', N'Bạn cùng phòng', '1993-06-08', N'Xã Diễn Hồng, huyện Diễn Châu, tỉnh Nghệ An', NULL, '2026-06-01', NULL, 1),
    (7, 17, NULL, N'Lê Phương Oanh', N'0925158634', N'079924522938', N'Vợ', '1996-07-09', N'Xã Hoằng Quang, thành phố Thanh Hóa, tỉnh Thanh Hóa', '2026-07-20', '2026-07-01', NULL, 1),
    (8, 20, NULL, N'Vũ Ngọc Yến', N'0972425692', N'079603593575', N'Em gái', '1999-08-10', N'Xã Ea Kao, thành phố Buôn Ma Thuột, tỉnh Đắk Lắk', NULL, '2026-11-02', NULL, 1),
    (9, 22, NULL, N'Ngô Đức Phong', N'0985593316', N'079053310640', N'Chồng', '1990-09-11', N'Phường 7, thành phố Đà Lạt, tỉnh Lâm Đồng', NULL, '2026-10-20', NULL, 1),
    (10, 23, NULL, N'Trần Công Hiếu', NULL, NULL, N'Con', '2020-06-19', N'Xã Long Thành Bắc, thị xã Hòa Thành, tỉnh Tây Ninh', '2026-09-15', '2026-09-01', NULL, 1),
    (11, 9, NULL, N'Phan Quốc Quân', N'0991448944', N'079072260933', N'Bạn', '1996-11-13', N'Phường Lái Thiêu, thành phố Thuận An, tỉnh Bình Dương', '2026-05-20', '2026-05-01', NULL, 0),
    (12, 27, NULL, N'Hồ Phương Yến', N'0992959540', N'079586948659', N'Vợ', '1999-12-14', N'Ấp 3, xã Tân Lập, huyện Mộc Hóa, tỉnh Long An', '2026-03-18', '2026-03-01', NULL, 1),
    (13, 31, NULL, N'Nguyễn Văn Lâm', N'0945790586', N'079708362607', N'Em họ', '1990-01-15', N'Xã Phú Mỹ, huyện Châu Thành, tỉnh Tiền Giang', '2026-02-01', '2026-01-10', NULL, 1),
    (14, 35, NULL, N'Huỳnh Hữu Hải', N'0973109597', N'079381914840', N'Bạn cùng phòng', '1993-02-16', N'Xã An Khánh, huyện Châu Thành, tỉnh Bến Tre', NULL, '2026-11-08', NULL, 1),
    (15, 8, NULL, N'Lý Minh Phúc', N'0920807039', N'079417413509', N'Bạn', '1994-05-05', N'Xã Vĩnh Trạch, thành phố Long Xuyên, tỉnh An Giang', '2026-01-13', '2026-01-01', '2026-06-30', 0),
    (16, 31, NULL, N'Nguyễn Quốc Quân', N'0949677081', N'079170021205', N'Anh trai', '1994-05-05', N'Xã Vĩnh Trạch, thành phố Long Xuyên, tỉnh An Giang', '2026-01-22', '2026-01-10', '2026-04-30', 0);
    SET IDENTITY_INSERT [room_residents] OFF;
    -- resident_stay_histories: 36 dòng
    SET IDENTITY_INSERT [resident_stay_histories] ON;
    INSERT INTO [resident_stay_histories] ([history_id], [tenant_id], [room_id], [start_date], [end_date], [checkout_reason]) VALUES
    (1, 1, 1, '2025-11-16', NULL, NULL),
    (2, 2, 2, '2025-12-11', NULL, NULL),
    (3, 3, 3, '2026-02-01', NULL, NULL),
    (4, 4, 5, '2026-04-10', NULL, NULL),
    (5, 5, 6, '2025-08-01', NULL, NULL),
    (6, 6, 7, '2026-11-03', NULL, NULL),
    (7, 7, 8, '2026-01-01', NULL, NULL),
    (8, 8, 9, '2025-12-02', NULL, NULL),
    (9, 9, 10, '2026-08-15', NULL, NULL),
    (10, 10, 11, '2026-05-01', NULL, NULL),
    (11, 11, 12, '2026-03-15', NULL, NULL),
    (12, 12, 13, '2025-09-01', NULL, NULL),
    (13, 13, 16, '2026-06-01', NULL, NULL),
    (14, 14, 17, '2026-07-01', NULL, NULL),
    (15, 15, 18, '2026-10-05', NULL, NULL),
    (16, 16, 20, '2026-02-20', NULL, NULL),
    (17, 17, 21, '2025-12-21', NULL, NULL),
    (18, 18, 22, '2026-06-15', NULL, NULL),
    (19, 19, 23, '2026-09-01', NULL, NULL),
    (20, 20, 25, '2025-11-11', NULL, NULL),
    (21, 21, 26, '2026-07-10', NULL, NULL),
    (22, 22, 27, '2026-03-01', NULL, NULL),
    (23, 23, 29, '2026-05-15', NULL, NULL),
    (24, 24, 30, '2026-09-15', NULL, NULL),
    (25, 25, 31, '2026-01-10', NULL, NULL),
    (26, 26, 32, '2025-12-16', NULL, NULL),
    (27, 27, 34, '2026-08-01', NULL, NULL),
    (28, 28, 35, '2026-10-01', NULL, NULL),
    (29, 29, 4, '2026-01-01', '2026-10-31', N'Chuyển về quê làm việc'),
    (30, 30, 14, '2025-12-01', '2026-09-30', N'Hết hạn, không gia hạn'),
    (31, 31, 19, '2026-03-01', '2026-11-24', N'Trả phòng trước hạn, chuyển công tác'),
    (32, 32, 28, '2026-02-01', '2026-08-31', N'Chuyển sang khu khác'),
    (33, 33, 36, '2026-04-01', '2026-07-31', N'Hết hạn hợp đồng 4 tháng'),
    (34, 34, 10, '2025-10-01', '2026-07-31', N'Mua nhà riêng'),
    (35, 35, 18, '2026-01-01', '2026-09-30', N'Đổi chỗ ở gần nơi làm việc'),
    (36, 36, 26, '2025-12-01', '2026-06-30', N'Hết hạn, không gia hạn');
    SET IDENTITY_INSERT [resident_stay_histories] OFF;
    -- tenant_vehicles: 37 dòng
    SET IDENTITY_INSERT [tenant_vehicles] ON;
    INSERT INTO [tenant_vehicles] ([vehicle_id], [tenant_id], [license_plate], [vehicle_type], [brand], [color], [is_active], [created_at]) VALUES
    (1, 2, N'50P3-209.60', N'MOTORBIKE', N'Suzuki', N'Đỏ', 1, '2025-12-11 11:00:00'),
    (2, 2, N'59E1-689.92', N'MOTORBIKE', N'Honda', N'Trắng', 1, '2025-12-11 11:00:00'),
    (3, 3, N'60N5-113.47', N'MOTORBIKE', N'Honda', N'Trắng', 1, '2026-02-01 11:00:00'),
    (4, 4, N'59H2-500.89', N'MOTORBIKE', N'Honda', N'Đen', 1, '2026-04-10 11:00:00'),
    (5, 6, N'59A6-590.31', N'MOTORBIKE', N'Honda', N'Xám', 1, '2026-11-03 11:00:00'),
    (6, 6, N'60P8-371.27', N'ELECTRIC_BIKE', N'VinFast', N'Trắng', 1, '2026-11-03 11:00:00'),
    (7, 7, N'50P1-717.34', N'MOTORBIKE', N'Honda', N'Đen', 1, '2026-01-01 11:00:00'),
    (8, 8, N'51E6-662.31', N'CAR', N'Kia', N'Bạc', 1, '2025-12-02 11:00:00'),
    (9, 10, N'50D9-690.78', N'MOTORBIKE', N'Honda', N'Đen', 1, '2026-05-01 11:00:00'),
    (10, 10, N'60F8-299.77', N'MOTORBIKE', N'Honda', N'Trắng', 1, '2026-05-01 11:00:00'),
    (11, 11, N'61P8-270.42', N'MOTORBIKE', N'Honda', N'Trắng', 1, '2026-03-15 11:00:00'),
    (12, 12, N'51F2-431.33', N'MOTORBIKE', N'Suzuki', N'Đỏ', 1, '2025-09-01 11:00:00'),
    (13, 14, N'51C7-385.64', N'MOTORBIKE', N'Yamaha', N'Xanh', 1, '2026-07-01 11:00:00'),
    (14, 14, N'60M5-611.97', N'MOTORBIKE', N'Suzuki', N'Đỏ', 1, '2026-07-01 11:00:00'),
    (15, 15, N'50H4-524.84', N'MOTORBIKE', N'Honda', N'Trắng', 1, '2026-10-05 11:00:00'),
    (16, 16, N'51C6-504.46', N'MOTORBIKE', N'Honda', N'Trắng', 1, '2026-02-20 11:00:00'),
    (17, 18, N'50E5-819.76', N'MOTORBIKE', N'Honda', N'Đen', 1, '2026-06-15 11:00:00'),
    (18, 18, N'59D3-457.69', N'ELECTRIC_BIKE', N'VinFast', N'Trắng', 0, '2026-06-15 11:00:00'),
    (19, 19, N'59F5-245.38', N'MOTORBIKE', N'Honda', N'Đen', 1, '2026-09-01 11:00:00'),
    (20, 20, N'60G9-633.31', N'MOTORBIKE', N'Honda', N'Trắng', 1, '2025-11-11 11:00:00'),
    (21, 22, N'59P9-546.29', N'MOTORBIKE', N'Yamaha', N'Xanh', 1, '2026-03-01 11:00:00'),
    (22, 22, N'59C5-567.59', N'MOTORBIKE', N'Honda', N'Đen', 1, '2026-03-01 11:00:00'),
    (23, 23, N'51E6-572.47', N'MOTORBIKE', N'Suzuki', N'Đỏ', 1, '2026-05-15 11:00:00'),
    (24, 24, N'51C3-553.90', N'MOTORBIKE', N'Honda', N'Trắng', 1, '2026-09-15 11:00:00'),
    (25, 26, N'51D2-182.53', N'MOTORBIKE', N'Honda', N'Đen', 1, '2025-12-16 11:00:00'),
    (26, 26, N'60A4-719.80', N'MOTORBIKE', N'Suzuki', N'Đỏ', 1, '2025-12-16 11:00:00'),
    (27, 27, N'59P4-174.74', N'MOTORBIKE', N'Honda', N'Xám', 1, '2026-08-01 11:00:00'),
    (28, 28, N'60P9-291.41', N'MOTORBIKE', N'Honda', N'Xám', 1, '2026-10-01 11:00:00'),
    (29, 30, N'60M6-531.33', N'MOTORBIKE', N'Honda', N'Đen', 1, '2025-12-01 11:00:00'),
    (30, 30, N'50N7-908.99', N'ELECTRIC_BIKE', N'VinFast', N'Trắng', 1, '2025-12-01 11:00:00'),
    (31, 31, N'60E6-283.11', N'MOTORBIKE', N'Suzuki', N'Đỏ', 1, '2026-03-01 11:00:00'),
    (32, 32, N'60H5-583.90', N'MOTORBIKE', N'Suzuki', N'Đỏ', 1, '2026-02-01 11:00:00'),
    (33, 33, N'50F5-264.63', N'MOTORBIKE', N'Yamaha', N'Xanh', 1, '2026-04-01 11:00:00'),
    (34, 34, N'59G1-892.70', N'MOTORBIKE', N'Yamaha', N'Xanh', 1, '2025-10-01 11:00:00'),
    (35, 34, N'51F3-919.18', N'MOTORBIKE', N'Honda', N'Trắng', 1, '2025-10-01 11:00:00'),
    (36, 35, N'59G7-130.29', N'MOTORBIKE', N'Honda', N'Trắng', 1, '2026-01-01 11:00:00'),
    (37, 36, N'51H2-813.91', N'MOTORBIKE', N'Yamaha', N'Xanh', 1, '2025-12-01 11:00:00');
    SET IDENTITY_INSERT [tenant_vehicles] OFF;
    -- checkin_inspections: 36 dòng
    SET IDENTITY_INSERT [checkin_inspections] ON;
    INSERT INTO [checkin_inspections] ([inspection_id], [room_id], [tenant_id], [contract_id], [checkin_date], [initial_electric_meter], [initial_water_meter], [key_handed_count], [furnishings_condition], [notes], [tenant_confirmed], [inspected_by_name], [created_at]) VALUES
    (1, 1, 1, 1, '2025-11-16', 650, 75, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2025-11-16 10:00:00'),
    (2, 2, 2, 2, '2025-12-11', 687, 86, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2025-12-11 10:00:00'),
    (3, 3, 3, 3, '2026-02-01', 724, 97, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-02-01 10:00:00'),
    (4, 5, 4, 4, '2026-04-10', 798, 119, 2, N'✔ Giường ngủ gỗ 1m6 (x2)
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Có một vết ố nhỏ ở góc trần, đã chụp ảnh lưu lại', 1, N'Lê Thị Thu Hà', '2026-04-10 10:00:00'),
    (5, 6, 5, 5, '2025-08-01', 835, 130, 2, N'✔ Giường ngủ gỗ 1m6 (x2)
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2025-08-01 10:00:00'),
    (6, 7, 6, 6, '2026-11-03', 1222, 166, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP
    ✔ Tủ lạnh mini 90L', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-11-03 10:00:00'),
    (7, 8, 7, 7, '2026-01-01', 909, 152, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP
    ✔ Tủ lạnh mini 90L', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-01-01 10:00:00'),
    (8, 9, 8, 8, '2025-12-02', 946, 163, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Có một vết ố nhỏ ở góc trần, đã chụp ảnh lưu lại', 1, N'Lê Thị Thu Hà', '2025-12-02 10:00:00'),
    (9, 10, 9, 9, '2026-08-15', 1551, 122, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✖ Máy lạnh Inverter 1.5 HP: trầy xước nhẹ, đã ghi nhận lúc bàn giao', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-08-15 10:00:00'),
    (10, 11, 10, 10, '2026-05-01', 1020, 95, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✖ Bình nóng lạnh Ariston 20L: trầy xước nhẹ, đã ghi nhận lúc bàn giao
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-05-01 10:00:00'),
    (11, 12, 11, 11, '2026-03-15', 1057, 106, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✖ Bàn ghế làm việc: trầy xước nhẹ, đã ghi nhận lúc bàn giao
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-03-15 10:00:00'),
    (12, 13, 12, 12, '2025-09-01', 1094, 117, 2, N'✔ Giường ngủ gỗ 1m6 (x2)
    ✖ Tủ quần áo gỗ 2 cánh: trầy xước nhẹ, đã ghi nhận lúc bàn giao
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Có một vết ố nhỏ ở góc trần, đã chụp ảnh lưu lại', 1, N'Lê Thị Thu Hà', '2025-09-01 10:00:00'),
    (13, 16, 13, 13, '2026-06-01', 1555, 175, 2, N'✖ Giường ngủ gỗ 1m6: trầy xước nhẹ, đã ghi nhận lúc bàn giao
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP
    ✔ Tủ lạnh mini 90L', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-06-01 10:00:00'),
    (14, 17, 14, 14, '2026-07-01', 1592, 186, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-07-01 10:00:00'),
    (15, 18, 15, 15, '2026-10-05', 1470, 129, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-10-05 10:00:00'),
    (16, 20, 16, 16, '2026-02-20', 753, 104, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Có một vết ố nhỏ ở góc trần, đã chụp ảnh lưu lại', 1, N'Lê Thị Thu Hà', '2026-02-20 10:00:00'),
    (17, 21, 17, 17, '2025-12-21', 790, 115, 2, N'✔ Giường ngủ gỗ 1m6 (x2)
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2025-12-21 10:00:00'),
    (18, 22, 18, 18, '2026-06-15', 1177, 151, 2, N'✔ Giường ngủ gỗ 1m6 (x2)
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-06-15 10:00:00'),
    (19, 23, 19, 19, '2026-09-01', 1214, 162, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP
    ✔ Tủ lạnh mini 90L', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-09-01 10:00:00'),
    (20, 25, 20, 20, '2025-11-11', 938, 159, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L', N'Có một vết ố nhỏ ở góc trần, đã chụp ảnh lưu lại', 1, N'Lê Thị Thu Hà', '2025-11-11 10:00:00'),
    (21, 26, 21, 21, '2026-07-10', 1416, 112, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-07-10 10:00:00'),
    (22, 27, 22, 22, '2026-03-01', 1012, 91, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-03-01 10:00:00'),
    (23, 29, 23, 23, '2026-05-15', 1086, 113, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✖ Bình nóng lạnh Ariston 20L: trầy xước nhẹ, đã ghi nhận lúc bàn giao
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-05-15 10:00:00'),
    (24, 30, 24, 24, '2026-09-15', 1473, 149, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✖ Bàn ghế làm việc: trầy xước nhẹ, đã ghi nhận lúc bàn giao
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Có một vết ố nhỏ ở góc trần, đã chụp ảnh lưu lại', 1, N'Lê Thị Thu Hà', '2026-09-15 10:00:00'),
    (25, 31, 25, 25, '2026-01-10', 1160, 135, 2, N'✔ Giường ngủ gỗ 1m6
    ✖ Tủ quần áo gỗ 2 cánh: trầy xước nhẹ, đã ghi nhận lúc bàn giao
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-01-10 10:00:00'),
    (26, 32, 26, 26, '2025-12-16', 1197, 146, 2, N'✖ Giường ngủ gỗ 1m6: trầy xước nhẹ, đã ghi nhận lúc bàn giao
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2025-12-16 10:00:00'),
    (27, 34, 27, 27, '2026-08-01', 1021, 103, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-08-01 10:00:00'),
    (28, 35, 28, 28, '2026-10-01', 1058, 114, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Có một vết ố nhỏ ở góc trần, đã chụp ảnh lưu lại', 1, N'Lê Thị Thu Hà', '2026-10-01 10:00:00'),
    (29, 4, 29, 29, '2026-01-01', 761, 108, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-01-01 10:00:00'),
    (30, 14, 30, 30, '2025-12-01', 1131, 128, 2, N'✔ Giường ngủ gỗ 1m6 (x2)
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2025-12-01 10:00:00'),
    (31, 19, 31, 31, '2026-03-01', 716, 93, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-03-01 10:00:00'),
    (32, 28, 32, 32, '2026-02-01', 1049, 102, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L', N'Có một vết ố nhỏ ở góc trần, đã chụp ảnh lưu lại', 1, N'Lê Thị Thu Hà', '2026-02-01 10:00:00'),
    (33, 36, 33, 33, '2026-04-01', 745, 100, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-04-01 10:00:00'),
    (34, 10, 34, 34, '2025-10-01', 983, 84, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✔ Máy lạnh Inverter 1.5 HP', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2025-10-01 10:00:00'),
    (35, 18, 35, 35, '2026-01-01', 679, 82, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✔ Bình nóng lạnh Ariston 20L
    ✖ Máy lạnh Inverter 1.5 HP: trầy xước nhẹ, đã ghi nhận lúc bàn giao', N'Tường sạch, sàn không hư hỏng', 1, N'Lê Thị Thu Hà', '2026-01-01 10:00:00'),
    (36, 26, 36, 36, '2025-12-01', 975, 80, 2, N'✔ Giường ngủ gỗ 1m6
    ✔ Tủ quần áo gỗ 2 cánh
    ✔ Bàn ghế làm việc
    ✖ Bình nóng lạnh Ariston 20L: trầy xước nhẹ, đã ghi nhận lúc bàn giao', N'Có một vết ố nhỏ ở góc trần, đã chụp ảnh lưu lại', 1, N'Lê Thị Thu Hà', '2025-12-01 10:00:00');
    SET IDENTITY_INSERT [checkin_inspections] OFF;
    -- service_rate_plans: 2 dòng
    SET IDENTITY_INSERT [service_rate_plans] ON;
    INSERT INTO [service_rate_plans] ([plan_id], [plan_name], [electric_unit_price], [water_unit_price], [effective_start_date], [effective_end_date]) VALUES
    (1, N'Bảng giá 2026', 3500, 15000, '2026-01-01', '2026-09-30'),
    (2, N'Bảng giá từ 10/2026', 3800, 16000, '2026-10-01', NULL);
    SET IDENTITY_INSERT [service_rate_plans] OFF;
    -- property_service_rates: 7 dòng
    SET IDENTITY_INSERT [property_service_rates] ON;
    INSERT INTO [property_service_rates] ([rate_id], [property_id], [service_name], [charge_type], [unit_price], [is_active]) VALUES
    (1, 1, N'Internet', N'FIXED_ROOM', 100000, 1),
    (2, 1, N'Rác và vệ sinh', N'FIXED_ROOM', 50000, 1),
    (3, 1, N'Gửi xe', N'PER_VEHICLE', 70000, 1),
    (4, 1, N'Vệ sinh khu chung', N'PER_PERSON', 30000, 1),
    (5, 2, N'Internet', N'FIXED_ROOM', 90000, 1),
    (6, 2, N'Rác và vệ sinh', N'FIXED_ROOM', 40000, 1),
    (7, 2, N'Gửi xe', N'PER_VEHICLE', 60000, 1);
    SET IDENTITY_INSERT [property_service_rates] OFF;
    -- rate_change_histories: 4 dòng
    SET IDENTITY_INSERT [rate_change_histories] ON;
    INSERT INTO [rate_change_histories] ([history_id], [property_id], [service_name], [old_price], [new_price], [changed_by], [changed_at]) VALUES
    (1, 2, N'Internet', 80000, 90000, 1, '2026-09-28 09:00:00'),
    (2, 1, N'Điện', 3500, 3800, 1, '2026-09-28 09:00:00'),
    (3, 2, N'Điện', 3500, 3800, 1, '2026-09-28 09:00:00'),
    (4, 1, N'Nước', 15000, 16000, 1, '2026-09-28 09:00:00');
    SET IDENTITY_INSERT [rate_change_histories] OFF;
    -- room_custom_rates: 4 dòng
    SET IDENTITY_INSERT [room_custom_rates] ON;
    INSERT INTO [room_custom_rates] ([custom_rate_id], [room_id], [rate_name], [custom_price], [notes]) VALUES
    (1, 6, N'Ưu đãi khách lâu năm', -100000, N'Khách ở trên 12 tháng'),
    (2, 13, N'Ưu đãi khách lâu năm', -100000, N'Khách ở trên 12 tháng'),
    (3, 8, N'Nuôi thú cưng', 100000, N'Một chú mèo, đã thỏa thuận'),
    (4, 27, N'Máy giặt dùng chung', 50000, N'Dùng máy giặt chung ở tầng 1');
    SET IDENTITY_INSERT [room_custom_rates] OFF;
    -- utility_reading_periods: 12 dòng
    SET IDENTITY_INSERT [utility_reading_periods] ON;
    INSERT INTO [utility_reading_periods] ([period_id], [property_id], [period_name], [start_date], [end_date], [is_closed]) VALUES
    (1, 1, N'Tháng 06/2026', '2026-06-01', '2026-06-30', 1),
    (2, 1, N'Tháng 07/2026', '2026-07-01', '2026-07-31', 1),
    (3, 1, N'Tháng 08/2026', '2026-08-01', '2026-08-31', 1),
    (4, 1, N'Tháng 09/2026', '2026-09-01', '2026-09-30', 1),
    (5, 1, N'Tháng 10/2026', '2026-10-01', '2026-10-31', 1),
    (6, 1, N'Tháng 11/2026', '2026-11-01', '2026-11-30', 0),
    (7, 2, N'Tháng 06/2026', '2026-06-01', '2026-06-30', 1),
    (8, 2, N'Tháng 07/2026', '2026-07-01', '2026-07-31', 1),
    (9, 2, N'Tháng 08/2026', '2026-08-01', '2026-08-31', 1),
    (10, 2, N'Tháng 09/2026', '2026-09-01', '2026-09-30', 1),
    (11, 2, N'Tháng 10/2026', '2026-10-01', '2026-10-31', 1),
    (12, 2, N'Tháng 11/2026', '2026-11-01', '2026-11-30', 1);
    SET IDENTITY_INSERT [utility_reading_periods] OFF;
    -- meter_readings: 170 dòng
    SET IDENTITY_INSERT [meter_readings] ON;
    INSERT INTO [meter_readings] ([reading_id], [period_id], [room_id], [old_electric], [new_electric], [old_water], [new_water], [reading_date], [recorded_by_user_id], [is_verified]) VALUES
    (1, 1, 1, 1000, 1130, 100, 104, '2026-06-30 09:00:00', 4, 1),
    (2, 2, 1, 1130, 1227, 104, 113, '2026-07-31 09:00:00', 4, 1),
    (3, 3, 1, 1227, 1340, 113, 121, '2026-08-31 09:00:00', 4, 1),
    (4, 4, 1, 1340, 1452, 121, 128, '2026-09-30 09:00:00', 4, 1),
    (5, 5, 1, 1452, 1566, 128, 134, '2026-10-31 09:00:00', 4, 1),
    (6, 6, 1, 1566, 1637, 134, 138, '2026-11-25 09:30:00', 4, 1),
    (7, 1, 2, 1037, 1135, 111, 118, '2026-06-30 09:00:00', 4, 1),
    (8, 2, 2, 1135, 1253, 118, 124, '2026-07-31 09:00:00', 4, 1),
    (9, 3, 2, 1253, 1386, 124, 129, '2026-08-31 09:00:00', 4, 1),
    (10, 4, 2, 1386, 1516, 129, 133, '2026-09-30 09:00:00', 4, 1),
    (11, 5, 2, 1516, 1603, 133, 142, '2026-10-31 09:00:00', 4, 1),
    (12, 6, 2, 1603, 1697, 142, 150, '2026-11-25 09:30:00', 4, 1),
    (13, 1, 3, 1074, 1191, 122, 126, '2026-06-30 09:00:00', 4, 1),
    (14, 2, 3, 1191, 1329, 126, 135, '2026-07-31 09:00:00', 4, 1),
    (15, 3, 3, 1329, 1429, 135, 143, '2026-08-31 09:00:00', 4, 1),
    (16, 4, 3, 1429, 1530, 143, 150, '2026-09-30 09:00:00', 4, 1),
    (17, 5, 3, 1530, 1634, 150, 156, '2026-10-31 09:00:00', 4, 1),
    (18, 6, 3, 1634, 1744, 156, 161, '2026-11-25 09:30:00', 4, 0),
    (19, 1, 4, 1111, 1248, 133, 140, '2026-06-30 09:00:00', 4, 1),
    (20, 2, 4, 1248, 1352, 140, 146, '2026-07-31 09:00:00', 4, 1),
    (21, 3, 4, 1352, 1472, 146, 151, '2026-08-31 09:00:00', 4, 1),
    (22, 4, 4, 1472, 1591, 151, 155, '2026-09-30 09:00:00', 4, 1),
    (23, 5, 4, 1591, 1668, 155, 164, '2026-10-31 09:00:00', 4, 1),
    (24, 1, 5, 1148, 1326, 144, 148, '2026-06-30 09:00:00', 4, 1),
    (25, 2, 5, 1326, 1538, 148, 157, '2026-07-31 09:00:00', 4, 1),
    (26, 3, 5, 1538, 1777, 157, 165, '2026-08-31 09:00:00', 4, 1),
    (27, 4, 5, 1777, 1929, 165, 172, '2026-09-30 09:00:00', 4, 1),
    (28, 5, 5, 1929, 2087, 172, 178, '2026-10-31 09:00:00', 4, 1),
    (29, 6, 5, 2087, 2257, 178, 183, '2026-11-25 09:30:00', 4, 1),
    (30, 1, 6, 1185, 1396, 155, 162, '2026-06-30 09:00:00', 4, 1),
    (31, 2, 6, 1396, 1643, 162, 168, '2026-07-31 09:00:00', 4, 1),
    (32, 3, 6, 1643, 1825, 168, 173, '2026-08-31 09:00:00', 4, 1),
    (33, 4, 6, 1825, 2007, 173, 177, '2026-09-30 09:00:00', 4, 1),
    (34, 5, 6, 2007, 2193, 177, 186, '2026-10-31 09:00:00', 4, 1),
    (35, 6, 6, 2193, 2320, 186, 194, '2026-11-25 09:30:00', 4, 1),
    (36, 6, 7, 1222, 1348, 166, 171, '2026-11-25 09:30:00', 4, 1),
    (37, 1, 8, 1259, 1426, 177, 184, '2026-06-30 09:00:00', 4, 1),
    (38, 2, 8, 1426, 1624, 184, 190, '2026-07-31 09:00:00', 4, 1),
    (39, 3, 8, 1624, 1845, 190, 195, '2026-08-31 09:00:00', 4, 1),
    (40, 4, 8, 1845, 1988, 195, 199, '2026-09-30 09:00:00', 4, 1),
    (41, 5, 8, 1988, 2136, 199, 208, '2026-10-31 09:00:00', 4, 1),
    (42, 6, 8, 2136, 2294, 208, 216, '2026-11-25 09:30:00', 4, 1),
    (43, 1, 9, 1296, 1427, 188, 192, '2026-06-30 09:00:00', 4, 1),
    (44, 2, 9, 1427, 1525, 192, 201, '2026-07-31 09:00:00', 4, 1),
    (45, 3, 9, 1525, 1639, 201, 209, '2026-08-31 09:00:00', 4, 1),
    (46, 4, 9, 1639, 1752, 209, 216, '2026-09-30 09:00:00', 4, 1),
    (47, 5, 9, 1752, 1867, 216, 222, '2026-10-31 09:00:00', 4, 1),
    (48, 6, 9, 1867, 1947, 222, 227, '2026-11-25 09:30:00', 4, 1),
    (49, 1, 10, 1333, 1432, 109, 116, '2026-06-30 09:00:00', 4, 1),
    (50, 2, 10, 1432, 1551, 116, 122, '2026-07-31 09:00:00', 4, 1),
    (51, 3, 10, 1551, 1625, 122, 125, '2026-08-31 09:00:00', 4, 1),
    (52, 4, 10, 1625, 1709, 125, 129, '2026-09-30 09:00:00', 4, 1),
    (53, 5, 10, 1709, 1797, 129, 138, '2026-10-31 09:00:00', 4, 1),
    (54, 6, 10, 1797, 1892, 138, 146, '2026-11-25 09:30:00', 4, 0),
    (55, 1, 11, 1370, 1488, 120, 124, '2026-06-30 09:00:00', 4, 1),
    (56, 2, 11, 1488, 1627, 124, 133, '2026-07-31 09:00:00', 4, 1),
    (57, 3, 11, 1627, 1728, 133, 141, '2026-08-31 09:00:00', 4, 1),
    (58, 4, 11, 1728, 1830, 141, 148, '2026-09-30 09:00:00', 4, 1),
    (59, 5, 11, 1830, 1935, 148, 154, '2026-10-31 09:00:00', 4, 1),
    (60, 6, 11, 1935, 2046, 154, 159, '2026-11-25 09:30:00', 4, 1),
    (61, 1, 12, 1407, 1545, 131, 138, '2026-06-30 09:00:00', 4, 1),
    (62, 2, 12, 1545, 1651, 138, 144, '2026-07-31 09:00:00', 4, 1),
    (63, 3, 12, 1651, 1772, 144, 149, '2026-08-31 09:00:00', 4, 1),
    (64, 4, 12, 1772, 2182, 149, 153, '2026-09-30 09:00:00', 4, 1),
    (65, 5, 12, 2182, 2260, 153, 162, '2026-10-31 09:00:00', 4, 1),
    (66, 6, 12, 2260, 2346, 162, 170, '2026-11-25 09:30:00', 4, 1),
    (67, 1, 13, 1444, 1624, 142, 146, '2026-06-30 09:00:00', 4, 1),
    (68, 2, 13, 1624, 1838, 146, 155, '2026-07-31 09:00:00', 4, 1),
    (69, 3, 13, 1838, 2079, 155, 163, '2026-08-31 09:00:00', 4, 1),
    (70, 4, 13, 2079, 2233, 163, 170, '2026-09-30 09:00:00', 4, 1),
    (71, 5, 13, 2233, 2393, 170, 176, '2026-10-31 09:00:00', 4, 1),
    (72, 6, 13, 2393, 2564, 176, 181, '2026-11-25 09:30:00', 4, 1),
    (73, 1, 14, 1481, 1694, 153, 160, '2026-06-30 09:00:00', 4, 1),
    (74, 2, 14, 1694, 1943, 160, 166, '2026-07-31 09:00:00', 4, 1),
    (75, 3, 14, 1943, 2127, 166, 171, '2026-08-31 09:00:00', 4, 1),
    (76, 4, 14, 2127, 2311, 171, 175, '2026-09-30 09:00:00', 4, 1),
    (77, 1, 16, 1555, 1724, 175, 182, '2026-06-30 09:00:00', 4, 1),
    (78, 2, 16, 1724, 1924, 182, 188, '2026-07-31 09:00:00', 4, 1),
    (79, 3, 16, 1924, 2147, 188, 193, '2026-08-31 09:00:00', 4, 1),
    (80, 4, 16, 2147, 2292, 193, 197, '2026-09-30 09:00:00', 4, 1),
    (81, 5, 16, 2292, 2442, 197, 206, '2026-10-31 09:00:00', 4, 1),
    (82, 6, 16, 2442, 2601, 206, 214, '2026-11-25 09:30:00', 4, 1),
    (83, 2, 17, 1592, 1692, 186, 195, '2026-07-31 09:00:00', 4, 1),
    (84, 3, 17, 1692, 1807, 195, 203, '2026-08-31 09:00:00', 4, 1),
    (85, 4, 17, 1807, 1921, 203, 210, '2026-09-30 09:00:00', 4, 1),
    (86, 5, 17, 1921, 2037, 210, 216, '2026-10-31 09:00:00', 4, 1),
    (87, 6, 17, 2037, 2118, 216, 221, '2026-11-25 09:30:00', 4, 1),
    (88, 1, 18, 1029, 1129, 107, 114, '2026-06-30 09:00:00', 4, 1),
    (89, 2, 18, 1129, 1249, 114, 120, '2026-07-31 09:00:00', 4, 1),
    (90, 3, 18, 1249, 1385, 120, 125, '2026-08-31 09:00:00', 4, 1),
    (91, 4, 18, 1385, 1470, 125, 129, '2026-09-30 09:00:00', 4, 1),
    (92, 5, 18, 1470, 1548, 129, 137, '2026-10-31 09:00:00', 4, 1),
    (93, 6, 18, 1548, 1644, 137, 145, '2026-11-25 09:30:00', 4, 1),
    (94, 1, 19, 1066, 1186, 118, 122, '2026-06-30 09:00:00', 4, 1),
    (95, 2, 19, 1186, 1326, 122, 131, '2026-07-31 09:00:00', 4, 1),
    (96, 3, 19, 1326, 1428, 131, 139, '2026-08-31 09:00:00', 4, 1),
    (97, 4, 19, 1428, 1531, 139, 146, '2026-09-30 09:00:00', 4, 1),
    (98, 5, 19, 1531, 1636, 146, 152, '2026-10-31 09:00:00', 4, 1),
    (99, 6, 19, 1636, 1725, 152, 156, '2026-11-25 09:30:00', 4, 1),
    (100, 1, 20, 1103, 1242, 129, 136, '2026-06-30 09:00:00', 4, 1),
    (101, 2, 20, 1242, 1349, 136, 142, '2026-07-31 09:00:00', 4, 1),
    (102, 3, 20, 1349, 1471, 142, 147, '2026-08-31 09:00:00', 4, 1),
    (103, 4, 20, 1471, 1592, 147, 151, '2026-09-30 09:00:00', 4, 1),
    (104, 5, 20, 1592, 1671, 151, 160, '2026-10-31 09:00:00', 4, 1),
    (105, 6, 20, 1671, 1757, 160, 168, '2026-11-25 09:30:00', 4, 1),
    (106, 1, 21, 1140, 1322, 140, 144, '2026-06-30 09:00:00', 4, 1),
    (107, 2, 21, 1322, 1538, 144, 153, '2026-07-31 09:00:00', 4, 1),
    (108, 3, 21, 1538, 1781, 153, 161, '2026-08-31 09:00:00', 4, 1),
    (109, 4, 21, 1781, 1936, 161, 168, '2026-09-30 09:00:00', 4, 1),
    (110, 5, 21, 1936, 2098, 168, 174, '2026-10-31 09:00:00', 4, 1),
    (111, 6, 21, 2098, 2271, 174, 179, '2026-11-25 09:30:00', 4, 1),
    (112, 1, 22, 1177, 1292, 151, 155, '2026-06-30 09:00:00', 4, 1),
    (113, 2, 22, 1292, 1543, 155, 161, '2026-07-31 09:00:00', 4, 1),
    (114, 3, 22, 1543, 1729, 161, 166, '2026-08-31 09:00:00', 4, 1),
    (115, 4, 22, 1729, 1915, 166, 170, '2026-09-30 09:00:00', 4, 1),
    (116, 5, 22, 1915, 2275, 170, 179, '2026-10-31 09:00:00', 4, 1),
    (117, 6, 22, 2275, 2405, 179, 187, '2026-11-25 09:30:00', 4, 1),
    (118, 4, 23, 1214, 1405, 162, 169, '2026-09-30 09:00:00', 4, 1),
    (119, 5, 23, 1405, 1532, 169, 175, '2026-10-31 09:00:00', 4, 1),
    (120, 6, 23, 1532, 1670, 175, 180, '2026-11-25 09:30:00', 4, 0),
    (121, 7, 25, 1288, 1408, 184, 188, '2026-06-30 09:00:00', 4, 1),
    (122, 8, 25, 1408, 1499, 188, 197, '2026-07-31 09:00:00', 4, 1),
    (123, 9, 25, 1499, 1604, 197, 205, '2026-08-31 09:00:00', 4, 1),
    (124, 10, 25, 1604, 1708, 205, 212, '2026-09-30 09:00:00', 4, 1),
    (125, 11, 25, 1708, 1813, 212, 243, '2026-10-31 09:00:00', 4, 1),
    (126, 12, 25, 1813, 1879, 243, 247, '2026-11-25 09:30:00', 4, 1),
    (127, 7, 26, 1325, 1416, 105, 112, '2026-06-30 09:00:00', 4, 1),
    (128, 8, 26, 1416, 1493, 112, 116, '2026-07-31 09:00:00', 4, 1),
    (129, 9, 26, 1493, 1616, 116, 121, '2026-08-31 09:00:00', 4, 1),
    (130, 10, 26, 1616, 1693, 121, 125, '2026-09-30 09:00:00', 4, 1),
    (131, 11, 26, 1693, 1774, 125, 134, '2026-10-31 09:00:00', 4, 1),
    (132, 12, 26, 1774, 1861, 134, 142, '2026-11-25 09:30:00', 4, 1),
    (133, 7, 27, 1362, 1471, 116, 120, '2026-06-30 09:00:00', 4, 1),
    (134, 8, 27, 1471, 1598, 120, 129, '2026-07-31 09:00:00', 4, 1),
    (135, 9, 27, 1598, 1691, 129, 137, '2026-08-31 09:00:00', 4, 1),
    (136, 10, 27, 1691, 1785, 137, 144, '2026-09-30 09:00:00', 4, 1),
    (137, 11, 27, 1785, 1881, 144, 150, '2026-10-31 09:00:00', 4, 1),
    (138, 12, 27, 1881, 1946, 150, 155, '2026-11-25 09:30:00', 4, 1),
    (139, 7, 28, 1399, 1525, 127, 134, '2026-06-30 09:00:00', 4, 1),
    (140, 8, 28, 1525, 1622, 134, 140, '2026-07-31 09:00:00', 4, 1),
    (141, 9, 28, 1622, 1733, 140, 145, '2026-08-31 09:00:00', 4, 1),
    (142, 7, 29, 1436, 1587, 138, 142, '2026-06-30 09:00:00', 4, 1),
    (143, 8, 29, 1587, 1767, 142, 151, '2026-07-31 09:00:00', 4, 1),
    (144, 9, 29, 1767, 1969, 151, 159, '2026-08-31 09:00:00', 4, 1),
    (145, 10, 29, 1969, 2098, 159, 166, '2026-09-30 09:00:00', 4, 1),
    (146, 11, 29, 2098, 2232, 166, 172, '2026-10-31 09:00:00', 4, 1),
    (147, 12, 29, 2232, 2376, 172, 177, '2026-11-25 09:30:00', 4, 1),
    (148, 10, 30, 1473, 1555, 149, 151, '2026-09-30 09:00:00', 4, 1),
    (149, 11, 30, 1555, 1712, 151, 160, '2026-10-31 09:00:00', 4, 1),
    (150, 12, 30, 1712, 1820, 160, 168, '2026-11-25 09:30:00', 4, 1),
    (151, 7, 31, 1510, 1596, 160, 164, '2026-06-30 09:00:00', 4, 1),
    (152, 8, 31, 1596, 1700, 164, 173, '2026-07-31 09:00:00', 4, 1),
    (153, 9, 31, 1700, 1818, 173, 181, '2026-08-31 09:00:00', 4, 1),
    (154, 10, 31, 1818, 1933, 181, 188, '2026-09-30 09:00:00', 4, 1),
    (155, 11, 31, 1933, 2010, 188, 194, '2026-10-31 09:00:00', 4, 1),
    (156, 12, 31, 2010, 2093, 194, 199, '2026-11-25 09:30:00', 4, 1),
    (157, 7, 32, 1547, 1650, 171, 178, '2026-06-30 09:00:00', 4, 1),
    (158, 8, 32, 1650, 1772, 178, 184, '2026-07-31 09:00:00', 4, 1),
    (159, 9, 32, 1772, 1859, 184, 189, '2026-08-31 09:00:00', 4, 1),
    (160, 10, 32, 1859, 1948, 189, 193, '2026-09-30 09:00:00', 4, 1),
    (161, 11, 32, 1948, 2039, 193, 202, '2026-10-31 09:00:00', 4, 1),
    (162, 12, 32, 2039, 2136, 202, 210, '2026-11-25 09:30:00', 4, 1),
    (163, 9, 34, 1021, 1145, 103, 108, '2026-08-31 09:00:00', 4, 1),
    (164, 10, 34, 1145, 1223, 108, 112, '2026-09-30 09:00:00', 4, 1),
    (165, 11, 34, 1223, 1305, 112, 121, '2026-10-31 09:00:00', 4, 1),
    (166, 12, 34, 1305, 1393, 121, 129, '2026-11-25 09:30:00', 4, 1),
    (167, 11, 35, 1058, 1208, 114, 120, '2026-10-31 09:00:00', 4, 1),
    (168, 12, 35, 1208, 1310, 120, 125, '2026-11-25 09:30:00', 4, 1),
    (169, 7, 36, 1095, 1293, 125, 132, '2026-06-30 09:00:00', 4, 1),
    (170, 8, 36, 1293, 1446, 132, 138, '2026-07-31 09:00:00', 4, 1);
    SET IDENTITY_INSERT [meter_readings] OFF;
    -- meter_adjustment_logs: 2 dòng
    SET IDENTITY_INSERT [meter_adjustment_logs] ON;
    INSERT INTO [meter_adjustment_logs] ([adj_id], [reading_id], [adjusted_field], [old_val], [new_val], [reason], [adjusted_by], [adjusted_at]) VALUES
    (1, 26, N'NEW_ELECTRIC', 1817, 1777, N'Ghi nhầm số, đã đối chiếu lại ảnh công tơ', 2, '2026-09-02 10:00:00'),
    (2, 130, N'NEW_WATER', 119, 125, N'Khách báo số nước thực tế cao hơn, đã kiểm tra lại đồng hồ', 2, '2026-10-03 10:00:00');
    SET IDENTITY_INSERT [meter_adjustment_logs] OFF;
    -- meter_anomaly_alerts: 3 dòng
    SET IDENTITY_INSERT [meter_anomaly_alerts] ON;
    INSERT INTO [meter_anomaly_alerts] ([alert_id], [reading_id], [utility_type], [increase_percentage], [alert_message], [is_resolved]) VALUES
    (1, 64, N'ELECTRIC', 118.5, N'Phòng H204: điện tháng 9 tăng 118% so với trung bình 3 kỳ trước', 1),
    (2, 116, N'ELECTRIC', 96.0, N'Phòng H306: điện tháng 10 tăng 96% so với trung bình 3 kỳ trước', 0),
    (3, 125, N'WATER', 210.0, N'Phòng B101: nước tháng 10 tăng 210% so với trung bình 3 kỳ trước', 0);
    SET IDENTITY_INSERT [meter_anomaly_alerts] OFF;
    -- monthly_billing_periods: 11 dòng
    SET IDENTITY_INSERT [monthly_billing_periods] ON;
    INSERT INTO [monthly_billing_periods] ([billing_period_id], [property_id], [month_year], [creation_date], [status]) VALUES
    (1, 1, N'2026-06', '2026-07-01 09:00:00', N'CLOSED'),
    (2, 1, N'2026-07', '2026-08-01 09:00:00', N'CLOSED'),
    (3, 1, N'2026-08', '2026-09-01 09:00:00', N'CLOSED'),
    (4, 1, N'2026-09', '2026-10-01 09:00:00', N'CLOSED'),
    (5, 1, N'2026-10', '2026-11-01 09:00:00', N'CLOSED'),
    (6, 2, N'2026-06', '2026-07-01 09:00:00', N'CLOSED'),
    (7, 2, N'2026-07', '2026-08-01 09:00:00', N'CLOSED'),
    (8, 2, N'2026-08', '2026-09-01 09:00:00', N'CLOSED'),
    (9, 2, N'2026-09', '2026-10-01 09:00:00', N'CLOSED'),
    (10, 2, N'2026-10', '2026-11-01 09:00:00', N'CLOSED'),
    (11, 2, N'2026-11', '2026-11-26 09:00:00', N'PUBLISHED');
    SET IDENTITY_INSERT [monthly_billing_periods] OFF;
    -- calculated_monthly_fees: 150 dòng
    SET IDENTITY_INSERT [calculated_monthly_fees] ON;
    INSERT INTO [calculated_monthly_fees] ([calculated_fee_id], [billing_period_id], [room_id], [contract_id], [rent_amount], [electric_amount], [water_amount], [service_amount], [surcharge_amount], [discount_amount], [late_penalty_amount], [total_calculated_amount]) VALUES
    (1, 1, 1, 1, 2800000, 455000, 60000, 180000, 0, 0, 0, 3495000),
    (2, 1, 2, 2, 2800000, 343000, 105000, 320000, 0, 0, 0, 3568000),
    (3, 1, 3, 3, 2800000, 409500, 60000, 280000, 0, 0, 0, 3549500),
    (4, 1, 4, 29, 2800000, 479500, 105000, 180000, 0, 0, 0, 3564500),
    (5, 1, 5, 4, 3600000, 623000, 60000, 280000, 0, 0, 0, 4563000),
    (6, 1, 6, 5, 3600000, 738500, 105000, 210000, 0, 100000, 0, 4553500),
    (7, 1, 8, 7, 4300000, 584500, 105000, 310000, 100000, 0, 0, 5399500),
    (8, 1, 9, 8, 2900000, 458500, 60000, 280000, 0, 0, 0, 3698500),
    (9, 1, 10, 34, 2900000, 346500, 105000, 320000, 0, 0, 0, 3671500),
    (10, 1, 11, 10, 2900000, 413000, 60000, 320000, 0, 0, 0, 3693000),
    (11, 1, 12, 11, 2900000, 483000, 105000, 310000, 0, 0, 0, 3798000),
    (12, 1, 13, 12, 3400000, 630000, 60000, 250000, 0, 100000, 0, 4240000),
    (13, 1, 14, 30, 3700000, 745500, 105000, 320000, 0, 0, 0, 4870500),
    (14, 1, 16, 13, 4400000, 591500, 105000, 180000, 0, 0, 0, 5276500),
    (15, 1, 18, 35, 3000000, 350000, 105000, 250000, 0, 0, 0, 3705000),
    (16, 1, 19, 31, 3000000, 420000, 60000, 250000, 0, 0, 0, 3730000),
    (17, 1, 20, 16, 3000000, 486500, 105000, 250000, 0, 0, 0, 3841500),
    (18, 1, 21, 17, 3800000, 637000, 60000, 180000, 0, 0, 0, 4677000),
    (19, 1, 22, 18, 2026667, 402500, 60000, 250000, 0, 0, 0, 2739167),
    (20, 6, 25, 20, 2500000, 420000, 60000, 180000, 0, 0, 0, 3160000),
    (21, 6, 26, 36, 2500000, 318500, 105000, 180000, 0, 0, 0, 3103500),
    (22, 6, 27, 22, 2500000, 381500, 60000, 240000, 50000, 0, 0, 3231500),
    (23, 6, 28, 32, 2500000, 441000, 105000, 180000, 0, 0, 0, 3226000),
    (24, 6, 29, 23, 3200000, 528500, 60000, 180000, 0, 0, 0, 3968500),
    (25, 6, 31, 25, 2500000, 301000, 60000, 120000, 0, 0, 0, 2981000),
    (26, 6, 32, 26, 2500000, 360500, 105000, 240000, 0, 0, 0, 3205500),
    (27, 6, 36, 33, 3200000, 693000, 105000, 180000, 0, 0, 0, 4178000),
    (28, 2, 1, 1, 2800000, 339500, 135000, 180000, 0, 0, 0, 3454500),
    (29, 2, 2, 2, 2800000, 413000, 90000, 320000, 0, 0, 0, 3623000),
    (30, 2, 3, 3, 2800000, 483000, 135000, 280000, 0, 0, 0, 3698000),
    (31, 2, 4, 29, 2800000, 364000, 90000, 180000, 0, 0, 0, 3434000),
    (32, 2, 5, 4, 3600000, 742000, 135000, 280000, 0, 0, 0, 4757000),
    (33, 2, 6, 5, 3600000, 864500, 90000, 210000, 0, 100000, 0, 4664500),
    (34, 2, 8, 7, 4300000, 693000, 90000, 280000, 100000, 0, 0, 5463000),
    (35, 2, 9, 8, 2900000, 343000, 135000, 280000, 0, 0, 0, 3658000),
    (36, 2, 10, 34, 2900000, 416500, 90000, 320000, 0, 0, 0, 3726500),
    (37, 2, 11, 10, 2900000, 486500, 135000, 320000, 0, 0, 0, 3841500),
    (38, 2, 12, 11, 2900000, 371000, 90000, 310000, 0, 0, 0, 3671000),
    (39, 2, 13, 12, 3400000, 749000, 135000, 250000, 0, 100000, 0, 4434000),
    (40, 2, 14, 30, 3700000, 871500, 90000, 320000, 0, 0, 0, 4981500),
    (41, 2, 16, 13, 4400000, 700000, 90000, 180000, 0, 0, 0, 5370000),
    (42, 2, 17, 14, 3000000, 350000, 135000, 350000, 0, 0, 0, 3835000),
    (43, 2, 18, 35, 3000000, 420000, 90000, 250000, 0, 0, 0, 3760000),
    (44, 2, 19, 31, 3000000, 490000, 135000, 250000, 0, 0, 0, 3875000),
    (45, 2, 20, 16, 3000000, 374500, 90000, 250000, 0, 0, 0, 3714500),
    (46, 2, 21, 17, 3800000, 756000, 135000, 180000, 0, 0, 0, 4871000),
    (47, 2, 22, 18, 3800000, 878500, 90000, 250000, 0, 0, 0, 5018500),
    (48, 7, 25, 20, 2500000, 318500, 135000, 180000, 0, 0, 0, 3133500),
    (49, 7, 26, 21, 1774194, 269500, 60000, 120000, 0, 0, 0, 2223694),
    (50, 7, 27, 22, 2500000, 444500, 135000, 240000, 50000, 0, 0, 3369500),
    (51, 7, 28, 32, 2500000, 339500, 90000, 180000, 0, 0, 0, 3109500),
    (52, 7, 29, 23, 3200000, 630000, 135000, 180000, 0, 0, 0, 4145000),
    (53, 7, 31, 25, 2500000, 364000, 135000, 120000, 0, 0, 0, 3119000),
    (54, 7, 32, 26, 2500000, 427000, 90000, 240000, 0, 0, 0, 3257000),
    (55, 7, 36, 33, 3200000, 535500, 90000, 180000, 0, 0, 0, 4005500),
    (56, 3, 1, 1, 2800000, 395500, 120000, 180000, 0, 0, 0, 3495500),
    (57, 3, 2, 2, 2800000, 465500, 75000, 320000, 0, 0, 0, 3660500),
    (58, 3, 3, 3, 2800000, 350000, 120000, 280000, 0, 0, 0, 3550000),
    (59, 3, 4, 29, 2800000, 420000, 75000, 180000, 0, 0, 0, 3475000),
    (60, 3, 5, 4, 3600000, 836500, 120000, 280000, 0, 0, 0, 4836500),
    (61, 3, 6, 5, 3600000, 637000, 75000, 210000, 0, 100000, 0, 4422000),
    (62, 3, 8, 7, 4300000, 773500, 75000, 280000, 100000, 0, 0, 5528500),
    (63, 3, 9, 8, 2900000, 399000, 120000, 280000, 0, 0, 0, 3699000),
    (64, 3, 10, 9, 1590323, 259000, 45000, 180000, 0, 0, 0, 2074323),
    (65, 3, 11, 10, 2900000, 353500, 120000, 320000, 0, 0, 0, 3693500),
    (66, 3, 12, 11, 2900000, 423500, 75000, 310000, 0, 0, 0, 3708500),
    (67, 3, 13, 12, 3400000, 843500, 120000, 250000, 0, 100000, 0, 4513500),
    (68, 3, 14, 30, 3700000, 644000, 75000, 320000, 0, 0, 0, 4739000),
    (69, 3, 16, 13, 4400000, 780500, 75000, 180000, 0, 0, 0, 5435500),
    (70, 3, 17, 14, 3000000, 402500, 120000, 350000, 0, 0, 0, 3872500),
    (71, 3, 18, 35, 3000000, 476000, 75000, 250000, 0, 0, 0, 3801000),
    (72, 3, 19, 31, 3000000, 357000, 120000, 250000, 0, 0, 0, 3727000),
    (73, 3, 20, 16, 3000000, 427000, 75000, 250000, 0, 0, 0, 3752000),
    (74, 3, 21, 17, 3800000, 850500, 120000, 180000, 0, 0, 0, 4950500),
    (75, 3, 22, 18, 3800000, 651000, 75000, 250000, 0, 0, 0, 4776000),
    (76, 8, 25, 20, 2500000, 367500, 120000, 180000, 0, 0, 0, 3167500),
    (77, 8, 26, 21, 2500000, 430500, 75000, 120000, 0, 0, 0, 3125500),
    (78, 8, 27, 22, 2500000, 325500, 120000, 240000, 50000, 0, 0, 3235500),
    (79, 8, 28, 32, 2500000, 388500, 75000, 180000, 0, 0, 0, 3143500),
    (80, 8, 29, 23, 3200000, 707000, 120000, 180000, 0, 0, 0, 4207000),
    (81, 8, 31, 25, 2500000, 413000, 120000, 180000, 0, 0, 0, 3213000),
    (82, 8, 32, 26, 2500000, 304500, 75000, 240000, 0, 0, 0, 3119500),
    (83, 8, 34, 27, 2500000, 434000, 75000, 180000, 0, 0, 0, 3189000),
    (84, 4, 1, 1, 2800000, 392000, 105000, 180000, 0, 0, 0, 3477000),
    (85, 4, 2, 2, 2800000, 455000, 60000, 320000, 0, 0, 0, 3635000),
    (86, 4, 3, 3, 2800000, 353500, 105000, 360000, 0, 0, 0, 3618500),
    (87, 4, 4, 29, 2800000, 416500, 60000, 180000, 0, 0, 0, 3456500),
    (88, 4, 5, 4, 3600000, 532000, 105000, 280000, 0, 0, 0, 4517000),
    (89, 4, 6, 5, 3600000, 637000, 60000, 210000, 0, 100000, 0, 4407000),
    (90, 4, 8, 7, 4300000, 500500, 60000, 280000, 100000, 0, 0, 5240500),
    (91, 4, 9, 8, 2900000, 395500, 105000, 280000, 0, 0, 0, 3680500),
    (92, 4, 10, 9, 2900000, 294000, 60000, 180000, 0, 0, 0, 3434000),
    (93, 4, 11, 10, 2900000, 357000, 105000, 320000, 0, 0, 0, 3682000),
    (94, 4, 12, 11, 2900000, 1435000, 60000, 310000, 0, 0, 0, 4705000),
    (95, 4, 13, 12, 3400000, 539000, 105000, 250000, 0, 100000, 0, 4194000),
    (96, 4, 14, 30, 3700000, 644000, 60000, 320000, 0, 0, 0, 4724000),
    (97, 4, 16, 13, 4400000, 507500, 60000, 180000, 0, 0, 0, 5147500),
    (98, 4, 17, 14, 3000000, 399000, 105000, 350000, 0, 0, 0, 3854000),
    (99, 4, 18, 35, 3000000, 297500, 60000, 250000, 0, 0, 0, 3607500),
    (100, 4, 19, 31, 3000000, 360500, 105000, 250000, 0, 0, 0, 3715500),
    (101, 4, 20, 16, 3000000, 423500, 60000, 250000, 0, 0, 0, 3733500),
    (102, 4, 21, 17, 3800000, 542500, 105000, 180000, 0, 0, 0, 4627500),
    (103, 4, 22, 18, 3800000, 651000, 60000, 250000, 0, 0, 0, 4761000),
    (104, 4, 23, 19, 4500000, 668500, 105000, 280000, 0, 0, 0, 5553500),
    (105, 9, 25, 20, 2500000, 364000, 105000, 180000, 0, 0, 0, 3149000),
    (106, 9, 26, 21, 2500000, 269500, 60000, 120000, 0, 0, 0, 2949500),
    (107, 9, 27, 22, 2500000, 329000, 105000, 240000, 50000, 0, 0, 3224000),
    (108, 9, 29, 23, 3200000, 451500, 105000, 180000, 0, 0, 0, 3936500),
    (109, 9, 30, 24, 1706667, 287000, 30000, 180000, 0, 0, 0, 2203667),
    (110, 9, 31, 25, 2500000, 402500, 105000, 180000, 0, 0, 0, 3187500),
    (111, 9, 32, 26, 2500000, 311500, 60000, 240000, 0, 0, 0, 3111500),
    (112, 9, 34, 27, 2500000, 273000, 60000, 180000, 0, 0, 0, 3013000),
    (113, 5, 1, 1, 2800000, 433200, 96000, 180000, 0, 0, 0, 3509200),
    (114, 5, 2, 2, 2800000, 330600, 144000, 320000, 0, 0, 0, 3594600),
    (115, 5, 3, 3, 2800000, 395200, 96000, 360000, 0, 0, 0, 3651200),
    (116, 5, 4, 29, 2800000, 292600, 144000, 180000, 0, 0, 0, 3416600),
    (117, 5, 5, 4, 3600000, 600400, 96000, 280000, 0, 0, 0, 4576400),
    (118, 5, 6, 5, 3600000, 706800, 144000, 210000, 0, 100000, 0, 4560800),
    (119, 5, 8, 7, 4300000, 562400, 144000, 280000, 100000, 0, 0, 5386400),
    (120, 5, 9, 8, 2900000, 437000, 96000, 280000, 0, 0, 0, 3713000),
    (121, 5, 10, 9, 2900000, 334400, 144000, 180000, 0, 0, 0, 3558400),
    (122, 5, 11, 10, 2900000, 399000, 96000, 320000, 0, 0, 0, 3715000),
    (123, 5, 12, 11, 2900000, 296400, 144000, 460000, 0, 0, 0, 3800400),
    (124, 5, 13, 12, 3400000, 608000, 96000, 250000, 0, 100000, 0, 4254000),
    (125, 5, 16, 13, 4400000, 570000, 144000, 180000, 0, 0, 0, 5294000),
    (126, 5, 17, 14, 3000000, 440800, 96000, 350000, 0, 0, 0, 3886800),
    (127, 5, 18, 15, 2612903, 296400, 128000, 250000, 0, 0, 0, 3287303),
    (128, 5, 19, 31, 3000000, 399000, 96000, 250000, 0, 0, 0, 3745000),
    (129, 5, 20, 16, 3000000, 300200, 144000, 250000, 0, 0, 540000, 4234200),
    (130, 5, 21, 17, 3800000, 615600, 96000, 180000, 0, 0, 0, 4691600),
    (131, 5, 22, 18, 3800000, 1368000, 144000, 280000, 0, 0, 0, 5592000),
    (132, 5, 23, 19, 4500000, 482600, 96000, 280000, 0, 0, 0, 5358600),
    (133, 10, 25, 20, 2500000, 399000, 496000, 190000, 0, 0, 0, 3585000),
    (134, 10, 26, 21, 2500000, 307800, 144000, 130000, 0, 0, 0, 3081800),
    (135, 10, 27, 22, 2500000, 364800, 96000, 250000, 50000, 0, 0, 3260800),
    (136, 10, 29, 23, 3200000, 509200, 96000, 190000, 0, 0, 0, 3995200),
    (137, 10, 30, 24, 3200000, 596600, 144000, 190000, 0, 0, 0, 4130600),
    (138, 10, 31, 25, 2500000, 292600, 96000, 190000, 0, 0, 0, 3078600),
    (139, 10, 32, 26, 2500000, 345800, 144000, 250000, 0, 0, 0, 3239800),
    (140, 10, 34, 27, 2500000, 311600, 144000, 190000, 0, 0, 0, 3145600),
    (141, 10, 35, 28, 3200000, 570000, 96000, 190000, 0, 0, 0, 4056000),
    (142, 11, 25, 20, 2250000, 250800, 64000, 190000, 0, 0, 0, 2754800),
    (143, 11, 26, 21, 2500000, 330600, 128000, 130000, 0, 0, 0, 3088600),
    (144, 11, 27, 22, 2500000, 247000, 80000, 250000, 50000, 0, 0, 3127000),
    (145, 11, 29, 23, 3200000, 547200, 80000, 190000, 0, 0, 0, 4017200),
    (146, 11, 30, 24, 3200000, 410400, 128000, 190000, 0, 0, 0, 3928400),
    (147, 11, 31, 25, 2500000, 315400, 80000, 190000, 0, 0, 0, 3085400),
    (148, 11, 32, 26, 2500000, 368600, 128000, 250000, 0, 0, 0, 3246600),
    (149, 11, 34, 27, 2500000, 334400, 128000, 190000, 0, 0, 0, 3152400),
    (150, 11, 35, 28, 3200000, 387600, 80000, 190000, 0, 0, 0, 3857600);
    SET IDENTITY_INSERT [calculated_monthly_fees] OFF;
    -- fee_item_details: 990 dòng
    SET IDENTITY_INSERT [fee_item_details] ON;
    INSERT INTO [fee_item_details] ([detail_id], [calculated_fee_id], [item_name], [quantity], [unit_price], [subtotal]) VALUES
    (1, 1, N'Tiền phòng', 1, 2800000, 2800000),
    (2, 1, N'Điện', 130, 3500, 455000),
    (3, 1, N'Nước', 4, 15000, 60000),
    (4, 1, N'Internet', 1, 100000, 100000),
    (5, 1, N'Rác và vệ sinh', 1, 50000, 50000),
    (6, 1, N'Vệ sinh khu chung', 1, 30000, 30000),
    (7, 2, N'Tiền phòng', 1, 2800000, 2800000),
    (8, 2, N'Điện', 98, 3500, 343000),
    (9, 2, N'Nước', 7, 15000, 105000),
    (10, 2, N'Internet', 1, 100000, 100000),
    (11, 2, N'Rác và vệ sinh', 1, 50000, 50000),
    (12, 2, N'Gửi xe', 2, 70000, 140000),
    (13, 2, N'Vệ sinh khu chung', 1, 30000, 30000),
    (14, 3, N'Tiền phòng', 1, 2800000, 2800000),
    (15, 3, N'Điện', 117, 3500, 409500),
    (16, 3, N'Nước', 4, 15000, 60000),
    (17, 3, N'Internet', 1, 100000, 100000),
    (18, 3, N'Rác và vệ sinh', 1, 50000, 50000),
    (19, 3, N'Gửi xe', 1, 70000, 70000),
    (20, 3, N'Vệ sinh khu chung', 2, 30000, 60000),
    (21, 4, N'Tiền phòng', 1, 2800000, 2800000),
    (22, 4, N'Điện', 137, 3500, 479500),
    (23, 4, N'Nước', 7, 15000, 105000),
    (24, 4, N'Internet', 1, 100000, 100000),
    (25, 4, N'Rác và vệ sinh', 1, 50000, 50000),
    (26, 4, N'Vệ sinh khu chung', 1, 30000, 30000),
    (27, 5, N'Tiền phòng', 1, 3600000, 3600000),
    (28, 5, N'Điện', 178, 3500, 623000),
    (29, 5, N'Nước', 4, 15000, 60000),
    (30, 5, N'Internet', 1, 100000, 100000),
    (31, 5, N'Rác và vệ sinh', 1, 50000, 50000),
    (32, 5, N'Gửi xe', 1, 70000, 70000),
    (33, 5, N'Vệ sinh khu chung', 2, 30000, 60000),
    (34, 6, N'Tiền phòng', 1, 3600000, 3600000),
    (35, 6, N'Điện', 211, 3500, 738500),
    (36, 6, N'Nước', 7, 15000, 105000),
    (37, 6, N'Internet', 1, 100000, 100000),
    (38, 6, N'Rác và vệ sinh', 1, 50000, 50000),
    (39, 6, N'Vệ sinh khu chung', 2, 30000, 60000),
    (40, 6, N'Giảm trừ: Ưu đãi khách lâu năm', 1, -100000, -100000),
    (41, 7, N'Tiền phòng', 1, 4300000, 4300000),
    (42, 7, N'Điện', 167, 3500, 584500),
    (43, 7, N'Nước', 7, 15000, 105000),
    (44, 7, N'Internet', 1, 100000, 100000),
    (45, 7, N'Rác và vệ sinh', 1, 50000, 50000),
    (46, 7, N'Gửi xe', 1, 70000, 70000),
    (47, 7, N'Vệ sinh khu chung', 3, 30000, 90000),
    (48, 7, N'Phụ thu: Nuôi thú cưng', 1, 100000, 100000),
    (49, 8, N'Tiền phòng', 1, 2900000, 2900000),
    (50, 8, N'Điện', 131, 3500, 458500),
    (51, 8, N'Nước', 4, 15000, 60000),
    (52, 8, N'Internet', 1, 100000, 100000),
    (53, 8, N'Rác và vệ sinh', 1, 50000, 50000),
    (54, 8, N'Gửi xe', 1, 70000, 70000),
    (55, 8, N'Vệ sinh khu chung', 2, 30000, 60000),
    (56, 9, N'Tiền phòng', 1, 2900000, 2900000),
    (57, 9, N'Điện', 99, 3500, 346500),
    (58, 9, N'Nước', 7, 15000, 105000),
    (59, 9, N'Internet', 1, 100000, 100000),
    (60, 9, N'Rác và vệ sinh', 1, 50000, 50000),
    (61, 9, N'Gửi xe', 2, 70000, 140000),
    (62, 9, N'Vệ sinh khu chung', 1, 30000, 30000),
    (63, 10, N'Tiền phòng', 1, 2900000, 2900000),
    (64, 10, N'Điện', 118, 3500, 413000),
    (65, 10, N'Nước', 4, 15000, 60000),
    (66, 10, N'Internet', 1, 100000, 100000),
    (67, 10, N'Rác và vệ sinh', 1, 50000, 50000),
    (68, 10, N'Gửi xe', 2, 70000, 140000),
    (69, 10, N'Vệ sinh khu chung', 1, 30000, 30000),
    (70, 11, N'Tiền phòng', 1, 2900000, 2900000),
    (71, 11, N'Điện', 138, 3500, 483000),
    (72, 11, N'Nước', 7, 15000, 105000),
    (73, 11, N'Internet', 1, 100000, 100000),
    (74, 11, N'Rác và vệ sinh', 1, 50000, 50000),
    (75, 11, N'Gửi xe', 1, 70000, 70000),
    (76, 11, N'Vệ sinh khu chung', 3, 30000, 90000),
    (77, 12, N'Tiền phòng', 1, 3400000, 3400000),
    (78, 12, N'Điện', 180, 3500, 630000),
    (79, 12, N'Nước', 4, 15000, 60000),
    (80, 12, N'Internet', 1, 100000, 100000),
    (81, 12, N'Rác và vệ sinh', 1, 50000, 50000),
    (82, 12, N'Gửi xe', 1, 70000, 70000),
    (83, 12, N'Vệ sinh khu chung', 1, 30000, 30000),
    (84, 12, N'Giảm trừ: Ưu đãi khách lâu năm', 1, -100000, -100000),
    (85, 13, N'Tiền phòng', 1, 3700000, 3700000),
    (86, 13, N'Điện', 213, 3500, 745500),
    (87, 13, N'Nước', 7, 15000, 105000),
    (88, 13, N'Internet', 1, 100000, 100000),
    (89, 13, N'Rác và vệ sinh', 1, 50000, 50000),
    (90, 13, N'Gửi xe', 2, 70000, 140000),
    (91, 13, N'Vệ sinh khu chung', 1, 30000, 30000),
    (92, 14, N'Tiền phòng', 1, 4400000, 4400000),
    (93, 14, N'Điện', 169, 3500, 591500),
    (94, 14, N'Nước', 7, 15000, 105000),
    (95, 14, N'Internet', 1, 100000, 100000),
    (96, 14, N'Rác và vệ sinh', 1, 50000, 50000),
    (97, 14, N'Vệ sinh khu chung', 1, 30000, 30000),
    (98, 15, N'Tiền phòng', 1, 3000000, 3000000),
    (99, 15, N'Điện', 100, 3500, 350000),
    (100, 15, N'Nước', 7, 15000, 105000),
    (101, 15, N'Internet', 1, 100000, 100000),
    (102, 15, N'Rác và vệ sinh', 1, 50000, 50000),
    (103, 15, N'Gửi xe', 1, 70000, 70000),
    (104, 15, N'Vệ sinh khu chung', 1, 30000, 30000),
    (105, 16, N'Tiền phòng', 1, 3000000, 3000000),
    (106, 16, N'Điện', 120, 3500, 420000),
    (107, 16, N'Nước', 4, 15000, 60000),
    (108, 16, N'Internet', 1, 100000, 100000),
    (109, 16, N'Rác và vệ sinh', 1, 50000, 50000),
    (110, 16, N'Gửi xe', 1, 70000, 70000),
    (111, 16, N'Vệ sinh khu chung', 1, 30000, 30000),
    (112, 17, N'Tiền phòng', 1, 3000000, 3000000),
    (113, 17, N'Điện', 139, 3500, 486500),
    (114, 17, N'Nước', 7, 15000, 105000),
    (115, 17, N'Internet', 1, 100000, 100000),
    (116, 17, N'Rác và vệ sinh', 1, 50000, 50000),
    (117, 17, N'Gửi xe', 1, 70000, 70000),
    (118, 17, N'Vệ sinh khu chung', 1, 30000, 30000),
    (119, 18, N'Tiền phòng', 1, 3800000, 3800000),
    (120, 18, N'Điện', 182, 3500, 637000),
    (121, 18, N'Nước', 4, 15000, 60000),
    (122, 18, N'Internet', 1, 100000, 100000),
    (123, 18, N'Rác và vệ sinh', 1, 50000, 50000),
    (124, 18, N'Vệ sinh khu chung', 1, 30000, 30000),
    (125, 19, N'Tiền phòng', 1, 2026667, 2026667),
    (126, 19, N'Điện', 115, 3500, 402500),
    (127, 19, N'Nước', 4, 15000, 60000),
    (128, 19, N'Internet', 1, 100000, 100000),
    (129, 19, N'Rác và vệ sinh', 1, 50000, 50000),
    (130, 19, N'Gửi xe', 1, 70000, 70000),
    (131, 19, N'Vệ sinh khu chung', 1, 30000, 30000),
    (132, 20, N'Tiền phòng', 1, 2500000, 2500000),
    (133, 20, N'Điện', 120, 3500, 420000),
    (134, 20, N'Nước', 4, 15000, 60000),
    (135, 20, N'Internet', 1, 80000, 80000),
    (136, 20, N'Rác và vệ sinh', 1, 40000, 40000),
    (137, 20, N'Gửi xe', 1, 60000, 60000),
    (138, 21, N'Tiền phòng', 1, 2500000, 2500000),
    (139, 21, N'Điện', 91, 3500, 318500),
    (140, 21, N'Nước', 7, 15000, 105000),
    (141, 21, N'Internet', 1, 80000, 80000),
    (142, 21, N'Rác và vệ sinh', 1, 40000, 40000),
    (143, 21, N'Gửi xe', 1, 60000, 60000),
    (144, 22, N'Tiền phòng', 1, 2500000, 2500000),
    (145, 22, N'Điện', 109, 3500, 381500),
    (146, 22, N'Nước', 4, 15000, 60000),
    (147, 22, N'Internet', 1, 80000, 80000),
    (148, 22, N'Rác và vệ sinh', 1, 40000, 40000),
    (149, 22, N'Gửi xe', 2, 60000, 120000),
    (150, 22, N'Phụ thu: Máy giặt dùng chung', 1, 50000, 50000),
    (151, 23, N'Tiền phòng', 1, 2500000, 2500000),
    (152, 23, N'Điện', 126, 3500, 441000),
    (153, 23, N'Nước', 7, 15000, 105000),
    (154, 23, N'Internet', 1, 80000, 80000),
    (155, 23, N'Rác và vệ sinh', 1, 40000, 40000),
    (156, 23, N'Gửi xe', 1, 60000, 60000),
    (157, 24, N'Tiền phòng', 1, 3200000, 3200000),
    (158, 24, N'Điện', 151, 3500, 528500),
    (159, 24, N'Nước', 4, 15000, 60000),
    (160, 24, N'Internet', 1, 80000, 80000),
    (161, 24, N'Rác và vệ sinh', 1, 40000, 40000),
    (162, 24, N'Gửi xe', 1, 60000, 60000),
    (163, 25, N'Tiền phòng', 1, 2500000, 2500000),
    (164, 25, N'Điện', 86, 3500, 301000),
    (165, 25, N'Nước', 4, 15000, 60000),
    (166, 25, N'Internet', 1, 80000, 80000),
    (167, 25, N'Rác và vệ sinh', 1, 40000, 40000),
    (168, 26, N'Tiền phòng', 1, 2500000, 2500000),
    (169, 26, N'Điện', 103, 3500, 360500),
    (170, 26, N'Nước', 7, 15000, 105000),
    (171, 26, N'Internet', 1, 80000, 80000),
    (172, 26, N'Rác và vệ sinh', 1, 40000, 40000),
    (173, 26, N'Gửi xe', 2, 60000, 120000),
    (174, 27, N'Tiền phòng', 1, 3200000, 3200000),
    (175, 27, N'Điện', 198, 3500, 693000),
    (176, 27, N'Nước', 7, 15000, 105000),
    (177, 27, N'Internet', 1, 80000, 80000),
    (178, 27, N'Rác và vệ sinh', 1, 40000, 40000),
    (179, 27, N'Gửi xe', 1, 60000, 60000),
    (180, 28, N'Tiền phòng', 1, 2800000, 2800000),
    (181, 28, N'Điện', 97, 3500, 339500),
    (182, 28, N'Nước', 9, 15000, 135000),
    (183, 28, N'Internet', 1, 100000, 100000),
    (184, 28, N'Rác và vệ sinh', 1, 50000, 50000),
    (185, 28, N'Vệ sinh khu chung', 1, 30000, 30000),
    (186, 29, N'Tiền phòng', 1, 2800000, 2800000),
    (187, 29, N'Điện', 118, 3500, 413000),
    (188, 29, N'Nước', 6, 15000, 90000),
    (189, 29, N'Internet', 1, 100000, 100000),
    (190, 29, N'Rác và vệ sinh', 1, 50000, 50000),
    (191, 29, N'Gửi xe', 2, 70000, 140000),
    (192, 29, N'Vệ sinh khu chung', 1, 30000, 30000),
    (193, 30, N'Tiền phòng', 1, 2800000, 2800000),
    (194, 30, N'Điện', 138, 3500, 483000),
    (195, 30, N'Nước', 9, 15000, 135000),
    (196, 30, N'Internet', 1, 100000, 100000),
    (197, 30, N'Rác và vệ sinh', 1, 50000, 50000),
    (198, 30, N'Gửi xe', 1, 70000, 70000),
    (199, 30, N'Vệ sinh khu chung', 2, 30000, 60000),
    (200, 31, N'Tiền phòng', 1, 2800000, 2800000);
    INSERT INTO [fee_item_details] ([detail_id], [calculated_fee_id], [item_name], [quantity], [unit_price], [subtotal]) VALUES
    (201, 31, N'Điện', 104, 3500, 364000),
    (202, 31, N'Nước', 6, 15000, 90000),
    (203, 31, N'Internet', 1, 100000, 100000),
    (204, 31, N'Rác và vệ sinh', 1, 50000, 50000),
    (205, 31, N'Vệ sinh khu chung', 1, 30000, 30000),
    (206, 32, N'Tiền phòng', 1, 3600000, 3600000),
    (207, 32, N'Điện', 212, 3500, 742000),
    (208, 32, N'Nước', 9, 15000, 135000),
    (209, 32, N'Internet', 1, 100000, 100000),
    (210, 32, N'Rác và vệ sinh', 1, 50000, 50000),
    (211, 32, N'Gửi xe', 1, 70000, 70000),
    (212, 32, N'Vệ sinh khu chung', 2, 30000, 60000),
    (213, 33, N'Tiền phòng', 1, 3600000, 3600000),
    (214, 33, N'Điện', 247, 3500, 864500),
    (215, 33, N'Nước', 6, 15000, 90000),
    (216, 33, N'Internet', 1, 100000, 100000),
    (217, 33, N'Rác và vệ sinh', 1, 50000, 50000),
    (218, 33, N'Vệ sinh khu chung', 2, 30000, 60000),
    (219, 33, N'Giảm trừ: Ưu đãi khách lâu năm', 1, -100000, -100000),
    (220, 34, N'Tiền phòng', 1, 4300000, 4300000),
    (221, 34, N'Điện', 198, 3500, 693000),
    (222, 34, N'Nước', 6, 15000, 90000),
    (223, 34, N'Internet', 1, 100000, 100000),
    (224, 34, N'Rác và vệ sinh', 1, 50000, 50000),
    (225, 34, N'Gửi xe', 1, 70000, 70000),
    (226, 34, N'Vệ sinh khu chung', 2, 30000, 60000),
    (227, 34, N'Phụ thu: Nuôi thú cưng', 1, 100000, 100000),
    (228, 35, N'Tiền phòng', 1, 2900000, 2900000),
    (229, 35, N'Điện', 98, 3500, 343000),
    (230, 35, N'Nước', 9, 15000, 135000),
    (231, 35, N'Internet', 1, 100000, 100000),
    (232, 35, N'Rác và vệ sinh', 1, 50000, 50000),
    (233, 35, N'Gửi xe', 1, 70000, 70000),
    (234, 35, N'Vệ sinh khu chung', 2, 30000, 60000),
    (235, 36, N'Tiền phòng', 1, 2900000, 2900000),
    (236, 36, N'Điện', 119, 3500, 416500),
    (237, 36, N'Nước', 6, 15000, 90000),
    (238, 36, N'Internet', 1, 100000, 100000),
    (239, 36, N'Rác và vệ sinh', 1, 50000, 50000),
    (240, 36, N'Gửi xe', 2, 70000, 140000),
    (241, 36, N'Vệ sinh khu chung', 1, 30000, 30000),
    (242, 37, N'Tiền phòng', 1, 2900000, 2900000),
    (243, 37, N'Điện', 139, 3500, 486500),
    (244, 37, N'Nước', 9, 15000, 135000),
    (245, 37, N'Internet', 1, 100000, 100000),
    (246, 37, N'Rác và vệ sinh', 1, 50000, 50000),
    (247, 37, N'Gửi xe', 2, 70000, 140000),
    (248, 37, N'Vệ sinh khu chung', 1, 30000, 30000),
    (249, 38, N'Tiền phòng', 1, 2900000, 2900000),
    (250, 38, N'Điện', 106, 3500, 371000),
    (251, 38, N'Nước', 6, 15000, 90000),
    (252, 38, N'Internet', 1, 100000, 100000),
    (253, 38, N'Rác và vệ sinh', 1, 50000, 50000),
    (254, 38, N'Gửi xe', 1, 70000, 70000),
    (255, 38, N'Vệ sinh khu chung', 3, 30000, 90000),
    (256, 39, N'Tiền phòng', 1, 3400000, 3400000),
    (257, 39, N'Điện', 214, 3500, 749000),
    (258, 39, N'Nước', 9, 15000, 135000),
    (259, 39, N'Internet', 1, 100000, 100000),
    (260, 39, N'Rác và vệ sinh', 1, 50000, 50000),
    (261, 39, N'Gửi xe', 1, 70000, 70000),
    (262, 39, N'Vệ sinh khu chung', 1, 30000, 30000),
    (263, 39, N'Giảm trừ: Ưu đãi khách lâu năm', 1, -100000, -100000),
    (264, 40, N'Tiền phòng', 1, 3700000, 3700000),
    (265, 40, N'Điện', 249, 3500, 871500),
    (266, 40, N'Nước', 6, 15000, 90000),
    (267, 40, N'Internet', 1, 100000, 100000),
    (268, 40, N'Rác và vệ sinh', 1, 50000, 50000),
    (269, 40, N'Gửi xe', 2, 70000, 140000),
    (270, 40, N'Vệ sinh khu chung', 1, 30000, 30000),
    (271, 41, N'Tiền phòng', 1, 4400000, 4400000),
    (272, 41, N'Điện', 200, 3500, 700000),
    (273, 41, N'Nước', 6, 15000, 90000),
    (274, 41, N'Internet', 1, 100000, 100000),
    (275, 41, N'Rác và vệ sinh', 1, 50000, 50000),
    (276, 41, N'Vệ sinh khu chung', 1, 30000, 30000),
    (277, 42, N'Tiền phòng', 1, 3000000, 3000000),
    (278, 42, N'Điện', 100, 3500, 350000),
    (279, 42, N'Nước', 9, 15000, 135000),
    (280, 42, N'Internet', 1, 100000, 100000),
    (281, 42, N'Rác và vệ sinh', 1, 50000, 50000),
    (282, 42, N'Gửi xe', 2, 70000, 140000),
    (283, 42, N'Vệ sinh khu chung', 2, 30000, 60000),
    (284, 43, N'Tiền phòng', 1, 3000000, 3000000),
    (285, 43, N'Điện', 120, 3500, 420000),
    (286, 43, N'Nước', 6, 15000, 90000),
    (287, 43, N'Internet', 1, 100000, 100000),
    (288, 43, N'Rác và vệ sinh', 1, 50000, 50000),
    (289, 43, N'Gửi xe', 1, 70000, 70000),
    (290, 43, N'Vệ sinh khu chung', 1, 30000, 30000),
    (291, 44, N'Tiền phòng', 1, 3000000, 3000000),
    (292, 44, N'Điện', 140, 3500, 490000),
    (293, 44, N'Nước', 9, 15000, 135000),
    (294, 44, N'Internet', 1, 100000, 100000),
    (295, 44, N'Rác và vệ sinh', 1, 50000, 50000),
    (296, 44, N'Gửi xe', 1, 70000, 70000),
    (297, 44, N'Vệ sinh khu chung', 1, 30000, 30000),
    (298, 45, N'Tiền phòng', 1, 3000000, 3000000),
    (299, 45, N'Điện', 107, 3500, 374500),
    (300, 45, N'Nước', 6, 15000, 90000),
    (301, 45, N'Internet', 1, 100000, 100000),
    (302, 45, N'Rác và vệ sinh', 1, 50000, 50000),
    (303, 45, N'Gửi xe', 1, 70000, 70000),
    (304, 45, N'Vệ sinh khu chung', 1, 30000, 30000),
    (305, 46, N'Tiền phòng', 1, 3800000, 3800000),
    (306, 46, N'Điện', 216, 3500, 756000),
    (307, 46, N'Nước', 9, 15000, 135000),
    (308, 46, N'Internet', 1, 100000, 100000),
    (309, 46, N'Rác và vệ sinh', 1, 50000, 50000),
    (310, 46, N'Vệ sinh khu chung', 1, 30000, 30000),
    (311, 47, N'Tiền phòng', 1, 3800000, 3800000),
    (312, 47, N'Điện', 251, 3500, 878500),
    (313, 47, N'Nước', 6, 15000, 90000),
    (314, 47, N'Internet', 1, 100000, 100000),
    (315, 47, N'Rác và vệ sinh', 1, 50000, 50000),
    (316, 47, N'Gửi xe', 1, 70000, 70000),
    (317, 47, N'Vệ sinh khu chung', 1, 30000, 30000),
    (318, 48, N'Tiền phòng', 1, 2500000, 2500000),
    (319, 48, N'Điện', 91, 3500, 318500),
    (320, 48, N'Nước', 9, 15000, 135000),
    (321, 48, N'Internet', 1, 80000, 80000),
    (322, 48, N'Rác và vệ sinh', 1, 40000, 40000),
    (323, 48, N'Gửi xe', 1, 60000, 60000),
    (324, 49, N'Tiền phòng', 1, 1774194, 1774194),
    (325, 49, N'Điện', 77, 3500, 269500),
    (326, 49, N'Nước', 4, 15000, 60000),
    (327, 49, N'Internet', 1, 80000, 80000),
    (328, 49, N'Rác và vệ sinh', 1, 40000, 40000),
    (329, 50, N'Tiền phòng', 1, 2500000, 2500000),
    (330, 50, N'Điện', 127, 3500, 444500),
    (331, 50, N'Nước', 9, 15000, 135000),
    (332, 50, N'Internet', 1, 80000, 80000),
    (333, 50, N'Rác và vệ sinh', 1, 40000, 40000),
    (334, 50, N'Gửi xe', 2, 60000, 120000),
    (335, 50, N'Phụ thu: Máy giặt dùng chung', 1, 50000, 50000),
    (336, 51, N'Tiền phòng', 1, 2500000, 2500000),
    (337, 51, N'Điện', 97, 3500, 339500),
    (338, 51, N'Nước', 6, 15000, 90000),
    (339, 51, N'Internet', 1, 80000, 80000),
    (340, 51, N'Rác và vệ sinh', 1, 40000, 40000),
    (341, 51, N'Gửi xe', 1, 60000, 60000),
    (342, 52, N'Tiền phòng', 1, 3200000, 3200000),
    (343, 52, N'Điện', 180, 3500, 630000),
    (344, 52, N'Nước', 9, 15000, 135000),
    (345, 52, N'Internet', 1, 80000, 80000),
    (346, 52, N'Rác và vệ sinh', 1, 40000, 40000),
    (347, 52, N'Gửi xe', 1, 60000, 60000),
    (348, 53, N'Tiền phòng', 1, 2500000, 2500000),
    (349, 53, N'Điện', 104, 3500, 364000),
    (350, 53, N'Nước', 9, 15000, 135000),
    (351, 53, N'Internet', 1, 80000, 80000),
    (352, 53, N'Rác và vệ sinh', 1, 40000, 40000),
    (353, 54, N'Tiền phòng', 1, 2500000, 2500000),
    (354, 54, N'Điện', 122, 3500, 427000),
    (355, 54, N'Nước', 6, 15000, 90000),
    (356, 54, N'Internet', 1, 80000, 80000),
    (357, 54, N'Rác và vệ sinh', 1, 40000, 40000),
    (358, 54, N'Gửi xe', 2, 60000, 120000),
    (359, 55, N'Tiền phòng', 1, 3200000, 3200000),
    (360, 55, N'Điện', 153, 3500, 535500),
    (361, 55, N'Nước', 6, 15000, 90000),
    (362, 55, N'Internet', 1, 80000, 80000),
    (363, 55, N'Rác và vệ sinh', 1, 40000, 40000),
    (364, 55, N'Gửi xe', 1, 60000, 60000),
    (365, 56, N'Tiền phòng', 1, 2800000, 2800000),
    (366, 56, N'Điện', 113, 3500, 395500),
    (367, 56, N'Nước', 8, 15000, 120000),
    (368, 56, N'Internet', 1, 100000, 100000),
    (369, 56, N'Rác và vệ sinh', 1, 50000, 50000),
    (370, 56, N'Vệ sinh khu chung', 1, 30000, 30000),
    (371, 57, N'Tiền phòng', 1, 2800000, 2800000),
    (372, 57, N'Điện', 133, 3500, 465500),
    (373, 57, N'Nước', 5, 15000, 75000),
    (374, 57, N'Internet', 1, 100000, 100000),
    (375, 57, N'Rác và vệ sinh', 1, 50000, 50000),
    (376, 57, N'Gửi xe', 2, 70000, 140000),
    (377, 57, N'Vệ sinh khu chung', 1, 30000, 30000),
    (378, 58, N'Tiền phòng', 1, 2800000, 2800000),
    (379, 58, N'Điện', 100, 3500, 350000),
    (380, 58, N'Nước', 8, 15000, 120000),
    (381, 58, N'Internet', 1, 100000, 100000),
    (382, 58, N'Rác và vệ sinh', 1, 50000, 50000),
    (383, 58, N'Gửi xe', 1, 70000, 70000),
    (384, 58, N'Vệ sinh khu chung', 2, 30000, 60000),
    (385, 59, N'Tiền phòng', 1, 2800000, 2800000),
    (386, 59, N'Điện', 120, 3500, 420000),
    (387, 59, N'Nước', 5, 15000, 75000),
    (388, 59, N'Internet', 1, 100000, 100000),
    (389, 59, N'Rác và vệ sinh', 1, 50000, 50000),
    (390, 59, N'Vệ sinh khu chung', 1, 30000, 30000),
    (391, 60, N'Tiền phòng', 1, 3600000, 3600000),
    (392, 60, N'Điện', 239, 3500, 836500),
    (393, 60, N'Nước', 8, 15000, 120000),
    (394, 60, N'Internet', 1, 100000, 100000),
    (395, 60, N'Rác và vệ sinh', 1, 50000, 50000),
    (396, 60, N'Gửi xe', 1, 70000, 70000),
    (397, 60, N'Vệ sinh khu chung', 2, 30000, 60000),
    (398, 61, N'Tiền phòng', 1, 3600000, 3600000),
    (399, 61, N'Điện', 182, 3500, 637000),
    (400, 61, N'Nước', 5, 15000, 75000);
    INSERT INTO [fee_item_details] ([detail_id], [calculated_fee_id], [item_name], [quantity], [unit_price], [subtotal]) VALUES
    (401, 61, N'Internet', 1, 100000, 100000),
    (402, 61, N'Rác và vệ sinh', 1, 50000, 50000),
    (403, 61, N'Vệ sinh khu chung', 2, 30000, 60000),
    (404, 61, N'Giảm trừ: Ưu đãi khách lâu năm', 1, -100000, -100000),
    (405, 62, N'Tiền phòng', 1, 4300000, 4300000),
    (406, 62, N'Điện', 221, 3500, 773500),
    (407, 62, N'Nước', 5, 15000, 75000),
    (408, 62, N'Internet', 1, 100000, 100000),
    (409, 62, N'Rác và vệ sinh', 1, 50000, 50000),
    (410, 62, N'Gửi xe', 1, 70000, 70000),
    (411, 62, N'Vệ sinh khu chung', 2, 30000, 60000),
    (412, 62, N'Phụ thu: Nuôi thú cưng', 1, 100000, 100000),
    (413, 63, N'Tiền phòng', 1, 2900000, 2900000),
    (414, 63, N'Điện', 114, 3500, 399000),
    (415, 63, N'Nước', 8, 15000, 120000),
    (416, 63, N'Internet', 1, 100000, 100000),
    (417, 63, N'Rác và vệ sinh', 1, 50000, 50000),
    (418, 63, N'Gửi xe', 1, 70000, 70000),
    (419, 63, N'Vệ sinh khu chung', 2, 30000, 60000),
    (420, 64, N'Tiền phòng', 1, 1590323, 1590323),
    (421, 64, N'Điện', 74, 3500, 259000),
    (422, 64, N'Nước', 3, 15000, 45000),
    (423, 64, N'Internet', 1, 100000, 100000),
    (424, 64, N'Rác và vệ sinh', 1, 50000, 50000),
    (425, 64, N'Vệ sinh khu chung', 1, 30000, 30000),
    (426, 65, N'Tiền phòng', 1, 2900000, 2900000),
    (427, 65, N'Điện', 101, 3500, 353500),
    (428, 65, N'Nước', 8, 15000, 120000),
    (429, 65, N'Internet', 1, 100000, 100000),
    (430, 65, N'Rác và vệ sinh', 1, 50000, 50000),
    (431, 65, N'Gửi xe', 2, 70000, 140000),
    (432, 65, N'Vệ sinh khu chung', 1, 30000, 30000),
    (433, 66, N'Tiền phòng', 1, 2900000, 2900000),
    (434, 66, N'Điện', 121, 3500, 423500),
    (435, 66, N'Nước', 5, 15000, 75000),
    (436, 66, N'Internet', 1, 100000, 100000),
    (437, 66, N'Rác và vệ sinh', 1, 50000, 50000),
    (438, 66, N'Gửi xe', 1, 70000, 70000),
    (439, 66, N'Vệ sinh khu chung', 3, 30000, 90000),
    (440, 67, N'Tiền phòng', 1, 3400000, 3400000),
    (441, 67, N'Điện', 241, 3500, 843500),
    (442, 67, N'Nước', 8, 15000, 120000),
    (443, 67, N'Internet', 1, 100000, 100000),
    (444, 67, N'Rác và vệ sinh', 1, 50000, 50000),
    (445, 67, N'Gửi xe', 1, 70000, 70000),
    (446, 67, N'Vệ sinh khu chung', 1, 30000, 30000),
    (447, 67, N'Giảm trừ: Ưu đãi khách lâu năm', 1, -100000, -100000),
    (448, 68, N'Tiền phòng', 1, 3700000, 3700000),
    (449, 68, N'Điện', 184, 3500, 644000),
    (450, 68, N'Nước', 5, 15000, 75000),
    (451, 68, N'Internet', 1, 100000, 100000),
    (452, 68, N'Rác và vệ sinh', 1, 50000, 50000),
    (453, 68, N'Gửi xe', 2, 70000, 140000),
    (454, 68, N'Vệ sinh khu chung', 1, 30000, 30000),
    (455, 69, N'Tiền phòng', 1, 4400000, 4400000),
    (456, 69, N'Điện', 223, 3500, 780500),
    (457, 69, N'Nước', 5, 15000, 75000),
    (458, 69, N'Internet', 1, 100000, 100000),
    (459, 69, N'Rác và vệ sinh', 1, 50000, 50000),
    (460, 69, N'Vệ sinh khu chung', 1, 30000, 30000),
    (461, 70, N'Tiền phòng', 1, 3000000, 3000000),
    (462, 70, N'Điện', 115, 3500, 402500),
    (463, 70, N'Nước', 8, 15000, 120000),
    (464, 70, N'Internet', 1, 100000, 100000),
    (465, 70, N'Rác và vệ sinh', 1, 50000, 50000),
    (466, 70, N'Gửi xe', 2, 70000, 140000),
    (467, 70, N'Vệ sinh khu chung', 2, 30000, 60000),
    (468, 71, N'Tiền phòng', 1, 3000000, 3000000),
    (469, 71, N'Điện', 136, 3500, 476000),
    (470, 71, N'Nước', 5, 15000, 75000),
    (471, 71, N'Internet', 1, 100000, 100000),
    (472, 71, N'Rác và vệ sinh', 1, 50000, 50000),
    (473, 71, N'Gửi xe', 1, 70000, 70000),
    (474, 71, N'Vệ sinh khu chung', 1, 30000, 30000),
    (475, 72, N'Tiền phòng', 1, 3000000, 3000000),
    (476, 72, N'Điện', 102, 3500, 357000),
    (477, 72, N'Nước', 8, 15000, 120000),
    (478, 72, N'Internet', 1, 100000, 100000),
    (479, 72, N'Rác và vệ sinh', 1, 50000, 50000),
    (480, 72, N'Gửi xe', 1, 70000, 70000),
    (481, 72, N'Vệ sinh khu chung', 1, 30000, 30000),
    (482, 73, N'Tiền phòng', 1, 3000000, 3000000),
    (483, 73, N'Điện', 122, 3500, 427000),
    (484, 73, N'Nước', 5, 15000, 75000),
    (485, 73, N'Internet', 1, 100000, 100000),
    (486, 73, N'Rác và vệ sinh', 1, 50000, 50000),
    (487, 73, N'Gửi xe', 1, 70000, 70000),
    (488, 73, N'Vệ sinh khu chung', 1, 30000, 30000),
    (489, 74, N'Tiền phòng', 1, 3800000, 3800000),
    (490, 74, N'Điện', 243, 3500, 850500),
    (491, 74, N'Nước', 8, 15000, 120000),
    (492, 74, N'Internet', 1, 100000, 100000),
    (493, 74, N'Rác và vệ sinh', 1, 50000, 50000),
    (494, 74, N'Vệ sinh khu chung', 1, 30000, 30000),
    (495, 75, N'Tiền phòng', 1, 3800000, 3800000),
    (496, 75, N'Điện', 186, 3500, 651000),
    (497, 75, N'Nước', 5, 15000, 75000),
    (498, 75, N'Internet', 1, 100000, 100000),
    (499, 75, N'Rác và vệ sinh', 1, 50000, 50000),
    (500, 75, N'Gửi xe', 1, 70000, 70000),
    (501, 75, N'Vệ sinh khu chung', 1, 30000, 30000),
    (502, 76, N'Tiền phòng', 1, 2500000, 2500000),
    (503, 76, N'Điện', 105, 3500, 367500),
    (504, 76, N'Nước', 8, 15000, 120000),
    (505, 76, N'Internet', 1, 80000, 80000),
    (506, 76, N'Rác và vệ sinh', 1, 40000, 40000),
    (507, 76, N'Gửi xe', 1, 60000, 60000),
    (508, 77, N'Tiền phòng', 1, 2500000, 2500000),
    (509, 77, N'Điện', 123, 3500, 430500),
    (510, 77, N'Nước', 5, 15000, 75000),
    (511, 77, N'Internet', 1, 80000, 80000),
    (512, 77, N'Rác và vệ sinh', 1, 40000, 40000),
    (513, 78, N'Tiền phòng', 1, 2500000, 2500000),
    (514, 78, N'Điện', 93, 3500, 325500),
    (515, 78, N'Nước', 8, 15000, 120000),
    (516, 78, N'Internet', 1, 80000, 80000),
    (517, 78, N'Rác và vệ sinh', 1, 40000, 40000),
    (518, 78, N'Gửi xe', 2, 60000, 120000),
    (519, 78, N'Phụ thu: Máy giặt dùng chung', 1, 50000, 50000),
    (520, 79, N'Tiền phòng', 1, 2500000, 2500000),
    (521, 79, N'Điện', 111, 3500, 388500),
    (522, 79, N'Nước', 5, 15000, 75000),
    (523, 79, N'Internet', 1, 80000, 80000),
    (524, 79, N'Rác và vệ sinh', 1, 40000, 40000),
    (525, 79, N'Gửi xe', 1, 60000, 60000),
    (526, 80, N'Tiền phòng', 1, 3200000, 3200000),
    (527, 80, N'Điện', 202, 3500, 707000),
    (528, 80, N'Nước', 8, 15000, 120000),
    (529, 80, N'Internet', 1, 80000, 80000),
    (530, 80, N'Rác và vệ sinh', 1, 40000, 40000),
    (531, 80, N'Gửi xe', 1, 60000, 60000),
    (532, 81, N'Tiền phòng', 1, 2500000, 2500000),
    (533, 81, N'Điện', 118, 3500, 413000),
    (534, 81, N'Nước', 8, 15000, 120000),
    (535, 81, N'Internet', 1, 80000, 80000),
    (536, 81, N'Rác và vệ sinh', 1, 40000, 40000),
    (537, 81, N'Thiết bị: Tủ lạnh thêm', 1, 60000, 60000),
    (538, 82, N'Tiền phòng', 1, 2500000, 2500000),
    (539, 82, N'Điện', 87, 3500, 304500),
    (540, 82, N'Nước', 5, 15000, 75000),
    (541, 82, N'Internet', 1, 80000, 80000),
    (542, 82, N'Rác và vệ sinh', 1, 40000, 40000),
    (543, 82, N'Gửi xe', 2, 60000, 120000),
    (544, 83, N'Tiền phòng', 1, 2500000, 2500000),
    (545, 83, N'Điện', 124, 3500, 434000),
    (546, 83, N'Nước', 5, 15000, 75000),
    (547, 83, N'Internet', 1, 80000, 80000),
    (548, 83, N'Rác và vệ sinh', 1, 40000, 40000),
    (549, 83, N'Gửi xe', 1, 60000, 60000),
    (550, 84, N'Tiền phòng', 1, 2800000, 2800000),
    (551, 84, N'Điện', 112, 3500, 392000),
    (552, 84, N'Nước', 7, 15000, 105000),
    (553, 84, N'Internet', 1, 100000, 100000),
    (554, 84, N'Rác và vệ sinh', 1, 50000, 50000),
    (555, 84, N'Vệ sinh khu chung', 1, 30000, 30000),
    (556, 85, N'Tiền phòng', 1, 2800000, 2800000),
    (557, 85, N'Điện', 130, 3500, 455000),
    (558, 85, N'Nước', 4, 15000, 60000),
    (559, 85, N'Internet', 1, 100000, 100000),
    (560, 85, N'Rác và vệ sinh', 1, 50000, 50000),
    (561, 85, N'Gửi xe', 2, 70000, 140000),
    (562, 85, N'Vệ sinh khu chung', 1, 30000, 30000),
    (563, 86, N'Tiền phòng', 1, 2800000, 2800000),
    (564, 86, N'Điện', 101, 3500, 353500),
    (565, 86, N'Nước', 7, 15000, 105000),
    (566, 86, N'Internet', 1, 100000, 100000),
    (567, 86, N'Rác và vệ sinh', 1, 50000, 50000),
    (568, 86, N'Gửi xe', 1, 70000, 70000),
    (569, 86, N'Vệ sinh khu chung', 2, 30000, 60000),
    (570, 86, N'Thiết bị: Máy giặt', 1, 80000, 80000),
    (571, 87, N'Tiền phòng', 1, 2800000, 2800000),
    (572, 87, N'Điện', 119, 3500, 416500),
    (573, 87, N'Nước', 4, 15000, 60000),
    (574, 87, N'Internet', 1, 100000, 100000),
    (575, 87, N'Rác và vệ sinh', 1, 50000, 50000),
    (576, 87, N'Vệ sinh khu chung', 1, 30000, 30000),
    (577, 88, N'Tiền phòng', 1, 3600000, 3600000),
    (578, 88, N'Điện', 152, 3500, 532000),
    (579, 88, N'Nước', 7, 15000, 105000),
    (580, 88, N'Internet', 1, 100000, 100000),
    (581, 88, N'Rác và vệ sinh', 1, 50000, 50000),
    (582, 88, N'Gửi xe', 1, 70000, 70000),
    (583, 88, N'Vệ sinh khu chung', 2, 30000, 60000),
    (584, 89, N'Tiền phòng', 1, 3600000, 3600000),
    (585, 89, N'Điện', 182, 3500, 637000),
    (586, 89, N'Nước', 4, 15000, 60000),
    (587, 89, N'Internet', 1, 100000, 100000),
    (588, 89, N'Rác và vệ sinh', 1, 50000, 50000),
    (589, 89, N'Vệ sinh khu chung', 2, 30000, 60000),
    (590, 89, N'Giảm trừ: Ưu đãi khách lâu năm', 1, -100000, -100000),
    (591, 90, N'Tiền phòng', 1, 4300000, 4300000),
    (592, 90, N'Điện', 143, 3500, 500500),
    (593, 90, N'Nước', 4, 15000, 60000),
    (594, 90, N'Internet', 1, 100000, 100000),
    (595, 90, N'Rác và vệ sinh', 1, 50000, 50000),
    (596, 90, N'Gửi xe', 1, 70000, 70000),
    (597, 90, N'Vệ sinh khu chung', 2, 30000, 60000),
    (598, 90, N'Phụ thu: Nuôi thú cưng', 1, 100000, 100000),
    (599, 91, N'Tiền phòng', 1, 2900000, 2900000),
    (600, 91, N'Điện', 113, 3500, 395500);
    INSERT INTO [fee_item_details] ([detail_id], [calculated_fee_id], [item_name], [quantity], [unit_price], [subtotal]) VALUES
    (601, 91, N'Nước', 7, 15000, 105000),
    (602, 91, N'Internet', 1, 100000, 100000),
    (603, 91, N'Rác và vệ sinh', 1, 50000, 50000),
    (604, 91, N'Gửi xe', 1, 70000, 70000),
    (605, 91, N'Vệ sinh khu chung', 2, 30000, 60000),
    (606, 92, N'Tiền phòng', 1, 2900000, 2900000),
    (607, 92, N'Điện', 84, 3500, 294000),
    (608, 92, N'Nước', 4, 15000, 60000),
    (609, 92, N'Internet', 1, 100000, 100000),
    (610, 92, N'Rác và vệ sinh', 1, 50000, 50000),
    (611, 92, N'Vệ sinh khu chung', 1, 30000, 30000),
    (612, 93, N'Tiền phòng', 1, 2900000, 2900000),
    (613, 93, N'Điện', 102, 3500, 357000),
    (614, 93, N'Nước', 7, 15000, 105000),
    (615, 93, N'Internet', 1, 100000, 100000),
    (616, 93, N'Rác và vệ sinh', 1, 50000, 50000),
    (617, 93, N'Gửi xe', 2, 70000, 140000),
    (618, 93, N'Vệ sinh khu chung', 1, 30000, 30000),
    (619, 94, N'Tiền phòng', 1, 2900000, 2900000),
    (620, 94, N'Điện', 410, 3500, 1435000),
    (621, 94, N'Nước', 4, 15000, 60000),
    (622, 94, N'Internet', 1, 100000, 100000),
    (623, 94, N'Rác và vệ sinh', 1, 50000, 50000),
    (624, 94, N'Gửi xe', 1, 70000, 70000),
    (625, 94, N'Vệ sinh khu chung', 3, 30000, 90000),
    (626, 95, N'Tiền phòng', 1, 3400000, 3400000),
    (627, 95, N'Điện', 154, 3500, 539000),
    (628, 95, N'Nước', 7, 15000, 105000),
    (629, 95, N'Internet', 1, 100000, 100000),
    (630, 95, N'Rác và vệ sinh', 1, 50000, 50000),
    (631, 95, N'Gửi xe', 1, 70000, 70000),
    (632, 95, N'Vệ sinh khu chung', 1, 30000, 30000),
    (633, 95, N'Giảm trừ: Ưu đãi khách lâu năm', 1, -100000, -100000),
    (634, 96, N'Tiền phòng', 1, 3700000, 3700000),
    (635, 96, N'Điện', 184, 3500, 644000),
    (636, 96, N'Nước', 4, 15000, 60000),
    (637, 96, N'Internet', 1, 100000, 100000),
    (638, 96, N'Rác và vệ sinh', 1, 50000, 50000),
    (639, 96, N'Gửi xe', 2, 70000, 140000),
    (640, 96, N'Vệ sinh khu chung', 1, 30000, 30000),
    (641, 97, N'Tiền phòng', 1, 4400000, 4400000),
    (642, 97, N'Điện', 145, 3500, 507500),
    (643, 97, N'Nước', 4, 15000, 60000),
    (644, 97, N'Internet', 1, 100000, 100000),
    (645, 97, N'Rác và vệ sinh', 1, 50000, 50000),
    (646, 97, N'Vệ sinh khu chung', 1, 30000, 30000),
    (647, 98, N'Tiền phòng', 1, 3000000, 3000000),
    (648, 98, N'Điện', 114, 3500, 399000),
    (649, 98, N'Nước', 7, 15000, 105000),
    (650, 98, N'Internet', 1, 100000, 100000),
    (651, 98, N'Rác và vệ sinh', 1, 50000, 50000),
    (652, 98, N'Gửi xe', 2, 70000, 140000),
    (653, 98, N'Vệ sinh khu chung', 2, 30000, 60000),
    (654, 99, N'Tiền phòng', 1, 3000000, 3000000),
    (655, 99, N'Điện', 85, 3500, 297500),
    (656, 99, N'Nước', 4, 15000, 60000),
    (657, 99, N'Internet', 1, 100000, 100000),
    (658, 99, N'Rác và vệ sinh', 1, 50000, 50000),
    (659, 99, N'Gửi xe', 1, 70000, 70000),
    (660, 99, N'Vệ sinh khu chung', 1, 30000, 30000),
    (661, 100, N'Tiền phòng', 1, 3000000, 3000000),
    (662, 100, N'Điện', 103, 3500, 360500),
    (663, 100, N'Nước', 7, 15000, 105000),
    (664, 100, N'Internet', 1, 100000, 100000),
    (665, 100, N'Rác và vệ sinh', 1, 50000, 50000),
    (666, 100, N'Gửi xe', 1, 70000, 70000),
    (667, 100, N'Vệ sinh khu chung', 1, 30000, 30000),
    (668, 101, N'Tiền phòng', 1, 3000000, 3000000),
    (669, 101, N'Điện', 121, 3500, 423500),
    (670, 101, N'Nước', 4, 15000, 60000),
    (671, 101, N'Internet', 1, 100000, 100000),
    (672, 101, N'Rác và vệ sinh', 1, 50000, 50000),
    (673, 101, N'Gửi xe', 1, 70000, 70000),
    (674, 101, N'Vệ sinh khu chung', 1, 30000, 30000),
    (675, 102, N'Tiền phòng', 1, 3800000, 3800000),
    (676, 102, N'Điện', 155, 3500, 542500),
    (677, 102, N'Nước', 7, 15000, 105000),
    (678, 102, N'Internet', 1, 100000, 100000),
    (679, 102, N'Rác và vệ sinh', 1, 50000, 50000),
    (680, 102, N'Vệ sinh khu chung', 1, 30000, 30000),
    (681, 103, N'Tiền phòng', 1, 3800000, 3800000),
    (682, 103, N'Điện', 186, 3500, 651000),
    (683, 103, N'Nước', 4, 15000, 60000),
    (684, 103, N'Internet', 1, 100000, 100000),
    (685, 103, N'Rác và vệ sinh', 1, 50000, 50000),
    (686, 103, N'Gửi xe', 1, 70000, 70000),
    (687, 103, N'Vệ sinh khu chung', 1, 30000, 30000),
    (688, 104, N'Tiền phòng', 1, 4500000, 4500000),
    (689, 104, N'Điện', 191, 3500, 668500),
    (690, 104, N'Nước', 7, 15000, 105000),
    (691, 104, N'Internet', 1, 100000, 100000),
    (692, 104, N'Rác và vệ sinh', 1, 50000, 50000),
    (693, 104, N'Gửi xe', 1, 70000, 70000),
    (694, 104, N'Vệ sinh khu chung', 2, 30000, 60000),
    (695, 105, N'Tiền phòng', 1, 2500000, 2500000),
    (696, 105, N'Điện', 104, 3500, 364000),
    (697, 105, N'Nước', 7, 15000, 105000),
    (698, 105, N'Internet', 1, 80000, 80000),
    (699, 105, N'Rác và vệ sinh', 1, 40000, 40000),
    (700, 105, N'Gửi xe', 1, 60000, 60000),
    (701, 106, N'Tiền phòng', 1, 2500000, 2500000),
    (702, 106, N'Điện', 77, 3500, 269500),
    (703, 106, N'Nước', 4, 15000, 60000),
    (704, 106, N'Internet', 1, 80000, 80000),
    (705, 106, N'Rác và vệ sinh', 1, 40000, 40000),
    (706, 107, N'Tiền phòng', 1, 2500000, 2500000),
    (707, 107, N'Điện', 94, 3500, 329000),
    (708, 107, N'Nước', 7, 15000, 105000),
    (709, 107, N'Internet', 1, 80000, 80000),
    (710, 107, N'Rác và vệ sinh', 1, 40000, 40000),
    (711, 107, N'Gửi xe', 2, 60000, 120000),
    (712, 107, N'Phụ thu: Máy giặt dùng chung', 1, 50000, 50000),
    (713, 108, N'Tiền phòng', 1, 3200000, 3200000),
    (714, 108, N'Điện', 129, 3500, 451500),
    (715, 108, N'Nước', 7, 15000, 105000),
    (716, 108, N'Internet', 1, 80000, 80000),
    (717, 108, N'Rác và vệ sinh', 1, 40000, 40000),
    (718, 108, N'Gửi xe', 1, 60000, 60000),
    (719, 109, N'Tiền phòng', 1, 1706667, 1706667),
    (720, 109, N'Điện', 82, 3500, 287000),
    (721, 109, N'Nước', 2, 15000, 30000),
    (722, 109, N'Internet', 1, 80000, 80000),
    (723, 109, N'Rác và vệ sinh', 1, 40000, 40000),
    (724, 109, N'Gửi xe', 1, 60000, 60000),
    (725, 110, N'Tiền phòng', 1, 2500000, 2500000),
    (726, 110, N'Điện', 115, 3500, 402500),
    (727, 110, N'Nước', 7, 15000, 105000),
    (728, 110, N'Internet', 1, 80000, 80000),
    (729, 110, N'Rác và vệ sinh', 1, 40000, 40000),
    (730, 110, N'Thiết bị: Tủ lạnh thêm', 1, 60000, 60000),
    (731, 111, N'Tiền phòng', 1, 2500000, 2500000),
    (732, 111, N'Điện', 89, 3500, 311500),
    (733, 111, N'Nước', 4, 15000, 60000),
    (734, 111, N'Internet', 1, 80000, 80000),
    (735, 111, N'Rác và vệ sinh', 1, 40000, 40000),
    (736, 111, N'Gửi xe', 2, 60000, 120000),
    (737, 112, N'Tiền phòng', 1, 2500000, 2500000),
    (738, 112, N'Điện', 78, 3500, 273000),
    (739, 112, N'Nước', 4, 15000, 60000),
    (740, 112, N'Internet', 1, 80000, 80000),
    (741, 112, N'Rác và vệ sinh', 1, 40000, 40000),
    (742, 112, N'Gửi xe', 1, 60000, 60000),
    (743, 113, N'Tiền phòng', 1, 2800000, 2800000),
    (744, 113, N'Điện', 114, 3800, 433200),
    (745, 113, N'Nước', 6, 16000, 96000),
    (746, 113, N'Internet', 1, 100000, 100000),
    (747, 113, N'Rác và vệ sinh', 1, 50000, 50000),
    (748, 113, N'Vệ sinh khu chung', 1, 30000, 30000),
    (749, 114, N'Tiền phòng', 1, 2800000, 2800000),
    (750, 114, N'Điện', 87, 3800, 330600),
    (751, 114, N'Nước', 9, 16000, 144000),
    (752, 114, N'Internet', 1, 100000, 100000),
    (753, 114, N'Rác và vệ sinh', 1, 50000, 50000),
    (754, 114, N'Gửi xe', 2, 70000, 140000),
    (755, 114, N'Vệ sinh khu chung', 1, 30000, 30000),
    (756, 115, N'Tiền phòng', 1, 2800000, 2800000),
    (757, 115, N'Điện', 104, 3800, 395200),
    (758, 115, N'Nước', 6, 16000, 96000),
    (759, 115, N'Internet', 1, 100000, 100000),
    (760, 115, N'Rác và vệ sinh', 1, 50000, 50000),
    (761, 115, N'Gửi xe', 1, 70000, 70000),
    (762, 115, N'Vệ sinh khu chung', 2, 30000, 60000),
    (763, 115, N'Thiết bị: Máy giặt', 1, 80000, 80000),
    (764, 116, N'Tiền phòng', 1, 2800000, 2800000),
    (765, 116, N'Điện', 77, 3800, 292600),
    (766, 116, N'Nước', 9, 16000, 144000),
    (767, 116, N'Internet', 1, 100000, 100000),
    (768, 116, N'Rác và vệ sinh', 1, 50000, 50000),
    (769, 116, N'Vệ sinh khu chung', 1, 30000, 30000),
    (770, 117, N'Tiền phòng', 1, 3600000, 3600000),
    (771, 117, N'Điện', 158, 3800, 600400),
    (772, 117, N'Nước', 6, 16000, 96000),
    (773, 117, N'Internet', 1, 100000, 100000),
    (774, 117, N'Rác và vệ sinh', 1, 50000, 50000),
    (775, 117, N'Gửi xe', 1, 70000, 70000),
    (776, 117, N'Vệ sinh khu chung', 2, 30000, 60000),
    (777, 118, N'Tiền phòng', 1, 3600000, 3600000),
    (778, 118, N'Điện', 186, 3800, 706800),
    (779, 118, N'Nước', 9, 16000, 144000),
    (780, 118, N'Internet', 1, 100000, 100000),
    (781, 118, N'Rác và vệ sinh', 1, 50000, 50000),
    (782, 118, N'Vệ sinh khu chung', 2, 30000, 60000),
    (783, 118, N'Giảm trừ: Ưu đãi khách lâu năm', 1, -100000, -100000),
    (784, 119, N'Tiền phòng', 1, 4300000, 4300000),
    (785, 119, N'Điện', 148, 3800, 562400),
    (786, 119, N'Nước', 9, 16000, 144000),
    (787, 119, N'Internet', 1, 100000, 100000),
    (788, 119, N'Rác và vệ sinh', 1, 50000, 50000),
    (789, 119, N'Gửi xe', 1, 70000, 70000),
    (790, 119, N'Vệ sinh khu chung', 2, 30000, 60000),
    (791, 119, N'Phụ thu: Nuôi thú cưng', 1, 100000, 100000),
    (792, 120, N'Tiền phòng', 1, 2900000, 2900000),
    (793, 120, N'Điện', 115, 3800, 437000),
    (794, 120, N'Nước', 6, 16000, 96000),
    (795, 120, N'Internet', 1, 100000, 100000),
    (796, 120, N'Rác và vệ sinh', 1, 50000, 50000),
    (797, 120, N'Gửi xe', 1, 70000, 70000),
    (798, 120, N'Vệ sinh khu chung', 2, 30000, 60000),
    (799, 121, N'Tiền phòng', 1, 2900000, 2900000),
    (800, 121, N'Điện', 88, 3800, 334400);
    INSERT INTO [fee_item_details] ([detail_id], [calculated_fee_id], [item_name], [quantity], [unit_price], [subtotal]) VALUES
    (801, 121, N'Nước', 9, 16000, 144000),
    (802, 121, N'Internet', 1, 100000, 100000),
    (803, 121, N'Rác và vệ sinh', 1, 50000, 50000),
    (804, 121, N'Vệ sinh khu chung', 1, 30000, 30000),
    (805, 122, N'Tiền phòng', 1, 2900000, 2900000),
    (806, 122, N'Điện', 105, 3800, 399000),
    (807, 122, N'Nước', 6, 16000, 96000),
    (808, 122, N'Internet', 1, 100000, 100000),
    (809, 122, N'Rác và vệ sinh', 1, 50000, 50000),
    (810, 122, N'Gửi xe', 2, 70000, 140000),
    (811, 122, N'Vệ sinh khu chung', 1, 30000, 30000),
    (812, 123, N'Tiền phòng', 1, 2900000, 2900000),
    (813, 123, N'Điện', 78, 3800, 296400),
    (814, 123, N'Nước', 9, 16000, 144000),
    (815, 123, N'Internet', 1, 100000, 100000),
    (816, 123, N'Rác và vệ sinh', 1, 50000, 50000),
    (817, 123, N'Gửi xe', 1, 70000, 70000),
    (818, 123, N'Vệ sinh khu chung', 3, 30000, 90000),
    (819, 123, N'Thiết bị: Máy lạnh thêm', 1, 150000, 150000),
    (820, 124, N'Tiền phòng', 1, 3400000, 3400000),
    (821, 124, N'Điện', 160, 3800, 608000),
    (822, 124, N'Nước', 6, 16000, 96000),
    (823, 124, N'Internet', 1, 100000, 100000),
    (824, 124, N'Rác và vệ sinh', 1, 50000, 50000),
    (825, 124, N'Gửi xe', 1, 70000, 70000),
    (826, 124, N'Vệ sinh khu chung', 1, 30000, 30000),
    (827, 124, N'Giảm trừ: Ưu đãi khách lâu năm', 1, -100000, -100000),
    (828, 125, N'Tiền phòng', 1, 4400000, 4400000),
    (829, 125, N'Điện', 150, 3800, 570000),
    (830, 125, N'Nước', 9, 16000, 144000),
    (831, 125, N'Internet', 1, 100000, 100000),
    (832, 125, N'Rác và vệ sinh', 1, 50000, 50000),
    (833, 125, N'Vệ sinh khu chung', 1, 30000, 30000),
    (834, 126, N'Tiền phòng', 1, 3000000, 3000000),
    (835, 126, N'Điện', 116, 3800, 440800),
    (836, 126, N'Nước', 6, 16000, 96000),
    (837, 126, N'Internet', 1, 100000, 100000),
    (838, 126, N'Rác và vệ sinh', 1, 50000, 50000),
    (839, 126, N'Gửi xe', 2, 70000, 140000),
    (840, 126, N'Vệ sinh khu chung', 2, 30000, 60000),
    (841, 127, N'Tiền phòng', 1, 2612903, 2612903),
    (842, 127, N'Điện', 78, 3800, 296400),
    (843, 127, N'Nước', 8, 16000, 128000),
    (844, 127, N'Internet', 1, 100000, 100000),
    (845, 127, N'Rác và vệ sinh', 1, 50000, 50000),
    (846, 127, N'Gửi xe', 1, 70000, 70000),
    (847, 127, N'Vệ sinh khu chung', 1, 30000, 30000),
    (848, 128, N'Tiền phòng', 1, 3000000, 3000000),
    (849, 128, N'Điện', 105, 3800, 399000),
    (850, 128, N'Nước', 6, 16000, 96000),
    (851, 128, N'Internet', 1, 100000, 100000),
    (852, 128, N'Rác và vệ sinh', 1, 50000, 50000),
    (853, 128, N'Gửi xe', 1, 70000, 70000),
    (854, 128, N'Vệ sinh khu chung', 1, 30000, 30000),
    (855, 129, N'Tiền phòng', 1, 3000000, 3000000),
    (856, 129, N'Điện', 79, 3800, 300200),
    (857, 129, N'Nước', 9, 16000, 144000),
    (858, 129, N'Internet', 1, 100000, 100000),
    (859, 129, N'Rác và vệ sinh', 1, 50000, 50000),
    (860, 129, N'Gửi xe', 1, 70000, 70000),
    (861, 129, N'Vệ sinh khu chung', 1, 30000, 30000),
    (862, 129, N'Phạt trễ hạn', 27, 20000, 540000),
    (863, 130, N'Tiền phòng', 1, 3800000, 3800000),
    (864, 130, N'Điện', 162, 3800, 615600),
    (865, 130, N'Nước', 6, 16000, 96000),
    (866, 130, N'Internet', 1, 100000, 100000),
    (867, 130, N'Rác và vệ sinh', 1, 50000, 50000),
    (868, 130, N'Vệ sinh khu chung', 1, 30000, 30000),
    (869, 131, N'Tiền phòng', 1, 3800000, 3800000),
    (870, 131, N'Điện', 360, 3800, 1368000),
    (871, 131, N'Nước', 9, 16000, 144000),
    (872, 131, N'Internet', 1, 100000, 100000),
    (873, 131, N'Rác và vệ sinh', 1, 50000, 50000),
    (874, 131, N'Gửi xe', 1, 70000, 70000),
    (875, 131, N'Vệ sinh khu chung', 2, 30000, 60000),
    (876, 132, N'Tiền phòng', 1, 4500000, 4500000),
    (877, 132, N'Điện', 127, 3800, 482600),
    (878, 132, N'Nước', 6, 16000, 96000),
    (879, 132, N'Internet', 1, 100000, 100000),
    (880, 132, N'Rác và vệ sinh', 1, 50000, 50000),
    (881, 132, N'Gửi xe', 1, 70000, 70000),
    (882, 132, N'Vệ sinh khu chung', 2, 30000, 60000),
    (883, 133, N'Tiền phòng', 1, 2500000, 2500000),
    (884, 133, N'Điện', 105, 3800, 399000),
    (885, 133, N'Nước', 31, 16000, 496000),
    (886, 133, N'Internet', 1, 90000, 90000),
    (887, 133, N'Rác và vệ sinh', 1, 40000, 40000),
    (888, 133, N'Gửi xe', 1, 60000, 60000),
    (889, 134, N'Tiền phòng', 1, 2500000, 2500000),
    (890, 134, N'Điện', 81, 3800, 307800),
    (891, 134, N'Nước', 9, 16000, 144000),
    (892, 134, N'Internet', 1, 90000, 90000),
    (893, 134, N'Rác và vệ sinh', 1, 40000, 40000),
    (894, 135, N'Tiền phòng', 1, 2500000, 2500000),
    (895, 135, N'Điện', 96, 3800, 364800),
    (896, 135, N'Nước', 6, 16000, 96000),
    (897, 135, N'Internet', 1, 90000, 90000),
    (898, 135, N'Rác và vệ sinh', 1, 40000, 40000),
    (899, 135, N'Gửi xe', 2, 60000, 120000),
    (900, 135, N'Phụ thu: Máy giặt dùng chung', 1, 50000, 50000),
    (901, 136, N'Tiền phòng', 1, 3200000, 3200000),
    (902, 136, N'Điện', 134, 3800, 509200),
    (903, 136, N'Nước', 6, 16000, 96000),
    (904, 136, N'Internet', 1, 90000, 90000),
    (905, 136, N'Rác và vệ sinh', 1, 40000, 40000),
    (906, 136, N'Gửi xe', 1, 60000, 60000),
    (907, 137, N'Tiền phòng', 1, 3200000, 3200000),
    (908, 137, N'Điện', 157, 3800, 596600),
    (909, 137, N'Nước', 9, 16000, 144000),
    (910, 137, N'Internet', 1, 90000, 90000),
    (911, 137, N'Rác và vệ sinh', 1, 40000, 40000),
    (912, 137, N'Gửi xe', 1, 60000, 60000),
    (913, 138, N'Tiền phòng', 1, 2500000, 2500000),
    (914, 138, N'Điện', 77, 3800, 292600),
    (915, 138, N'Nước', 6, 16000, 96000),
    (916, 138, N'Internet', 1, 90000, 90000),
    (917, 138, N'Rác và vệ sinh', 1, 40000, 40000),
    (918, 138, N'Thiết bị: Tủ lạnh thêm', 1, 60000, 60000),
    (919, 139, N'Tiền phòng', 1, 2500000, 2500000),
    (920, 139, N'Điện', 91, 3800, 345800),
    (921, 139, N'Nước', 9, 16000, 144000),
    (922, 139, N'Internet', 1, 90000, 90000),
    (923, 139, N'Rác và vệ sinh', 1, 40000, 40000),
    (924, 139, N'Gửi xe', 2, 60000, 120000),
    (925, 140, N'Tiền phòng', 1, 2500000, 2500000),
    (926, 140, N'Điện', 82, 3800, 311600),
    (927, 140, N'Nước', 9, 16000, 144000),
    (928, 140, N'Internet', 1, 90000, 90000),
    (929, 140, N'Rác và vệ sinh', 1, 40000, 40000),
    (930, 140, N'Gửi xe', 1, 60000, 60000),
    (931, 141, N'Tiền phòng', 1, 3200000, 3200000),
    (932, 141, N'Điện', 150, 3800, 570000),
    (933, 141, N'Nước', 6, 16000, 96000),
    (934, 141, N'Internet', 1, 90000, 90000),
    (935, 141, N'Rác và vệ sinh', 1, 40000, 40000),
    (936, 141, N'Gửi xe', 1, 60000, 60000),
    (937, 142, N'Tiền phòng', 1, 2250000, 2250000),
    (938, 142, N'Điện', 66, 3800, 250800),
    (939, 142, N'Nước', 4, 16000, 64000),
    (940, 142, N'Internet', 1, 90000, 90000),
    (941, 142, N'Rác và vệ sinh', 1, 40000, 40000),
    (942, 142, N'Gửi xe', 1, 60000, 60000),
    (943, 143, N'Tiền phòng', 1, 2500000, 2500000),
    (944, 143, N'Điện', 87, 3800, 330600),
    (945, 143, N'Nước', 8, 16000, 128000),
    (946, 143, N'Internet', 1, 90000, 90000),
    (947, 143, N'Rác và vệ sinh', 1, 40000, 40000),
    (948, 144, N'Tiền phòng', 1, 2500000, 2500000),
    (949, 144, N'Điện', 65, 3800, 247000),
    (950, 144, N'Nước', 5, 16000, 80000),
    (951, 144, N'Internet', 1, 90000, 90000),
    (952, 144, N'Rác và vệ sinh', 1, 40000, 40000),
    (953, 144, N'Gửi xe', 2, 60000, 120000),
    (954, 144, N'Phụ thu: Máy giặt dùng chung', 1, 50000, 50000),
    (955, 145, N'Tiền phòng', 1, 3200000, 3200000),
    (956, 145, N'Điện', 144, 3800, 547200),
    (957, 145, N'Nước', 5, 16000, 80000),
    (958, 145, N'Internet', 1, 90000, 90000),
    (959, 145, N'Rác và vệ sinh', 1, 40000, 40000),
    (960, 145, N'Gửi xe', 1, 60000, 60000),
    (961, 146, N'Tiền phòng', 1, 3200000, 3200000),
    (962, 146, N'Điện', 108, 3800, 410400),
    (963, 146, N'Nước', 8, 16000, 128000),
    (964, 146, N'Internet', 1, 90000, 90000),
    (965, 146, N'Rác và vệ sinh', 1, 40000, 40000),
    (966, 146, N'Gửi xe', 1, 60000, 60000),
    (967, 147, N'Tiền phòng', 1, 2500000, 2500000),
    (968, 147, N'Điện', 83, 3800, 315400),
    (969, 147, N'Nước', 5, 16000, 80000),
    (970, 147, N'Internet', 1, 90000, 90000),
    (971, 147, N'Rác và vệ sinh', 1, 40000, 40000),
    (972, 147, N'Thiết bị: Tủ lạnh thêm', 1, 60000, 60000),
    (973, 148, N'Tiền phòng', 1, 2500000, 2500000),
    (974, 148, N'Điện', 97, 3800, 368600),
    (975, 148, N'Nước', 8, 16000, 128000),
    (976, 148, N'Internet', 1, 90000, 90000),
    (977, 148, N'Rác và vệ sinh', 1, 40000, 40000),
    (978, 148, N'Gửi xe', 2, 60000, 120000),
    (979, 149, N'Tiền phòng', 1, 2500000, 2500000),
    (980, 149, N'Điện', 88, 3800, 334400),
    (981, 149, N'Nước', 8, 16000, 128000),
    (982, 149, N'Internet', 1, 90000, 90000),
    (983, 149, N'Rác và vệ sinh', 1, 40000, 40000),
    (984, 149, N'Gửi xe', 1, 60000, 60000),
    (985, 150, N'Tiền phòng', 1, 3200000, 3200000),
    (986, 150, N'Điện', 102, 3800, 387600),
    (987, 150, N'Nước', 5, 16000, 80000),
    (988, 150, N'Internet', 1, 90000, 90000),
    (989, 150, N'Rác và vệ sinh', 1, 40000, 40000),
    (990, 150, N'Gửi xe', 1, 60000, 60000);
    SET IDENTITY_INSERT [fee_item_details] OFF;
    -- invoices: 150 dòng
    SET IDENTITY_INSERT [invoices] ON;
    INSERT INTO [invoices] ([invoice_id], [invoice_code], [calculated_fee_id], [tenant_id], [issue_date], [due_date], [total_amount], [paid_amount], [payment_status], [share_link]) VALUES
    (1, N'INV-202606-H101-1', 1, 1, '2026-07-01', '2026-07-05', 3495000, 3495000, N'PAID', N'/api/invoices/share/48943b9f-6a6b-66f2-f6d0-78fbd3ef0362'),
    (2, N'INV-202606-H102-2', 2, 2, '2026-07-01', '2026-07-05', 3568000, 3568000, N'PAID', N'/api/invoices/share/a3c032c6-1de3-2876-b32f-935b5b32d46b'),
    (3, N'INV-202606-H103-3', 3, 3, '2026-07-01', '2026-07-05', 3549500, 3549500, N'PAID', N'/api/invoices/share/b3bef677-9b47-6478-4f25-3a06ba4f929f'),
    (4, N'INV-202606-H104-4', 4, 29, '2026-07-01', '2026-07-05', 3564500, 3564500, N'PAID', N'/api/invoices/share/2e632f40-2db5-38e3-0b41-729c114055ee'),
    (5, N'INV-202606-H105-5', 5, 4, '2026-07-01', '2026-07-10', 4563000, 4563000, N'PAID', N'/api/invoices/share/785ad518-961b-b83c-ffd2-3657ee03a967'),
    (6, N'INV-202606-H106-6', 6, 5, '2026-07-01', '2026-07-05', 4553500, 4553500, N'PAID', N'/api/invoices/share/d9bd05f0-0ecf-0116-8228-8aae1d3e94eb'),
    (7, N'INV-202606-H108-7', 7, 7, '2026-07-01', '2026-07-05', 5399500, 5399500, N'PAID', N'/api/invoices/share/eaa13700-f357-8b18-c8fd-ca44526c4bca'),
    (8, N'INV-202606-H201-8', 8, 8, '2026-07-01', '2026-07-05', 3698500, 3698500, N'PAID', N'/api/invoices/share/fe83ba6c-927c-b492-e0e9-c62f390322ae'),
    (9, N'INV-202606-H202-9', 9, 34, '2026-07-01', '2026-07-05', 3671500, 3671500, N'PAID', N'/api/invoices/share/50bd794d-252f-2591-ea91-d14b3a506265'),
    (10, N'INV-202606-H203-10', 10, 10, '2026-07-01', '2026-07-10', 3693000, 3693000, N'PAID', N'/api/invoices/share/e74da3ef-f3ee-7359-3a95-c8fd758a86f5'),
    (11, N'INV-202606-H204-11', 11, 11, '2026-07-01', '2026-07-05', 3798000, 3798000, N'PAID', N'/api/invoices/share/38d308bd-f8a9-f9a1-72b4-969500d29a47'),
    (12, N'INV-202606-H205-12', 12, 12, '2026-07-01', '2026-07-05', 4240000, 4240000, N'PAID', N'/api/invoices/share/175628ef-e2e5-1e24-b771-c32617ed1dd1'),
    (13, N'INV-202606-H206-13', 13, 30, '2026-07-01', '2026-07-05', 4870500, 4870500, N'PAID', N'/api/invoices/share/e9995768-d19f-7e36-b372-767cee8ceef1'),
    (14, N'INV-202606-H208-14', 14, 13, '2026-07-01', '2026-07-05', 5276500, 5276500, N'PAID', N'/api/invoices/share/c4ea4f1a-c9d2-23a6-0c5a-fbe38098a399'),
    (15, N'INV-202606-H302-15', 15, 35, '2026-07-01', '2026-07-05', 3705000, 3705000, N'PAID', N'/api/invoices/share/f82b5786-8d67-00f4-b1f9-761e980bd69e'),
    (16, N'INV-202606-H303-16', 16, 31, '2026-07-01', '2026-07-05', 3730000, 3730000, N'PAID', N'/api/invoices/share/6187a6c7-4ba1-a902-1b9f-2bbc47602919'),
    (17, N'INV-202606-H304-17', 17, 16, '2026-07-01', '2026-07-05', 3841500, 3841500, N'PAID', N'/api/invoices/share/a0cbba6b-830d-2c73-aeee-4940a1f277e6'),
    (18, N'INV-202606-H305-18', 18, 17, '2026-07-01', '2026-07-05', 4677000, 4677000, N'PAID', N'/api/invoices/share/9d104d1a-d351-127c-cb41-a2ae046ecb13'),
    (19, N'INV-202606-H306-19', 19, 18, '2026-07-01', '2026-07-10', 2739167, 2739167, N'PAID', N'/api/invoices/share/2b60a7de-349e-9379-12d0-c32c27ef0765'),
    (20, N'INV-202606-B101-20', 20, 20, '2026-07-01', '2026-07-05', 3160000, 3160000, N'PAID', N'/api/invoices/share/42c4fa34-a2f3-1f30-33bf-68c43f2c6a65'),
    (21, N'INV-202606-B102-21', 21, 36, '2026-07-01', '2026-07-05', 3103500, 3103500, N'PAID', N'/api/invoices/share/b20341d2-c7c1-9860-cfe5-85e6f81d29e1'),
    (22, N'INV-202606-B103-22', 22, 22, '2026-07-01', '2026-07-05', 3231500, 3231500, N'PAID', N'/api/invoices/share/62702d1a-1649-6908-cedb-730f4049fec7'),
    (23, N'INV-202606-B104-23', 23, 32, '2026-07-01', '2026-07-05', 3226000, 3226000, N'PAID', N'/api/invoices/share/96a9303e-69dc-be6b-b8d8-fc35183e7034'),
    (24, N'INV-202606-B105-24', 24, 23, '2026-07-01', '2026-07-10', 3968500, 3968500, N'PAID', N'/api/invoices/share/81e20e88-1e2b-021f-98b2-442b8c4be1ef'),
    (25, N'INV-202606-B201-25', 25, 25, '2026-07-01', '2026-07-05', 2981000, 2981000, N'PAID', N'/api/invoices/share/12972de4-0f0e-57e8-8648-462afb3f8ffe'),
    (26, N'INV-202606-B202-26', 26, 26, '2026-07-01', '2026-07-05', 3205500, 3205500, N'PAID', N'/api/invoices/share/ba01e992-8955-8ec6-e519-cc4377199202'),
    (27, N'INV-202606-B206-27', 27, 33, '2026-07-01', '2026-07-05', 4178000, 4178000, N'PAID', N'/api/invoices/share/08e725ce-b104-4c66-f6c6-86355bd1a8f2'),
    (28, N'INV-202607-H101-28', 28, 1, '2026-08-01', '2026-08-05', 3454500, 3454500, N'PAID', N'/api/invoices/share/42aaac42-7efe-352d-e6c0-32bf5b04a6f0'),
    (29, N'INV-202607-H102-29', 29, 2, '2026-08-01', '2026-08-05', 3623000, 3623000, N'PAID', N'/api/invoices/share/2f934e51-6d51-3bae-a838-78c29cbe866f'),
    (30, N'INV-202607-H103-30', 30, 3, '2026-08-01', '2026-08-05', 3698000, 3698000, N'PAID', N'/api/invoices/share/ac622f23-ab5d-2cd5-7b71-b05f4524cab7'),
    (31, N'INV-202607-H104-31', 31, 29, '2026-08-01', '2026-08-05', 3434000, 3434000, N'PAID', N'/api/invoices/share/c81ba64c-afd5-c1eb-abdc-629d7e051236'),
    (32, N'INV-202607-H105-32', 32, 4, '2026-08-01', '2026-08-10', 4757000, 4757000, N'PAID', N'/api/invoices/share/35b5aafe-78de-a514-6fa9-20f2623ea513'),
    (33, N'INV-202607-H106-33', 33, 5, '2026-08-01', '2026-08-05', 4664500, 4664500, N'PAID', N'/api/invoices/share/7b7eed09-2f44-d13c-9bf1-e6c6b28975e3'),
    (34, N'INV-202607-H108-34', 34, 7, '2026-08-01', '2026-08-05', 5463000, 5463000, N'PAID', N'/api/invoices/share/d9b8df6c-7885-a0f4-60bb-1c18d00f890c'),
    (35, N'INV-202607-H201-35', 35, 8, '2026-08-01', '2026-08-05', 3658000, 3658000, N'PAID', N'/api/invoices/share/19efb4c0-1987-d88f-977f-6b1c834105d4'),
    (36, N'INV-202607-H202-36', 36, 34, '2026-08-01', '2026-08-05', 3726500, 3726500, N'PAID', N'/api/invoices/share/76e165cb-f8b2-19a2-a7da-f09eeb1d3b38'),
    (37, N'INV-202607-H203-37', 37, 10, '2026-08-01', '2026-08-10', 3841500, 3841500, N'PAID', N'/api/invoices/share/a5dafd4f-d2ab-9e8a-d7c0-0c164a3c5e7f'),
    (38, N'INV-202607-H204-38', 38, 11, '2026-08-01', '2026-08-05', 3671000, 3671000, N'PAID', N'/api/invoices/share/79c6196b-d2a6-995c-3654-125be2bccc8b'),
    (39, N'INV-202607-H205-39', 39, 12, '2026-08-01', '2026-08-05', 4434000, 4434000, N'PAID', N'/api/invoices/share/118f0fee-a420-f82c-d62e-dac88b11ff88'),
    (40, N'INV-202607-H206-40', 40, 30, '2026-08-01', '2026-08-05', 4981500, 4981500, N'PAID', N'/api/invoices/share/61e94dfa-aed8-5aad-00f2-5973b57cce02'),
    (41, N'INV-202607-H208-41', 41, 13, '2026-08-01', '2026-08-05', 5370000, 5370000, N'PAID', N'/api/invoices/share/58d57631-ee7c-29e7-9a81-9550b1c6a036'),
    (42, N'INV-202607-H301-42', 42, 14, '2026-08-01', '2026-08-05', 3835000, 3835000, N'PAID', N'/api/invoices/share/e69ebbbb-b298-046c-43ee-fc25149a18ac'),
    (43, N'INV-202607-H302-43', 43, 35, '2026-08-01', '2026-08-05', 3760000, 3760000, N'PAID', N'/api/invoices/share/179935cc-5295-8275-d2cd-081f2109ff1b'),
    (44, N'INV-202607-H303-44', 44, 31, '2026-08-01', '2026-08-05', 3875000, 3875000, N'PAID', N'/api/invoices/share/0b5c7712-9d50-ebe5-cee0-eefb0e2c4962'),
    (45, N'INV-202607-H304-45', 45, 16, '2026-08-01', '2026-08-05', 3714500, 3714500, N'PAID', N'/api/invoices/share/99acc1f3-52e3-f6a6-3a18-177ab40dd458'),
    (46, N'INV-202607-H305-46', 46, 17, '2026-08-01', '2026-08-05', 4871000, 4871000, N'PAID', N'/api/invoices/share/552e5be3-78d1-b04b-e317-3c4a1250ddc4'),
    (47, N'INV-202607-H306-47', 47, 18, '2026-08-01', '2026-08-10', 5018500, 5018500, N'PAID', N'/api/invoices/share/e321fee2-4430-eee9-f980-9cf8ddce78cf'),
    (48, N'INV-202607-B101-48', 48, 20, '2026-08-01', '2026-08-05', 3133500, 3133500, N'PAID', N'/api/invoices/share/0717e5ae-538f-186b-2daf-27003fa3e729'),
    (49, N'INV-202607-B102-49', 49, 21, '2026-08-01', '2026-08-05', 2223694, 2223694, N'PAID', N'/api/invoices/share/ff0e441b-2012-4fa7-d073-a7c4345792ca'),
    (50, N'INV-202607-B103-50', 50, 22, '2026-08-01', '2026-08-05', 3369500, 3369500, N'PAID', N'/api/invoices/share/16d1d884-5d5c-f16e-83c0-5dcf1b5afce0'),
    (51, N'INV-202607-B104-51', 51, 32, '2026-08-01', '2026-08-05', 3109500, 3109500, N'PAID', N'/api/invoices/share/b8823212-41b8-d7ed-4630-42e19061e0cb'),
    (52, N'INV-202607-B105-52', 52, 23, '2026-08-01', '2026-08-10', 4145000, 4145000, N'PAID', N'/api/invoices/share/715fc011-7f50-1cbd-2e61-e4666a3eeecf'),
    (53, N'INV-202607-B201-53', 53, 25, '2026-08-01', '2026-08-05', 3119000, 3119000, N'PAID', N'/api/invoices/share/b4b91216-20f3-db18-facc-3ae12039f358'),
    (54, N'INV-202607-B202-54', 54, 26, '2026-08-01', '2026-08-05', 3257000, 3257000, N'PAID', N'/api/invoices/share/e4ef3b94-2607-a8f2-4b63-5db498b181cd'),
    (55, N'INV-202607-B206-55', 55, 33, '2026-08-01', '2026-08-05', 4005500, 4005500, N'PAID', N'/api/invoices/share/2e956d8a-d873-8a48-53a5-764ffa8922fc'),
    (56, N'INV-202608-H101-56', 56, 1, '2026-09-01', '2026-09-05', 3495500, 3495500, N'PAID', N'/api/invoices/share/41a71fba-528b-b73f-4ba2-1d7f073abd83'),
    (57, N'INV-202608-H102-57', 57, 2, '2026-09-01', '2026-09-05', 3660500, 3660500, N'PAID', N'/api/invoices/share/1dd6d935-ed33-bbdd-53d5-2c973e08a1e9'),
    (58, N'INV-202608-H103-58', 58, 3, '2026-09-01', '2026-09-05', 3550000, 3550000, N'PAID', N'/api/invoices/share/5fe326c9-dc26-3104-1e70-7a4eed4a4fd3'),
    (59, N'INV-202608-H104-59', 59, 29, '2026-09-01', '2026-09-05', 3475000, 3475000, N'PAID', N'/api/invoices/share/3bcfdcd7-7da1-fb34-dd57-fa9adf59f50e'),
    (60, N'INV-202608-H105-60', 60, 4, '2026-09-01', '2026-09-10', 4836500, 4836500, N'PAID', N'/api/invoices/share/50246d10-101d-df46-19e0-38c54b435adb'),
    (61, N'INV-202608-H106-61', 61, 5, '2026-09-01', '2026-09-05', 4422000, 4422000, N'PAID', N'/api/invoices/share/7fd8ebe8-9ae0-14a9-3efa-86b4a433a071'),
    (62, N'INV-202608-H108-62', 62, 7, '2026-09-01', '2026-09-05', 5528500, 5528500, N'PAID', N'/api/invoices/share/c442b6e7-7178-3385-8476-8200cf5977f2'),
    (63, N'INV-202608-H201-63', 63, 8, '2026-09-01', '2026-09-05', 3699000, 3699000, N'PAID', N'/api/invoices/share/b123928a-6bac-c196-0e9e-f30965080d21'),
    (64, N'INV-202608-H202-64', 64, 9, '2026-09-01', '2026-09-05', 2074323, 2074323, N'PAID', N'/api/invoices/share/5b555ea0-ed2b-e76b-92b1-c9131f762db4'),
    (65, N'INV-202608-H203-65', 65, 10, '2026-09-01', '2026-09-10', 3693500, 3693500, N'PAID', N'/api/invoices/share/a68cc5a3-160b-f227-f44f-f3b5839f09ec'),
    (66, N'INV-202608-H204-66', 66, 11, '2026-09-01', '2026-09-05', 3708500, 3708500, N'PAID', N'/api/invoices/share/ec876093-24be-e4ce-ac34-263466fecb1b'),
    (67, N'INV-202608-H205-67', 67, 12, '2026-09-01', '2026-09-05', 4513500, 4513500, N'PAID', N'/api/invoices/share/289a883a-9ba8-6ef5-8a6d-7166a7c60f59'),
    (68, N'INV-202608-H206-68', 68, 30, '2026-09-01', '2026-09-05', 4739000, 4739000, N'PAID', N'/api/invoices/share/f3eccfa2-05dc-2f01-9852-b8ee0dbc4d10'),
    (69, N'INV-202608-H208-69', 69, 13, '2026-09-01', '2026-09-05', 5435500, 5435500, N'PAID', N'/api/invoices/share/94c820da-31fd-edf3-31a8-d2c6050b39d5'),
    (70, N'INV-202608-H301-70', 70, 14, '2026-09-01', '2026-09-05', 3872500, 3872500, N'PAID', N'/api/invoices/share/4974b50d-87a9-3481-2d4a-a7ce905b1d97'),
    (71, N'INV-202608-H302-71', 71, 35, '2026-09-01', '2026-09-05', 3801000, 3801000, N'PAID', N'/api/invoices/share/ed003eca-4ad8-5e88-8f13-7dbde3feac92'),
    (72, N'INV-202608-H303-72', 72, 31, '2026-09-01', '2026-09-05', 3727000, 3727000, N'PAID', N'/api/invoices/share/9bc10451-a0f7-49c2-7ecc-21b5225fa507'),
    (73, N'INV-202608-H304-73', 73, 16, '2026-09-01', '2026-09-05', 3752000, 3752000, N'PAID', N'/api/invoices/share/1be42787-afdf-21af-2905-1f02e027fd9f'),
    (74, N'INV-202608-H305-74', 74, 17, '2026-09-01', '2026-09-05', 4950500, 4950500, N'PAID', N'/api/invoices/share/514e5cbb-4282-660e-cd27-45be33900388'),
    (75, N'INV-202608-H306-75', 75, 18, '2026-09-01', '2026-09-10', 4776000, 4776000, N'PAID', N'/api/invoices/share/0459016d-1ea5-1781-5c9d-6197bdacf184'),
    (76, N'INV-202608-B101-76', 76, 20, '2026-09-01', '2026-09-05', 3167500, 3167500, N'PAID', N'/api/invoices/share/3ee8109d-51da-87fe-74f6-11f2fd74936f'),
    (77, N'INV-202608-B102-77', 77, 21, '2026-09-01', '2026-09-05', 3125500, 3125500, N'PAID', N'/api/invoices/share/01197e90-999e-2d75-1249-e172b4454e9b'),
    (78, N'INV-202608-B103-78', 78, 22, '2026-09-01', '2026-09-05', 3235500, 3235500, N'PAID', N'/api/invoices/share/14c09f60-396e-d63c-c3e7-b6489be7795d'),
    (79, N'INV-202608-B104-79', 79, 32, '2026-09-01', '2026-09-05', 3143500, 3143500, N'PAID', N'/api/invoices/share/40c08e26-17f6-9b1a-d9a2-cb54a39da01e'),
    (80, N'INV-202608-B105-80', 80, 23, '2026-09-01', '2026-09-10', 4207000, 4207000, N'PAID', N'/api/invoices/share/5661e003-a65c-4bb3-8c3e-12b91733288f'),
    (81, N'INV-202608-B201-81', 81, 25, '2026-09-01', '2026-09-05', 3213000, 3213000, N'PAID', N'/api/invoices/share/3ed43270-50ce-c3cb-d0dd-1a8ffb471baa'),
    (82, N'INV-202608-B202-82', 82, 26, '2026-09-01', '2026-09-05', 3119500, 3119500, N'PAID', N'/api/invoices/share/ece122e6-afa3-ed5f-425a-c3a57f381d3c'),
    (83, N'INV-202608-B204-83', 83, 27, '2026-09-01', '2026-09-05', 3189000, 3189000, N'PAID', N'/api/invoices/share/bc0ea44f-c167-1221-e01e-76fe65b629e3'),
    (84, N'INV-202609-H101-84', 84, 1, '2026-10-01', '2026-10-05', 3477000, 3477000, N'PAID', N'/api/invoices/share/b969853a-bf5b-cd68-892d-c32659efe9b1'),
    (85, N'INV-202609-H102-85', 85, 2, '2026-10-01', '2026-10-05', 3635000, 3635000, N'PAID', N'/api/invoices/share/1b3e4b41-077c-97fd-f0f8-bcc36d099509'),
    (86, N'INV-202609-H103-86', 86, 3, '2026-10-01', '2026-10-05', 3618500, 3618500, N'PAID', N'/api/invoices/share/f37918b8-2348-5c92-718c-20ba875b76a9'),
    (87, N'INV-202609-H104-87', 87, 29, '2026-10-01', '2026-10-05', 3456500, 3456500, N'PAID', N'/api/invoices/share/8215cd3b-6fbe-1e4f-8553-fe2ab1d2d618'),
    (88, N'INV-202609-H105-88', 88, 4, '2026-10-01', '2026-10-10', 4517000, 4517000, N'PAID', N'/api/invoices/share/55d07885-ebea-7f96-86e0-aefafa99270d'),
    (89, N'INV-202609-H106-89', 89, 5, '2026-10-01', '2026-10-05', 4407000, 4407000, N'PAID', N'/api/invoices/share/29426f70-f5ca-f5ec-7f5e-e3cf7d2ac7bc'),
    (90, N'INV-202609-H108-90', 90, 7, '2026-10-01', '2026-10-05', 5240500, 5240500, N'PAID', N'/api/invoices/share/521f7bb5-727d-44a3-e6ba-368714de6099'),
    (91, N'INV-202609-H201-91', 91, 8, '2026-10-01', '2026-10-05', 3680500, 3680500, N'PAID', N'/api/invoices/share/d3740cd3-042f-37f4-336a-8d925a503a9e'),
    (92, N'INV-202609-H202-92', 92, 9, '2026-10-01', '2026-10-05', 3434000, 3434000, N'PAID', N'/api/invoices/share/c8bcaffb-600d-7b1c-98e9-230d7ec7c59e'),
    (93, N'INV-202609-H203-93', 93, 10, '2026-10-01', '2026-10-10', 3682000, 3682000, N'PAID', N'/api/invoices/share/e32f15e2-f854-f559-0c5b-ab275317a0a8'),
    (94, N'INV-202609-H204-94', 94, 11, '2026-10-01', '2026-10-05', 4705000, 4705000, N'PAID', N'/api/invoices/share/b20a9b6b-f0dd-537a-cb59-b606b0426845'),
    (95, N'INV-202609-H205-95', 95, 12, '2026-10-01', '2026-10-05', 4194000, 4194000, N'PAID', N'/api/invoices/share/7f6344c2-516b-41c3-3744-96c40f9f6755'),
    (96, N'INV-202609-H206-96', 96, 30, '2026-10-01', '2026-10-05', 4724000, 0, N'CANCELLED', N'/api/invoices/share/81db05a6-d0be-7e6e-3af5-4d2826327648'),
    (97, N'INV-202609-H208-97', 97, 13, '2026-10-01', '2026-10-05', 5147500, 5147500, N'PAID', N'/api/invoices/share/3dcde63a-78c9-6330-0747-fd55087705f0'),
    (98, N'INV-202609-H301-98', 98, 14, '2026-10-01', '2026-10-05', 3854000, 3854000, N'PAID', N'/api/invoices/share/6ebc8d1e-e9f4-2c66-8622-20ef741fefb1'),
    (99, N'INV-202609-H302-99', 99, 35, '2026-10-01', '2026-10-05', 3607500, 3607500, N'PAID', N'/api/invoices/share/04e19616-654a-81a4-336e-9d97a9de0f27'),
    (100, N'INV-202609-H303-100', 100, 31, '2026-10-01', '2026-10-05', 3715500, 3715500, N'PAID', N'/api/invoices/share/30bc60a4-5335-c531-f804-5b7a1db26c74'),
    (101, N'INV-202609-H304-101', 101, 16, '2026-10-01', '2026-10-05', 3733500, 0, N'OVERDUE', N'/api/invoices/share/7792bf76-5d92-e207-7156-2c765463fad5'),
    (102, N'INV-202609-H305-102', 102, 17, '2026-10-01', '2026-10-05', 4627500, 4627500, N'PAID', N'/api/invoices/share/670c921b-12d1-bbb0-764e-8e026927a3be'),
    (103, N'INV-202609-H306-103', 103, 18, '2026-10-01', '2026-10-10', 4761000, 4761000, N'PAID', N'/api/invoices/share/68584c17-aca6-1167-897b-204117c16585'),
    (104, N'INV-202609-H307-104', 104, 19, '2026-10-01', '2026-10-05', 5553500, 5553500, N'PAID', N'/api/invoices/share/ec4e6e15-4b46-2ac5-d428-bcf9a257628d'),
    (105, N'INV-202609-B101-105', 105, 20, '2026-10-01', '2026-10-05', 3149000, 3149000, N'PAID', N'/api/invoices/share/0ee2acbd-86cc-fb8f-2443-a319a88d5117'),
    (106, N'INV-202609-B102-106', 106, 21, '2026-10-01', '2026-10-05', 2949500, 2949500, N'PAID', N'/api/invoices/share/69bc919e-6fed-60f3-5f99-2347708ef5ad'),
    (107, N'INV-202609-B103-107', 107, 22, '2026-10-01', '2026-10-05', 3224000, 3224000, N'PAID', N'/api/invoices/share/5616f106-393a-648e-216a-12f40b9682f7'),
    (108, N'INV-202609-B105-108', 108, 23, '2026-10-01', '2026-10-10', 3936500, 3936500, N'PAID', N'/api/invoices/share/a20b861a-806f-06ea-2a51-e0f27e6c6bd9'),
    (109, N'INV-202609-B106-109', 109, 24, '2026-10-01', '2026-10-05', 2203667, 2203667, N'PAID', N'/api/invoices/share/9c510c84-0151-18f0-2140-499363cdb8d4'),
    (110, N'INV-202609-B201-110', 110, 25, '2026-10-01', '2026-10-05', 3187500, 3187500, N'PAID', N'/api/invoices/share/df6484d0-a284-24c7-f4fc-939ffa2f3db4'),
    (111, N'INV-202609-B202-111', 111, 26, '2026-10-01', '2026-10-05', 3111500, 3111500, N'PAID', N'/api/invoices/share/16c43d8e-fea2-58cf-6be8-84ab0dc5ab90'),
    (112, N'INV-202609-B204-112', 112, 27, '2026-10-01', '2026-10-05', 3013000, 3013000, N'PAID', N'/api/invoices/share/0fc3d341-d32a-bb5a-756c-9452b3ffd846'),
    (113, N'INV-202610-H101-113', 113, 1, '2026-11-01', '2026-11-05', 3509200, 3509200, N'PAID', N'/api/invoices/share/39dd69ea-e92e-3aaa-612d-f35214f40561'),
    (114, N'INV-202610-H102-114', 114, 2, '2026-11-01', '2026-11-05', 3594600, 3594600, N'PAID', N'/api/invoices/share/aa8afe1c-943d-5f8c-10cf-778da5cb508d'),
    (115, N'INV-202610-H103-115', 115, 3, '2026-11-01', '2026-11-05', 3651200, 3651200, N'PAID', N'/api/invoices/share/3d364397-8bdf-5b14-4519-c79158c39e2e'),
    (116, N'INV-202610-H104-116', 116, 29, '2026-11-01', '2026-11-05', 3416600, 3416600, N'PAID', N'/api/invoices/share/7d17bfc0-3169-80c9-c2c3-931fe8422eb9'),
    (117, N'INV-202610-H105-117', 117, 4, '2026-11-01', '2026-11-10', 4576400, 4576400, N'PAID', N'/api/invoices/share/9b069b16-ce05-65a2-afc1-698baad59325'),
    (118, N'INV-202610-H106-118', 118, 5, '2026-11-01', '2026-11-05', 4560800, 4560800, N'PAID', N'/api/invoices/share/b0dbbe52-9051-266f-fbe8-c456be80e77a'),
    (119, N'INV-202610-H108-119', 119, 7, '2026-11-01', '2026-11-05', 5386400, 0, N'OVERDUE', N'/api/invoices/share/d9c10564-46fa-a475-3a2f-b81e2f727c5a'),
    (120, N'INV-202610-H201-120', 120, 8, '2026-11-01', '2026-11-05', 3713000, 3713000, N'PAID', N'/api/invoices/share/1cc86d7c-5f31-2afb-901c-0450fe192fcc'),
    (121, N'INV-202610-H202-121', 121, 9, '2026-11-01', '2026-11-05', 3558400, 1770000, N'PARTIALLY_PAID', N'/api/invoices/share/fcd985d2-96be-9c64-f0c5-cf7737cb4496'),
    (122, N'INV-202610-H203-122', 122, 10, '2026-11-01', '2026-11-10', 3715000, 3715000, N'PAID', N'/api/invoices/share/efb6d176-db5a-452d-1b99-1e584891dcf8'),
    (123, N'INV-202610-H204-123', 123, 11, '2026-11-01', '2026-11-05', 3800400, 3800400, N'PAID', N'/api/invoices/share/3fbba5c2-ff3f-acfe-10b5-0e9548883396'),
    (124, N'INV-202610-H205-124', 124, 12, '2026-11-01', '2026-11-05', 4254000, 4254000, N'PAID', N'/api/invoices/share/ed2ab671-18e2-9f29-402b-2f5152a3fc17'),
    (125, N'INV-202610-H208-125', 125, 13, '2026-11-01', '2026-11-05', 5294000, 0, N'OVERDUE', N'/api/invoices/share/8e55d74a-70ad-5b7e-bc6a-7f46e5dc6d24'),
    (126, N'INV-202610-H301-126', 126, 14, '2026-11-01', '2026-11-05', 3886800, 0, N'OVERDUE', N'/api/invoices/share/779d2c53-e579-80d8-1307-704637ae62be'),
    (127, N'INV-202610-H302-127', 127, 15, '2026-11-01', '2026-11-05', 3287303, 3287303, N'PAID', N'/api/invoices/share/4ba3d15e-878b-041e-f1a2-1ac252f50ff5'),
    (128, N'INV-202610-H303-128', 128, 31, '2026-11-01', '2026-11-05', 3745000, 3745000, N'PAID', N'/api/invoices/share/c5167404-155a-64b8-4a1e-b6c7f7764135'),
    (129, N'INV-202610-H304-129', 129, 16, '2026-11-01', '2026-11-05', 4234200, 0, N'OVERDUE', N'/api/invoices/share/c0e3ebf5-f562-5f57-72c2-b525d854c707'),
    (130, N'INV-202610-H305-130', 130, 17, '2026-11-01', '2026-11-05', 4691600, 4691600, N'PAID', N'/api/invoices/share/198cb9d0-ca1b-5380-bbc8-bdf0616412dd'),
    (131, N'INV-202610-H306-131', 131, 18, '2026-11-01', '2026-11-10', 5592000, 5592000, N'PAID', N'/api/invoices/share/c6481a93-969e-d11d-885f-faad6de8a779'),
    (132, N'INV-202610-H307-132', 132, 19, '2026-11-01', '2026-11-05', 5358600, 2670000, N'PARTIALLY_PAID', N'/api/invoices/share/bf8f4b56-abcf-1061-73ac-6d9dbf6a9da2'),
    (133, N'INV-202610-B101-133', 133, 20, '2026-11-01', '2026-11-05', 3585000, 3585000, N'PAID', N'/api/invoices/share/7f3c9441-b8b7-59bf-536b-b7b34240737e'),
    (134, N'INV-202610-B102-134', 134, 21, '2026-11-01', '2026-11-05', 3081800, 3081800, N'PAID', N'/api/invoices/share/28dc9457-30be-8740-28f8-bded64f9602b'),
    (135, N'INV-202610-B103-135', 135, 22, '2026-11-01', '2026-11-05', 3260800, 3260800, N'PAID', N'/api/invoices/share/a5df4d47-a38a-b7d3-2b99-1d8c899d12aa'),
    (136, N'INV-202610-B105-136', 136, 23, '2026-11-01', '2026-11-10', 3995200, 3995200, N'PAID', N'/api/invoices/share/21ccecf6-d9f0-05f1-2e67-25384ef8101a'),
    (137, N'INV-202610-B106-137', 137, 24, '2026-11-01', '2026-11-05', 4130600, 0, N'OVERDUE', N'/api/invoices/share/7cb265a8-87b8-e3a8-4713-b52ecc16ef38'),
    (138, N'INV-202610-B201-138', 138, 25, '2026-11-01', '2026-11-05', 3078600, 3078600, N'PAID', N'/api/invoices/share/41ea15d2-7cc3-3db0-ed6c-3ccd33f9ad74'),
    (139, N'INV-202610-B202-139', 139, 26, '2026-11-01', '2026-11-05', 3239800, 3239800, N'PAID', N'/api/invoices/share/75af6ff4-256c-3b89-a42c-eabb725a5602'),
    (140, N'INV-202610-B204-140', 140, 27, '2026-11-01', '2026-11-05', 3145600, 0, N'OVERDUE', N'/api/invoices/share/b1bc82ff-0065-71b6-5074-c28358167eb6'),
    (141, N'INV-202610-B205-141', 141, 28, '2026-11-01', '2026-11-10', 4056000, 2020000, N'PARTIALLY_PAID', N'/api/invoices/share/449ca7d0-5fa0-bd32-515c-95fb7d7f2b0b'),
    (142, N'INV-202611-B101-142', 142, 20, '2026-11-26', '2026-12-05', 2754800, 2754800, N'PAID', N'/api/invoices/share/836d3022-1ace-ff02-1541-43b4e04ccf68'),
    (143, N'INV-202611-B102-143', 143, 21, '2026-11-26', '2026-12-05', 3088600, 3088600, N'PAID', N'/api/invoices/share/ba567b30-eff7-b2a0-158f-3cf2ca70e388'),
    (144, N'INV-202611-B103-144', 144, 22, '2026-11-26', '2026-12-05', 3127000, 3127000, N'PAID', N'/api/invoices/share/7baf09f3-3820-4635-a818-a1182d5ad279'),
    (145, N'INV-202611-B105-145', 145, 23, '2026-11-26', '2026-12-10', 4017200, 2000000, N'PARTIALLY_PAID', N'/api/invoices/share/8964fef4-3a60-ec33-4700-c940949d0ada'),
    (146, N'INV-202611-B106-146', 146, 24, '2026-11-26', '2026-12-05', 3928400, 0, N'UNPAID', N'/api/invoices/share/85dde775-9abc-41ae-bb6d-474cbaf39c52'),
    (147, N'INV-202611-B201-147', 147, 25, '2026-11-26', '2026-12-05', 3085400, 0, N'UNPAID', N'/api/invoices/share/b18d259f-f5b1-0f18-ec88-ad8c88fa9bcf'),
    (148, N'INV-202611-B202-148', 148, 26, '2026-11-26', '2026-12-05', 3246600, 0, N'UNPAID', N'/api/invoices/share/d6f9f1b5-6e00-e1da-efed-1653339424c3'),
    (149, N'INV-202611-B204-149', 149, 27, '2026-11-26', '2026-12-05', 3152400, 0, N'UNPAID', N'/api/invoices/share/0107d73d-d846-4b46-7130-02fc0bd47d94'),
    (150, N'INV-202611-B205-150', 150, 28, '2026-11-26', '2026-12-10', 3857600, 0, N'UNPAID', N'/api/invoices/share/db9f618a-ce73-5199-31ea-d9394aa2a565');
    SET IDENTITY_INSERT [invoices] OFF;
    -- invoice_notifications: 200 dòng
    SET IDENTITY_INSERT [invoice_notifications] ON;
    INSERT INTO [invoice_notifications] ([notification_id], [invoice_id], [channel], [sent_at], [status]) VALUES
    (1, 1, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (2, 2, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (3, 3, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (4, 3, N'EMAIL', '2026-07-01 09:06:00', N'SENT'),
    (5, 4, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (6, 5, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (7, 6, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (8, 6, N'EMAIL', '2026-07-01 09:06:00', N'SENT'),
    (9, 7, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (10, 8, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (11, 9, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (12, 9, N'EMAIL', '2026-07-01 09:06:00', N'SENT'),
    (13, 10, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (14, 11, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (15, 12, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (16, 12, N'EMAIL', '2026-07-01 09:06:00', N'SENT'),
    (17, 13, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (18, 14, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (19, 15, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (20, 15, N'EMAIL', '2026-07-01 09:06:00', N'SENT'),
    (21, 16, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (22, 17, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (23, 18, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (24, 18, N'EMAIL', '2026-07-01 09:06:00', N'SENT'),
    (25, 19, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (26, 20, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (27, 21, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (28, 21, N'EMAIL', '2026-07-01 09:06:00', N'SENT'),
    (29, 22, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (30, 23, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (31, 24, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (32, 24, N'EMAIL', '2026-07-01 09:06:00', N'SENT'),
    (33, 25, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (34, 26, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (35, 27, N'SYSTEM_APP', '2026-07-01 09:05:00', N'SENT'),
    (36, 27, N'EMAIL', '2026-07-01 09:06:00', N'SENT'),
    (37, 28, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (38, 29, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (39, 30, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (40, 30, N'EMAIL', '2026-08-01 09:06:00', N'SENT'),
    (41, 31, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (42, 32, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (43, 33, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (44, 33, N'EMAIL', '2026-08-01 09:06:00', N'SENT'),
    (45, 34, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (46, 35, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (47, 36, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (48, 36, N'EMAIL', '2026-08-01 09:06:00', N'SENT'),
    (49, 37, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (50, 38, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (51, 39, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (52, 39, N'EMAIL', '2026-08-01 09:06:00', N'SENT'),
    (53, 40, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (54, 41, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (55, 42, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (56, 42, N'EMAIL', '2026-08-01 09:06:00', N'SENT'),
    (57, 43, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (58, 44, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (59, 45, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (60, 45, N'EMAIL', '2026-08-01 09:06:00', N'SENT'),
    (61, 46, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (62, 47, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (63, 48, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (64, 48, N'EMAIL', '2026-08-01 09:06:00', N'SENT'),
    (65, 49, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (66, 50, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (67, 51, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (68, 51, N'EMAIL', '2026-08-01 09:06:00', N'SENT'),
    (69, 52, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (70, 53, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (71, 54, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (72, 54, N'EMAIL', '2026-08-01 09:06:00', N'SENT'),
    (73, 55, N'SYSTEM_APP', '2026-08-01 09:05:00', N'SENT'),
    (74, 56, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (75, 57, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (76, 57, N'EMAIL', '2026-09-01 09:06:00', N'SENT'),
    (77, 58, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (78, 59, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (79, 60, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (80, 60, N'EMAIL', '2026-09-01 09:06:00', N'SENT'),
    (81, 61, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (82, 62, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (83, 63, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (84, 63, N'EMAIL', '2026-09-01 09:06:00', N'SENT'),
    (85, 64, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (86, 65, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (87, 66, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (88, 66, N'EMAIL', '2026-09-01 09:06:00', N'SENT'),
    (89, 67, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (90, 68, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (91, 69, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (92, 69, N'EMAIL', '2026-09-01 09:06:00', N'SENT'),
    (93, 70, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (94, 71, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (95, 72, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (96, 72, N'EMAIL', '2026-09-01 09:06:00', N'SENT'),
    (97, 73, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (98, 74, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (99, 75, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (100, 75, N'EMAIL', '2026-09-01 09:06:00', N'SENT'),
    (101, 76, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (102, 77, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (103, 78, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (104, 78, N'EMAIL', '2026-09-01 09:06:00', N'SENT'),
    (105, 79, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (106, 80, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (107, 81, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (108, 81, N'EMAIL', '2026-09-01 09:06:00', N'SENT'),
    (109, 82, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (110, 83, N'SYSTEM_APP', '2026-09-01 09:05:00', N'SENT'),
    (111, 84, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (112, 84, N'EMAIL', '2026-10-01 09:06:00', N'SENT'),
    (113, 85, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (114, 86, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (115, 87, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (116, 87, N'EMAIL', '2026-10-01 09:06:00', N'SENT'),
    (117, 88, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (118, 89, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (119, 90, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (120, 90, N'EMAIL', '2026-10-01 09:06:00', N'SENT'),
    (121, 91, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (122, 92, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (123, 93, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (124, 93, N'EMAIL', '2026-10-01 09:06:00', N'SENT'),
    (125, 94, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (126, 95, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (127, 96, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (128, 96, N'EMAIL', '2026-10-01 09:06:00', N'SENT'),
    (129, 97, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (130, 98, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (131, 99, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (132, 99, N'EMAIL', '2026-10-01 09:06:00', N'SENT'),
    (133, 100, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (134, 101, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (135, 102, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (136, 102, N'EMAIL', '2026-10-01 09:06:00', N'SENT'),
    (137, 103, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (138, 104, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (139, 105, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (140, 105, N'EMAIL', '2026-10-01 09:06:00', N'SENT'),
    (141, 106, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (142, 107, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (143, 108, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (144, 108, N'EMAIL', '2026-10-01 09:06:00', N'SENT'),
    (145, 109, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (146, 110, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (147, 111, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (148, 111, N'EMAIL', '2026-10-01 09:06:00', N'SENT'),
    (149, 112, N'SYSTEM_APP', '2026-10-01 09:05:00', N'SENT'),
    (150, 113, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (151, 114, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (152, 114, N'EMAIL', '2026-11-01 09:06:00', N'SENT'),
    (153, 115, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (154, 116, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (155, 117, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (156, 117, N'EMAIL', '2026-11-01 09:06:00', N'SENT'),
    (157, 118, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (158, 119, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (159, 120, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (160, 120, N'EMAIL', '2026-11-01 09:06:00', N'SENT'),
    (161, 121, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (162, 122, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (163, 123, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (164, 123, N'EMAIL', '2026-11-01 09:06:00', N'SENT'),
    (165, 124, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (166, 125, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (167, 126, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (168, 126, N'EMAIL', '2026-11-01 09:06:00', N'SENT'),
    (169, 127, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (170, 128, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (171, 129, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (172, 129, N'EMAIL', '2026-11-01 09:06:00', N'SENT'),
    (173, 130, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (174, 131, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (175, 132, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (176, 132, N'EMAIL', '2026-11-01 09:06:00', N'SENT'),
    (177, 133, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (178, 134, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (179, 135, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (180, 135, N'EMAIL', '2026-11-01 09:06:00', N'SENT'),
    (181, 136, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (182, 137, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (183, 138, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (184, 138, N'EMAIL', '2026-11-01 09:06:00', N'SENT'),
    (185, 139, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (186, 140, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (187, 141, N'SYSTEM_APP', '2026-11-01 09:05:00', N'SENT'),
    (188, 141, N'EMAIL', '2026-11-01 09:06:00', N'SENT'),
    (189, 142, N'SYSTEM_APP', '2026-11-26 09:05:00', N'SENT'),
    (190, 143, N'SYSTEM_APP', '2026-11-26 09:05:00', N'SENT'),
    (191, 144, N'SYSTEM_APP', '2026-11-26 09:05:00', N'SENT'),
    (192, 144, N'EMAIL', '2026-11-26 09:06:00', N'SENT'),
    (193, 145, N'SYSTEM_APP', '2026-11-26 09:05:00', N'SENT'),
    (194, 146, N'SYSTEM_APP', '2026-11-26 09:05:00', N'SENT'),
    (195, 147, N'SYSTEM_APP', '2026-11-26 09:05:00', N'SENT'),
    (196, 147, N'EMAIL', '2026-11-26 09:06:00', N'SENT'),
    (197, 148, N'SYSTEM_APP', '2026-11-26 09:05:00', N'SENT'),
    (198, 149, N'SYSTEM_APP', '2026-11-26 09:05:00', N'SENT'),
    (199, 150, N'SYSTEM_APP', '2026-11-26 09:05:00', N'SENT'),
    (200, 150, N'EMAIL', '2026-11-26 09:06:00', N'SENT');
    SET IDENTITY_INSERT [invoice_notifications] OFF;
    -- payment_transactions: 143 dòng
    SET IDENTITY_INSERT [payment_transactions] ON;
    INSERT INTO [payment_transactions] ([transaction_id], [invoice_id], [payment_method], [transaction_code], [amount_paid], [payment_date], [received_by_user_id], [status]) VALUES
    (1, 1, N'BANK_TRANSFER', N'GD2607030001', 3495000, '2026-07-03 11:01:00', 2, N'SUCCESS'),
    (2, 2, N'QR_CODE', N'GD2607040002', 3568000, '2026-07-04 12:02:00', 2, N'SUCCESS'),
    (3, 3, N'QR_CODE', N'GD2607050003', 3549500, '2026-07-05 13:03:00', 2, N'SUCCESS'),
    (4, 4, N'BANK_TRANSFER', N'GD2607020004', 3564500, '2026-07-02 14:04:00', 2, N'SUCCESS'),
    (5, 5, N'CASH', N'GD2607030005', 4563000, '2026-07-03 15:05:00', 3, N'SUCCESS'),
    (6, 6, N'GATEWAY', N'GD2607040006', 4553500, '2026-07-04 10:06:00', 2, N'SUCCESS'),
    (7, 7, N'CASH', N'GD2607050007', 5399500, '2026-07-05 11:07:00', 3, N'SUCCESS'),
    (8, 8, N'BANK_TRANSFER', N'GD2607020008', 3698500, '2026-07-02 12:08:00', 2, N'SUCCESS'),
    (9, 9, N'QR_CODE', N'GD2607030009', 3671500, '2026-07-03 13:09:00', 2, N'SUCCESS'),
    (10, 10, N'QR_CODE', N'GD2607040010', 3693000, '2026-07-04 14:10:00', 2, N'SUCCESS'),
    (11, 11, N'BANK_TRANSFER', N'GD2607050011', 3798000, '2026-07-05 15:11:00', 2, N'SUCCESS'),
    (12, 12, N'CASH', N'GD2607020012', 4240000, '2026-07-02 10:12:00', 3, N'SUCCESS'),
    (13, 13, N'GATEWAY', N'GD2607030013', 4870500, '2026-07-03 11:13:00', 2, N'SUCCESS'),
    (14, 14, N'CASH', N'GD2607040014', 5276500, '2026-07-04 12:14:00', 3, N'SUCCESS'),
    (15, 15, N'BANK_TRANSFER', N'GD2607050015', 3705000, '2026-07-05 13:15:00', 2, N'SUCCESS'),
    (16, 16, N'QR_CODE', N'GD2607020016', 3730000, '2026-07-02 14:16:00', 2, N'SUCCESS'),
    (17, 17, N'QR_CODE', N'GD2607030017', 3841500, '2026-07-03 15:17:00', 2, N'SUCCESS'),
    (18, 18, N'BANK_TRANSFER', N'GD2607040018', 4677000, '2026-07-04 10:18:00', 2, N'SUCCESS'),
    (19, 19, N'CASH', N'GD2607050019', 2739167, '2026-07-05 11:19:00', 3, N'SUCCESS'),
    (20, 20, N'GATEWAY', N'GD2607020020', 3160000, '2026-07-02 12:20:00', 2, N'SUCCESS'),
    (21, 21, N'CASH', N'GD2607030021', 3103500, '2026-07-03 13:21:00', 3, N'SUCCESS'),
    (22, 22, N'BANK_TRANSFER', N'GD2607040022', 3231500, '2026-07-04 14:22:00', 2, N'SUCCESS'),
    (23, 23, N'QR_CODE', N'GD2607050023', 3226000, '2026-07-05 15:23:00', 2, N'SUCCESS'),
    (24, 24, N'QR_CODE', N'GD2607020024', 3968500, '2026-07-02 10:24:00', 2, N'SUCCESS'),
    (25, 25, N'BANK_TRANSFER', N'GD2607030025', 2981000, '2026-07-03 11:25:00', 2, N'SUCCESS'),
    (26, 26, N'CASH', N'GD2607040026', 3205500, '2026-07-04 12:26:00', 3, N'SUCCESS'),
    (27, 27, N'GATEWAY', N'GD2607050027', 4178000, '2026-07-05 13:27:00', 2, N'SUCCESS'),
    (28, 28, N'CASH', N'GD2608020028', 3454500, '2026-08-02 14:28:00', 3, N'SUCCESS'),
    (29, 29, N'BANK_TRANSFER', N'GD2608030029', 3623000, '2026-08-03 15:29:00', 2, N'SUCCESS'),
    (30, 30, N'QR_CODE', N'GD2608040030', 3698000, '2026-08-04 10:30:00', 2, N'SUCCESS'),
    (31, 31, N'QR_CODE', N'GD2608050031', 3434000, '2026-08-05 11:31:00', 2, N'SUCCESS'),
    (32, 32, N'BANK_TRANSFER', N'GD2608020032', 4757000, '2026-08-02 12:32:00', 2, N'SUCCESS'),
    (33, 33, N'CASH', N'GD2608030033', 4664500, '2026-08-03 13:33:00', 3, N'SUCCESS'),
    (34, 34, N'GATEWAY', N'GD2608040034', 5463000, '2026-08-04 14:34:00', 2, N'SUCCESS'),
    (35, 35, N'CASH', N'GD2608050035', 3658000, '2026-08-05 15:35:00', 3, N'SUCCESS'),
    (36, 36, N'BANK_TRANSFER', N'GD2608020036', 3726500, '2026-08-02 10:36:00', 2, N'SUCCESS'),
    (37, 37, N'QR_CODE', N'GD2608030037', 3841500, '2026-08-03 11:37:00', 2, N'SUCCESS'),
    (38, 38, N'QR_CODE', N'GD2608040038', 3671000, '2026-08-04 12:38:00', 2, N'SUCCESS'),
    (39, 39, N'BANK_TRANSFER', N'GD2608050039', 4434000, '2026-08-05 13:39:00', 2, N'SUCCESS'),
    (40, 40, N'CASH', N'GD2608020040', 4981500, '2026-08-02 14:40:00', 3, N'SUCCESS'),
    (41, 41, N'GATEWAY', N'GD2608030041', 5370000, '2026-08-03 15:41:00', 2, N'SUCCESS'),
    (42, 42, N'CASH', N'GD2608040042', 3835000, '2026-08-04 10:42:00', 3, N'SUCCESS'),
    (43, 43, N'BANK_TRANSFER', N'GD2608050043', 3760000, '2026-08-05 11:43:00', 2, N'SUCCESS'),
    (44, 44, N'QR_CODE', N'GD2608020044', 3875000, '2026-08-02 12:44:00', 2, N'SUCCESS'),
    (45, 45, N'QR_CODE', N'GD2608030045', 3714500, '2026-08-03 13:45:00', 2, N'SUCCESS'),
    (46, 46, N'BANK_TRANSFER', N'GD2608040046', 4871000, '2026-08-04 14:46:00', 2, N'SUCCESS'),
    (47, 47, N'CASH', N'GD2608050047', 5018500, '2026-08-05 15:47:00', 3, N'SUCCESS'),
    (48, 48, N'GATEWAY', N'GD2608020048', 3133500, '2026-08-02 10:48:00', 2, N'SUCCESS'),
    (49, 49, N'CASH', N'GD2608030049', 2223694, '2026-08-03 11:49:00', 3, N'SUCCESS'),
    (50, 50, N'BANK_TRANSFER', N'GD2608040050', 3369500, '2026-08-04 12:00:00', 2, N'SUCCESS'),
    (51, 51, N'QR_CODE', N'GD2608050051', 3109500, '2026-08-05 13:01:00', 2, N'SUCCESS'),
    (52, 52, N'QR_CODE', N'GD2608020052', 4145000, '2026-08-02 14:02:00', 2, N'SUCCESS'),
    (53, 53, N'BANK_TRANSFER', N'GD2608030053', 3119000, '2026-08-03 15:03:00', 2, N'SUCCESS'),
    (54, 54, N'CASH', N'GD2608040054', 3257000, '2026-08-04 10:04:00', 3, N'SUCCESS'),
    (55, 55, N'GATEWAY', N'GD2608050055', 4005500, '2026-08-05 11:05:00', 2, N'SUCCESS'),
    (56, 56, N'CASH', N'GD2609020056', 3495500, '2026-09-02 12:06:00', 3, N'SUCCESS'),
    (57, 57, N'BANK_TRANSFER', N'GD2609030057', 3660500, '2026-09-03 13:07:00', 2, N'SUCCESS'),
    (58, 58, N'QR_CODE', N'GD2609040058', 3550000, '2026-09-04 14:08:00', 2, N'SUCCESS'),
    (59, 59, N'QR_CODE', N'GD2609050059', 3475000, '2026-09-05 15:09:00', 2, N'SUCCESS'),
    (60, 60, N'BANK_TRANSFER', N'GD2609020060', 4836500, '2026-09-02 10:10:00', 2, N'SUCCESS'),
    (61, 61, N'CASH', N'GD2609090061', 4422000, '2026-09-09 14:20:00', 3, N'SUCCESS'),
    (62, 62, N'GATEWAY', N'GD2609040062', 5528500, '2026-09-04 12:12:00', 2, N'SUCCESS'),
    (63, 63, N'CASH', N'GD2609050063', 3699000, '2026-09-05 13:13:00', 3, N'SUCCESS'),
    (64, 64, N'BANK_TRANSFER', N'GD2609020064', 2074323, '2026-09-02 14:14:00', 2, N'SUCCESS'),
    (65, 65, N'QR_CODE', N'GD2609030065', 3693500, '2026-09-03 15:15:00', 2, N'SUCCESS'),
    (66, 66, N'QR_CODE', N'GD2609040066', 3708500, '2026-09-04 10:16:00', 2, N'SUCCESS'),
    (67, 67, N'BANK_TRANSFER', N'GD2609050067', 4513500, '2026-09-05 11:17:00', 2, N'SUCCESS'),
    (68, 68, N'CASH', N'GD2609020068', 4739000, '2026-09-02 12:18:00', 3, N'SUCCESS'),
    (69, 69, N'GATEWAY', N'GD2609030069', 5435500, '2026-09-03 13:19:00', 2, N'SUCCESS'),
    (70, 70, N'CASH', N'GD2609040070', 3872500, '2026-09-04 14:20:00', 3, N'SUCCESS'),
    (71, 71, N'BANK_TRANSFER', N'GD2609050071', 3801000, '2026-09-05 15:21:00', 2, N'SUCCESS'),
    (72, 72, N'QR_CODE', N'GD2609020072', 3727000, '2026-09-02 10:22:00', 2, N'SUCCESS'),
    (73, 73, N'QR_CODE', N'GD2609030073', 3752000, '2026-09-03 11:23:00', 2, N'SUCCESS'),
    (74, 74, N'BANK_TRANSFER', N'GD2609040074', 4950500, '2026-09-04 12:24:00', 2, N'SUCCESS'),
    (75, 75, N'CASH', N'GD2609050075', 4776000, '2026-09-05 13:25:00', 3, N'SUCCESS'),
    (76, 76, N'GATEWAY', N'GD2609020076', 3167500, '2026-09-02 14:26:00', 2, N'SUCCESS'),
    (77, 77, N'CASH', N'GD2609030077', 3125500, '2026-09-03 15:27:00', 3, N'SUCCESS'),
    (78, 78, N'BANK_TRANSFER', N'GD2609040078', 3235500, '2026-09-04 10:28:00', 2, N'SUCCESS'),
    (79, 79, N'QR_CODE', N'GD2609050079', 3143500, '2026-09-05 11:29:00', 2, N'SUCCESS'),
    (80, 80, N'QR_CODE', N'GD2609020080', 4207000, '2026-09-02 12:30:00', 2, N'SUCCESS'),
    (81, 81, N'BANK_TRANSFER', N'GD2609030081', 3213000, '2026-09-03 13:31:00', 2, N'SUCCESS'),
    (82, 82, N'CASH', N'GD2609040082', 3119500, '2026-09-04 14:32:00', 3, N'SUCCESS'),
    (83, 83, N'GATEWAY', N'GD2609050083', 3189000, '2026-09-05 15:33:00', 2, N'SUCCESS'),
    (84, 84, N'CASH', N'GD2610020084', 3477000, '2026-10-02 10:34:00', 3, N'SUCCESS'),
    (85, 85, N'BANK_TRANSFER', N'GD2610030085', 3635000, '2026-10-03 11:35:00', 2, N'SUCCESS'),
    (86, 86, N'QR_CODE', N'GD2610040086', 3618500, '2026-10-04 12:36:00', 2, N'SUCCESS'),
    (87, 87, N'QR_CODE', N'GD2610050087', 3456500, '2026-10-05 13:37:00', 2, N'SUCCESS'),
    (88, 88, N'BANK_TRANSFER', N'GD2610020088', 4517000, '2026-10-02 14:38:00', 2, N'SUCCESS'),
    (89, 89, N'CASH', N'GD2610030089', 4407000, '2026-10-03 15:39:00', 3, N'SUCCESS'),
    (90, 90, N'GATEWAY', N'GD2610040090', 5240500, '2026-10-04 10:40:00', 2, N'SUCCESS'),
    (91, 91, N'CASH', N'GD2610090091', 3680500, '2026-10-09 14:20:00', 3, N'SUCCESS'),
    (92, 92, N'BANK_TRANSFER', N'GD2610020092', 3434000, '2026-10-02 12:42:00', 2, N'SUCCESS'),
    (93, 93, N'QR_CODE', N'GD2610030093', 3682000, '2026-10-03 13:43:00', 2, N'SUCCESS'),
    (94, 94, N'QR_CODE', N'GD2610040094', 4705000, '2026-10-04 14:44:00', 2, N'SUCCESS'),
    (95, 95, N'BANK_TRANSFER', N'GD2610050095', 4194000, '2026-10-05 15:45:00', 2, N'SUCCESS'),
    (96, 97, N'GATEWAY', N'GD2610030097', 5147500, '2026-10-03 11:47:00', 2, N'SUCCESS'),
    (97, 98, N'CASH', N'GD2610040098', 3854000, '2026-10-04 12:48:00', 3, N'SUCCESS'),
    (98, 99, N'BANK_TRANSFER', N'GD2610050099', 3607500, '2026-10-05 13:49:00', 2, N'SUCCESS'),
    (99, 100, N'QR_CODE', N'GD2610020100', 3715500, '2026-10-02 14:00:00', 2, N'SUCCESS'),
    (100, 102, N'BANK_TRANSFER', N'GD2610040102', 4627500, '2026-10-04 10:02:00', 2, N'SUCCESS'),
    (101, 103, N'CASH', N'GD2610050103', 4761000, '2026-10-05 11:03:00', 3, N'SUCCESS'),
    (102, 104, N'GATEWAY', N'GD2610020104', 5553500, '2026-10-02 12:04:00', 2, N'SUCCESS'),
    (103, 105, N'CASH', N'GD2610030105', 3149000, '2026-10-03 13:05:00', 3, N'SUCCESS'),
    (104, 106, N'BANK_TRANSFER', N'GD2610040106', 2949500, '2026-10-04 14:06:00', 2, N'SUCCESS'),
    (105, 107, N'QR_CODE', N'GD2610050107', 3224000, '2026-10-05 15:07:00', 2, N'SUCCESS'),
    (106, 108, N'QR_CODE', N'GD2610020108', 3936500, '2026-10-02 10:08:00', 2, N'SUCCESS'),
    (107, 109, N'BANK_TRANSFER', N'GD2610030109', 2203667, '2026-10-03 11:09:00', 2, N'SUCCESS'),
    (108, 110, N'CASH', N'GD2610040110', 3187500, '2026-10-04 12:10:00', 3, N'SUCCESS'),
    (109, 111, N'GATEWAY', N'GD2610050111', 3111500, '2026-10-05 13:11:00', 2, N'SUCCESS'),
    (110, 112, N'CASH', N'GD2610020112', 3013000, '2026-10-02 14:12:00', 3, N'SUCCESS'),
    (111, 113, N'BANK_TRANSFER', N'GD2611030113', 3509200, '2026-11-03 15:13:00', 2, N'SUCCESS'),
    (112, 114, N'CASH', N'GD2611030114', 3294600, '2026-11-03 10:00:00', 3, N'SUCCESS'),
    (113, 115, N'QR_CODE', N'GD2611050115', 3651200, '2026-11-05 11:15:00', 2, N'SUCCESS'),
    (114, 116, N'BANK_TRANSFER', N'GD2611020116', 3416600, '2026-11-02 12:16:00', 2, N'SUCCESS'),
    (115, 117, N'BANK_TRANSFER', N'GD2611020117R', 4576400, '2026-11-02 09:40:00', 2, N'REVERSED'),
    (116, 117, N'CASH', N'GD2611030117', 4576400, '2026-11-03 15:10:00', 3, N'SUCCESS'),
    (117, 118, N'GATEWAY', N'GD2611040118', 4560800, '2026-11-04 14:18:00', 2, N'SUCCESS'),
    (118, 120, N'BANK_TRANSFER', N'GD2611020120', 3713000, '2026-11-02 10:20:00', 2, N'SUCCESS'),
    (119, 121, N'BANK_TRANSFER', N'GD2611030121A', 880000, '2026-11-03 09:30:00', 2, N'SUCCESS'),
    (120, 121, N'CASH', N'GD2611060121B', 890000, '2026-11-06 16:00:00', 3, N'SUCCESS'),
    (121, 122, N'QR_CODE', N'GD2611150122', 3715000, '2026-11-15 14:20:00', 2, N'SUCCESS'),
    (122, 123, N'BANK_TRANSFER', N'GD2611050123', 3800400, '2026-11-05 13:23:00', 2, N'SUCCESS'),
    (123, 124, N'CASH', N'GD2611020124', 4254000, '2026-11-02 14:24:00', 3, N'SUCCESS'),
    (124, 126, N'QR_CODE', N'GD2611260126F', 3886800, '2026-11-26 20:15:00', 2, N'PENDING'),
    (125, 127, N'BANK_TRANSFER', N'GD2611050127', 3287303, '2026-11-05 11:27:00', 2, N'SUCCESS'),
    (126, 128, N'QR_CODE', N'GD2611020128', 3745000, '2026-11-02 12:28:00', 2, N'SUCCESS'),
    (127, 130, N'BANK_TRANSFER', N'GD2611040130', 4691600, '2026-11-04 14:30:00', 2, N'SUCCESS'),
    (128, 131, N'CASH', N'GD2611050131', 5592000, '2026-11-05 15:31:00', 3, N'SUCCESS'),
    (129, 132, N'BANK_TRANSFER', N'GD2611030132A', 1330000, '2026-11-03 09:30:00', 2, N'SUCCESS'),
    (130, 132, N'CASH', N'GD2611060132B', 1340000, '2026-11-06 16:00:00', 3, N'SUCCESS'),
    (131, 133, N'CASH', N'GD2611110133', 3585000, '2026-11-11 14:20:00', 3, N'SUCCESS'),
    (132, 134, N'BANK_TRANSFER', N'GD2611040134', 3081800, '2026-11-04 12:34:00', 2, N'SUCCESS'),
    (133, 135, N'QR_CODE', N'GD2611050135', 3260800, '2026-11-05 13:35:00', 2, N'SUCCESS'),
    (134, 136, N'QR_CODE', N'GD2611020136', 3995200, '2026-11-02 14:36:00', 2, N'SUCCESS'),
    (135, 138, N'CASH', N'GD2611040138', 3078600, '2026-11-04 10:38:00', 3, N'SUCCESS'),
    (136, 139, N'GATEWAY', N'GD2611050139', 3239800, '2026-11-05 11:39:00', 2, N'SUCCESS'),
    (137, 141, N'BANK_TRANSFER', N'GD2611080141A', 1010000, '2026-11-08 09:30:00', 2, N'SUCCESS'),
    (138, 141, N'CASH', N'GD2611110141B', 1010000, '2026-11-11 16:00:00', 3, N'SUCCESS'),
    (139, 142, N'QR_CODE', N'GD2611270142', 2754800, '2026-11-27 08:15:00', 2, N'SUCCESS'),
    (140, 143, N'QR_CODE', N'GD2611270143', 3088600, '2026-11-27 08:15:00', 2, N'SUCCESS'),
    (141, 144, N'BANK_TRANSFER', N'GD2611270144', 3127000, '2026-11-27 10:44:00', 2, N'SUCCESS'),
    (142, 145, N'BANK_TRANSFER', N'GD2611270145A', 1000000, '2026-11-27 08:15:00', 2, N'SUCCESS'),
    (143, 145, N'CASH', N'GD2611270145B', 1000000, '2026-11-27 08:15:00', 3, N'SUCCESS');
    SET IDENTITY_INSERT [payment_transactions] OFF;
    -- receipt_vouchers: 177 dòng
    SET IDENTITY_INSERT [receipt_vouchers] ON;
    INSERT INTO [receipt_vouchers] ([voucher_id], [voucher_code], [transaction_id], [contract_id], [voucher_type], [amount], [note], [created_at]) VALUES
    (1, N'PT-20260703-0001', 1, NULL, N'MONTHLY_RENT', 3495000, N'Thu tiền phòng H101 tháng 06/2026', '2026-07-03 11:01:00'),
    (2, N'PT-20260704-0001', 2, NULL, N'MONTHLY_RENT', 3568000, N'Thu tiền phòng H102 tháng 06/2026', '2026-07-04 12:02:00'),
    (3, N'PT-20260705-0001', 3, NULL, N'MONTHLY_RENT', 3549500, N'Thu tiền phòng H103 tháng 06/2026', '2026-07-05 13:03:00'),
    (4, N'PT-20260702-0001', 4, NULL, N'MONTHLY_RENT', 3564500, N'Thu tiền phòng H104 tháng 06/2026', '2026-07-02 14:04:00'),
    (5, N'PT-20260703-0002', 5, NULL, N'MONTHLY_RENT', 4563000, N'Thu tiền phòng H105 tháng 06/2026', '2026-07-03 15:05:00'),
    (6, N'PT-20260704-0002', 6, NULL, N'MONTHLY_RENT', 4553500, N'Thu tiền phòng H106 tháng 06/2026', '2026-07-04 10:06:00'),
    (7, N'PT-20260705-0002', 7, NULL, N'MONTHLY_RENT', 5399500, N'Thu tiền phòng H108 tháng 06/2026', '2026-07-05 11:07:00'),
    (8, N'PT-20260702-0002', 8, NULL, N'MONTHLY_RENT', 3698500, N'Thu tiền phòng H201 tháng 06/2026', '2026-07-02 12:08:00'),
    (9, N'PT-20260703-0003', 9, NULL, N'MONTHLY_RENT', 3671500, N'Thu tiền phòng H202 tháng 06/2026', '2026-07-03 13:09:00'),
    (10, N'PT-20260704-0003', 10, NULL, N'MONTHLY_RENT', 3693000, N'Thu tiền phòng H203 tháng 06/2026', '2026-07-04 14:10:00'),
    (11, N'PT-20260705-0003', 11, NULL, N'MONTHLY_RENT', 3798000, N'Thu tiền phòng H204 tháng 06/2026', '2026-07-05 15:11:00'),
    (12, N'PT-20260702-0003', 12, NULL, N'MONTHLY_RENT', 4240000, N'Thu tiền phòng H205 tháng 06/2026', '2026-07-02 10:12:00'),
    (13, N'PT-20260703-0004', 13, NULL, N'MONTHLY_RENT', 4870500, N'Thu tiền phòng H206 tháng 06/2026', '2026-07-03 11:13:00'),
    (14, N'PT-20260704-0004', 14, NULL, N'MONTHLY_RENT', 5276500, N'Thu tiền phòng H208 tháng 06/2026', '2026-07-04 12:14:00'),
    (15, N'PT-20260705-0004', 15, NULL, N'MONTHLY_RENT', 3705000, N'Thu tiền phòng H302 tháng 06/2026', '2026-07-05 13:15:00'),
    (16, N'PT-20260702-0004', 16, NULL, N'MONTHLY_RENT', 3730000, N'Thu tiền phòng H303 tháng 06/2026', '2026-07-02 14:16:00'),
    (17, N'PT-20260703-0005', 17, NULL, N'MONTHLY_RENT', 3841500, N'Thu tiền phòng H304 tháng 06/2026', '2026-07-03 15:17:00'),
    (18, N'PT-20260704-0005', 18, NULL, N'MONTHLY_RENT', 4677000, N'Thu tiền phòng H305 tháng 06/2026', '2026-07-04 10:18:00'),
    (19, N'PT-20260705-0005', 19, NULL, N'MONTHLY_RENT', 2739167, N'Thu tiền phòng H306 tháng 06/2026', '2026-07-05 11:19:00'),
    (20, N'PT-20260702-0005', 20, NULL, N'MONTHLY_RENT', 3160000, N'Thu tiền phòng B101 tháng 06/2026', '2026-07-02 12:20:00'),
    (21, N'PT-20260703-0006', 21, NULL, N'MONTHLY_RENT', 3103500, N'Thu tiền phòng B102 tháng 06/2026', '2026-07-03 13:21:00'),
    (22, N'PT-20260704-0006', 22, NULL, N'MONTHLY_RENT', 3231500, N'Thu tiền phòng B103 tháng 06/2026', '2026-07-04 14:22:00'),
    (23, N'PT-20260705-0006', 23, NULL, N'MONTHLY_RENT', 3226000, N'Thu tiền phòng B104 tháng 06/2026', '2026-07-05 15:23:00'),
    (24, N'PT-20260702-0006', 24, NULL, N'MONTHLY_RENT', 3968500, N'Thu tiền phòng B105 tháng 06/2026', '2026-07-02 10:24:00'),
    (25, N'PT-20260703-0007', 25, NULL, N'MONTHLY_RENT', 2981000, N'Thu tiền phòng B201 tháng 06/2026', '2026-07-03 11:25:00'),
    (26, N'PT-20260704-0007', 26, NULL, N'MONTHLY_RENT', 3205500, N'Thu tiền phòng B202 tháng 06/2026', '2026-07-04 12:26:00'),
    (27, N'PT-20260705-0007', 27, NULL, N'MONTHLY_RENT', 4178000, N'Thu tiền phòng B206 tháng 06/2026', '2026-07-05 13:27:00'),
    (28, N'PT-20260802-0001', 28, NULL, N'MONTHLY_RENT', 3454500, N'Thu tiền phòng H101 tháng 07/2026', '2026-08-02 14:28:00'),
    (29, N'PT-20260803-0001', 29, NULL, N'MONTHLY_RENT', 3623000, N'Thu tiền phòng H102 tháng 07/2026', '2026-08-03 15:29:00'),
    (30, N'PT-20260804-0001', 30, NULL, N'MONTHLY_RENT', 3698000, N'Thu tiền phòng H103 tháng 07/2026', '2026-08-04 10:30:00'),
    (31, N'PT-20260805-0001', 31, NULL, N'MONTHLY_RENT', 3434000, N'Thu tiền phòng H104 tháng 07/2026', '2026-08-05 11:31:00'),
    (32, N'PT-20260802-0002', 32, NULL, N'MONTHLY_RENT', 4757000, N'Thu tiền phòng H105 tháng 07/2026', '2026-08-02 12:32:00'),
    (33, N'PT-20260803-0002', 33, NULL, N'MONTHLY_RENT', 4664500, N'Thu tiền phòng H106 tháng 07/2026', '2026-08-03 13:33:00'),
    (34, N'PT-20260804-0002', 34, NULL, N'MONTHLY_RENT', 5463000, N'Thu tiền phòng H108 tháng 07/2026', '2026-08-04 14:34:00'),
    (35, N'PT-20260805-0002', 35, NULL, N'MONTHLY_RENT', 3658000, N'Thu tiền phòng H201 tháng 07/2026', '2026-08-05 15:35:00'),
    (36, N'PT-20260802-0003', 36, NULL, N'MONTHLY_RENT', 3726500, N'Thu tiền phòng H202 tháng 07/2026', '2026-08-02 10:36:00'),
    (37, N'PT-20260803-0003', 37, NULL, N'MONTHLY_RENT', 3841500, N'Thu tiền phòng H203 tháng 07/2026', '2026-08-03 11:37:00'),
    (38, N'PT-20260804-0003', 38, NULL, N'MONTHLY_RENT', 3671000, N'Thu tiền phòng H204 tháng 07/2026', '2026-08-04 12:38:00'),
    (39, N'PT-20260805-0003', 39, NULL, N'MONTHLY_RENT', 4434000, N'Thu tiền phòng H205 tháng 07/2026', '2026-08-05 13:39:00'),
    (40, N'PT-20260802-0004', 40, NULL, N'MONTHLY_RENT', 4981500, N'Thu tiền phòng H206 tháng 07/2026', '2026-08-02 14:40:00'),
    (41, N'PT-20260803-0004', 41, NULL, N'MONTHLY_RENT', 5370000, N'Thu tiền phòng H208 tháng 07/2026', '2026-08-03 15:41:00'),
    (42, N'PT-20260804-0004', 42, NULL, N'MONTHLY_RENT', 3835000, N'Thu tiền phòng H301 tháng 07/2026', '2026-08-04 10:42:00'),
    (43, N'PT-20260805-0004', 43, NULL, N'MONTHLY_RENT', 3760000, N'Thu tiền phòng H302 tháng 07/2026', '2026-08-05 11:43:00'),
    (44, N'PT-20260802-0005', 44, NULL, N'MONTHLY_RENT', 3875000, N'Thu tiền phòng H303 tháng 07/2026', '2026-08-02 12:44:00'),
    (45, N'PT-20260803-0005', 45, NULL, N'MONTHLY_RENT', 3714500, N'Thu tiền phòng H304 tháng 07/2026', '2026-08-03 13:45:00'),
    (46, N'PT-20260804-0005', 46, NULL, N'MONTHLY_RENT', 4871000, N'Thu tiền phòng H305 tháng 07/2026', '2026-08-04 14:46:00'),
    (47, N'PT-20260805-0005', 47, NULL, N'MONTHLY_RENT', 5018500, N'Thu tiền phòng H306 tháng 07/2026', '2026-08-05 15:47:00'),
    (48, N'PT-20260802-0006', 48, NULL, N'MONTHLY_RENT', 3133500, N'Thu tiền phòng B101 tháng 07/2026', '2026-08-02 10:48:00'),
    (49, N'PT-20260803-0006', 49, NULL, N'MONTHLY_RENT', 2223694, N'Thu tiền phòng B102 tháng 07/2026', '2026-08-03 11:49:00'),
    (50, N'PT-20260804-0006', 50, NULL, N'MONTHLY_RENT', 3369500, N'Thu tiền phòng B103 tháng 07/2026', '2026-08-04 12:00:00'),
    (51, N'PT-20260805-0006', 51, NULL, N'MONTHLY_RENT', 3109500, N'Thu tiền phòng B104 tháng 07/2026', '2026-08-05 13:01:00'),
    (52, N'PT-20260802-0007', 52, NULL, N'MONTHLY_RENT', 4145000, N'Thu tiền phòng B105 tháng 07/2026', '2026-08-02 14:02:00'),
    (53, N'PT-20260803-0007', 53, NULL, N'MONTHLY_RENT', 3119000, N'Thu tiền phòng B201 tháng 07/2026', '2026-08-03 15:03:00'),
    (54, N'PT-20260804-0007', 54, NULL, N'MONTHLY_RENT', 3257000, N'Thu tiền phòng B202 tháng 07/2026', '2026-08-04 10:04:00'),
    (55, N'PT-20260805-0007', 55, NULL, N'MONTHLY_RENT', 4005500, N'Thu tiền phòng B206 tháng 07/2026', '2026-08-05 11:05:00'),
    (56, N'PT-20260902-0001', 56, NULL, N'MONTHLY_RENT', 3495500, N'Thu tiền phòng H101 tháng 08/2026', '2026-09-02 12:06:00'),
    (57, N'PT-20260903-0001', 57, NULL, N'MONTHLY_RENT', 3660500, N'Thu tiền phòng H102 tháng 08/2026', '2026-09-03 13:07:00'),
    (58, N'PT-20260904-0001', 58, NULL, N'MONTHLY_RENT', 3550000, N'Thu tiền phòng H103 tháng 08/2026', '2026-09-04 14:08:00'),
    (59, N'PT-20260905-0001', 59, NULL, N'MONTHLY_RENT', 3475000, N'Thu tiền phòng H104 tháng 08/2026', '2026-09-05 15:09:00'),
    (60, N'PT-20260902-0002', 60, NULL, N'MONTHLY_RENT', 4836500, N'Thu tiền phòng H105 tháng 08/2026', '2026-09-02 10:10:00'),
    (61, N'PT-20260909-0001', 61, NULL, N'MONTHLY_RENT', 4422000, N'Thu tiền phòng H106 tháng 08/2026', '2026-09-09 14:20:00'),
    (62, N'PT-20260904-0002', 62, NULL, N'MONTHLY_RENT', 5528500, N'Thu tiền phòng H108 tháng 08/2026', '2026-09-04 12:12:00'),
    (63, N'PT-20260905-0002', 63, NULL, N'MONTHLY_RENT', 3699000, N'Thu tiền phòng H201 tháng 08/2026', '2026-09-05 13:13:00'),
    (64, N'PT-20260902-0003', 64, NULL, N'MONTHLY_RENT', 2074323, N'Thu tiền phòng H202 tháng 08/2026', '2026-09-02 14:14:00'),
    (65, N'PT-20260903-0002', 65, NULL, N'MONTHLY_RENT', 3693500, N'Thu tiền phòng H203 tháng 08/2026', '2026-09-03 15:15:00'),
    (66, N'PT-20260904-0003', 66, NULL, N'MONTHLY_RENT', 3708500, N'Thu tiền phòng H204 tháng 08/2026', '2026-09-04 10:16:00'),
    (67, N'PT-20260905-0003', 67, NULL, N'MONTHLY_RENT', 4513500, N'Thu tiền phòng H205 tháng 08/2026', '2026-09-05 11:17:00'),
    (68, N'PT-20260902-0004', 68, NULL, N'MONTHLY_RENT', 4739000, N'Thu tiền phòng H206 tháng 08/2026', '2026-09-02 12:18:00'),
    (69, N'PT-20260903-0003', 69, NULL, N'MONTHLY_RENT', 5435500, N'Thu tiền phòng H208 tháng 08/2026', '2026-09-03 13:19:00'),
    (70, N'PT-20260904-0004', 70, NULL, N'MONTHLY_RENT', 3872500, N'Thu tiền phòng H301 tháng 08/2026', '2026-09-04 14:20:00'),
    (71, N'PT-20260905-0004', 71, NULL, N'MONTHLY_RENT', 3801000, N'Thu tiền phòng H302 tháng 08/2026', '2026-09-05 15:21:00'),
    (72, N'PT-20260902-0005', 72, NULL, N'MONTHLY_RENT', 3727000, N'Thu tiền phòng H303 tháng 08/2026', '2026-09-02 10:22:00'),
    (73, N'PT-20260903-0004', 73, NULL, N'MONTHLY_RENT', 3752000, N'Thu tiền phòng H304 tháng 08/2026', '2026-09-03 11:23:00'),
    (74, N'PT-20260904-0005', 74, NULL, N'MONTHLY_RENT', 4950500, N'Thu tiền phòng H305 tháng 08/2026', '2026-09-04 12:24:00'),
    (75, N'PT-20260905-0005', 75, NULL, N'MONTHLY_RENT', 4776000, N'Thu tiền phòng H306 tháng 08/2026', '2026-09-05 13:25:00'),
    (76, N'PT-20260902-0006', 76, NULL, N'MONTHLY_RENT', 3167500, N'Thu tiền phòng B101 tháng 08/2026', '2026-09-02 14:26:00'),
    (77, N'PT-20260903-0005', 77, NULL, N'MONTHLY_RENT', 3125500, N'Thu tiền phòng B102 tháng 08/2026', '2026-09-03 15:27:00'),
    (78, N'PT-20260904-0006', 78, NULL, N'MONTHLY_RENT', 3235500, N'Thu tiền phòng B103 tháng 08/2026', '2026-09-04 10:28:00'),
    (79, N'PT-20260905-0006', 79, NULL, N'MONTHLY_RENT', 3143500, N'Thu tiền phòng B104 tháng 08/2026', '2026-09-05 11:29:00'),
    (80, N'PT-20260902-0007', 80, NULL, N'MONTHLY_RENT', 4207000, N'Thu tiền phòng B105 tháng 08/2026', '2026-09-02 12:30:00'),
    (81, N'PT-20260903-0006', 81, NULL, N'MONTHLY_RENT', 3213000, N'Thu tiền phòng B201 tháng 08/2026', '2026-09-03 13:31:00'),
    (82, N'PT-20260904-0007', 82, NULL, N'MONTHLY_RENT', 3119500, N'Thu tiền phòng B202 tháng 08/2026', '2026-09-04 14:32:00'),
    (83, N'PT-20260905-0007', 83, NULL, N'MONTHLY_RENT', 3189000, N'Thu tiền phòng B204 tháng 08/2026', '2026-09-05 15:33:00'),
    (84, N'PT-20261002-0001', 84, NULL, N'MONTHLY_RENT', 3477000, N'Thu tiền phòng H101 tháng 09/2026', '2026-10-02 10:34:00'),
    (85, N'PT-20261003-0001', 85, NULL, N'MONTHLY_RENT', 3635000, N'Thu tiền phòng H102 tháng 09/2026', '2026-10-03 11:35:00'),
    (86, N'PT-20261004-0001', 86, NULL, N'MONTHLY_RENT', 3618500, N'Thu tiền phòng H103 tháng 09/2026', '2026-10-04 12:36:00'),
    (87, N'PT-20261005-0001', 87, NULL, N'MONTHLY_RENT', 3456500, N'Thu tiền phòng H104 tháng 09/2026', '2026-10-05 13:37:00'),
    (88, N'PT-20261002-0002', 88, NULL, N'MONTHLY_RENT', 4517000, N'Thu tiền phòng H105 tháng 09/2026', '2026-10-02 14:38:00'),
    (89, N'PT-20261003-0002', 89, NULL, N'MONTHLY_RENT', 4407000, N'Thu tiền phòng H106 tháng 09/2026', '2026-10-03 15:39:00'),
    (90, N'PT-20261004-0002', 90, NULL, N'MONTHLY_RENT', 5240500, N'Thu tiền phòng H108 tháng 09/2026', '2026-10-04 10:40:00'),
    (91, N'PT-20261009-0001', 91, NULL, N'MONTHLY_RENT', 3680500, N'Thu tiền phòng H201 tháng 09/2026', '2026-10-09 14:20:00'),
    (92, N'PT-20261002-0003', 92, NULL, N'MONTHLY_RENT', 3434000, N'Thu tiền phòng H202 tháng 09/2026', '2026-10-02 12:42:00'),
    (93, N'PT-20261003-0003', 93, NULL, N'MONTHLY_RENT', 3682000, N'Thu tiền phòng H203 tháng 09/2026', '2026-10-03 13:43:00'),
    (94, N'PT-20261004-0003', 94, NULL, N'MONTHLY_RENT', 4705000, N'Thu tiền phòng H204 tháng 09/2026', '2026-10-04 14:44:00'),
    (95, N'PT-20261005-0002', 95, NULL, N'MONTHLY_RENT', 4194000, N'Thu tiền phòng H205 tháng 09/2026', '2026-10-05 15:45:00'),
    (96, N'PT-20261003-0004', 96, NULL, N'MONTHLY_RENT', 5147500, N'Thu tiền phòng H208 tháng 09/2026', '2026-10-03 11:47:00'),
    (97, N'PT-20261004-0004', 97, NULL, N'MONTHLY_RENT', 3854000, N'Thu tiền phòng H301 tháng 09/2026', '2026-10-04 12:48:00'),
    (98, N'PT-20261005-0003', 98, NULL, N'MONTHLY_RENT', 3607500, N'Thu tiền phòng H302 tháng 09/2026', '2026-10-05 13:49:00'),
    (99, N'PT-20261002-0004', 99, NULL, N'MONTHLY_RENT', 3715500, N'Thu tiền phòng H303 tháng 09/2026', '2026-10-02 14:00:00'),
    (100, N'PT-20261004-0005', 100, NULL, N'MONTHLY_RENT', 4627500, N'Thu tiền phòng H305 tháng 09/2026', '2026-10-04 10:02:00'),
    (101, N'PT-20261005-0004', 101, NULL, N'MONTHLY_RENT', 4761000, N'Thu tiền phòng H306 tháng 09/2026', '2026-10-05 11:03:00'),
    (102, N'PT-20261002-0005', 102, NULL, N'MONTHLY_RENT', 5553500, N'Thu tiền phòng H307 tháng 09/2026', '2026-10-02 12:04:00'),
    (103, N'PT-20261003-0005', 103, NULL, N'MONTHLY_RENT', 3149000, N'Thu tiền phòng B101 tháng 09/2026', '2026-10-03 13:05:00'),
    (104, N'PT-20261004-0006', 104, NULL, N'MONTHLY_RENT', 2949500, N'Thu tiền phòng B102 tháng 09/2026', '2026-10-04 14:06:00'),
    (105, N'PT-20261005-0005', 105, NULL, N'MONTHLY_RENT', 3224000, N'Thu tiền phòng B103 tháng 09/2026', '2026-10-05 15:07:00'),
    (106, N'PT-20261002-0006', 106, NULL, N'MONTHLY_RENT', 3936500, N'Thu tiền phòng B105 tháng 09/2026', '2026-10-02 10:08:00'),
    (107, N'PT-20261003-0006', 107, NULL, N'MONTHLY_RENT', 2203667, N'Thu tiền phòng B106 tháng 09/2026', '2026-10-03 11:09:00'),
    (108, N'PT-20261004-0007', 108, NULL, N'MONTHLY_RENT', 3187500, N'Thu tiền phòng B201 tháng 09/2026', '2026-10-04 12:10:00'),
    (109, N'PT-20261005-0006', 109, NULL, N'MONTHLY_RENT', 3111500, N'Thu tiền phòng B202 tháng 09/2026', '2026-10-05 13:11:00'),
    (110, N'PT-20261002-0007', 110, NULL, N'MONTHLY_RENT', 3013000, N'Thu tiền phòng B204 tháng 09/2026', '2026-10-02 14:12:00'),
    (111, N'PT-20261103-0001', 111, NULL, N'MONTHLY_RENT', 3509200, N'Thu tiền phòng H101 tháng 10/2026', '2026-11-03 15:13:00'),
    (112, N'PT-20261103-0002', 112, NULL, N'MONTHLY_RENT', 3294600, N'Thu tiền phòng H102 tháng 10/2026', '2026-11-03 10:00:00'),
    (113, N'PT-20261105-0001', 113, NULL, N'MONTHLY_RENT', 3651200, N'Thu tiền phòng H103 tháng 10/2026', '2026-11-05 11:15:00'),
    (114, N'PT-20261102-0001', 114, NULL, N'MONTHLY_RENT', 3416600, N'Thu tiền phòng H104 tháng 10/2026', '2026-11-02 12:16:00'),
    (115, N'PT-20261103-0003', 116, NULL, N'MONTHLY_RENT', 4576400, N'Thu tiền phòng H105 tháng 10/2026', '2026-11-03 15:10:00'),
    (116, N'PT-20261104-0001', 117, NULL, N'MONTHLY_RENT', 4560800, N'Thu tiền phòng H106 tháng 10/2026', '2026-11-04 14:18:00'),
    (117, N'PT-20261102-0002', 118, NULL, N'MONTHLY_RENT', 3713000, N'Thu tiền phòng H201 tháng 10/2026', '2026-11-02 10:20:00'),
    (118, N'PT-20261103-0004', 119, NULL, N'MONTHLY_RENT', 880000, N'Thu tiền phòng H202 tháng 10/2026', '2026-11-03 09:30:00'),
    (119, N'PT-20261106-0001', 120, NULL, N'MONTHLY_RENT', 890000, N'Thu tiền phòng H202 tháng 10/2026', '2026-11-06 16:00:00'),
    (120, N'PT-20261115-0001', 121, NULL, N'MONTHLY_RENT', 3715000, N'Thu tiền phòng H203 tháng 10/2026', '2026-11-15 14:20:00'),
    (121, N'PT-20261105-0002', 122, NULL, N'MONTHLY_RENT', 3800400, N'Thu tiền phòng H204 tháng 10/2026', '2026-11-05 13:23:00'),
    (122, N'PT-20261102-0003', 123, NULL, N'MONTHLY_RENT', 4254000, N'Thu tiền phòng H205 tháng 10/2026', '2026-11-02 14:24:00'),
    (123, N'PT-20261105-0003', 125, NULL, N'MONTHLY_RENT', 3287303, N'Thu tiền phòng H302 tháng 10/2026', '2026-11-05 11:27:00'),
    (124, N'PT-20261102-0004', 126, NULL, N'MONTHLY_RENT', 3745000, N'Thu tiền phòng H303 tháng 10/2026', '2026-11-02 12:28:00'),
    (125, N'PT-20261104-0002', 127, NULL, N'MONTHLY_RENT', 4691600, N'Thu tiền phòng H305 tháng 10/2026', '2026-11-04 14:30:00'),
    (126, N'PT-20261105-0004', 128, NULL, N'MONTHLY_RENT', 5592000, N'Thu tiền phòng H306 tháng 10/2026', '2026-11-05 15:31:00'),
    (127, N'PT-20261103-0005', 129, NULL, N'MONTHLY_RENT', 1330000, N'Thu tiền phòng H307 tháng 10/2026', '2026-11-03 09:30:00'),
    (128, N'PT-20261106-0002', 130, NULL, N'MONTHLY_RENT', 1340000, N'Thu tiền phòng H307 tháng 10/2026', '2026-11-06 16:00:00'),
    (129, N'PT-20261111-0001', 131, NULL, N'MONTHLY_RENT', 3585000, N'Thu tiền phòng B101 tháng 10/2026', '2026-11-11 14:20:00'),
    (130, N'PT-20261104-0003', 132, NULL, N'MONTHLY_RENT', 3081800, N'Thu tiền phòng B102 tháng 10/2026', '2026-11-04 12:34:00'),
    (131, N'PT-20261105-0005', 133, NULL, N'MONTHLY_RENT', 3260800, N'Thu tiền phòng B103 tháng 10/2026', '2026-11-05 13:35:00'),
    (132, N'PT-20261102-0005', 134, NULL, N'MONTHLY_RENT', 3995200, N'Thu tiền phòng B105 tháng 10/2026', '2026-11-02 14:36:00'),
    (133, N'PT-20261104-0004', 135, NULL, N'MONTHLY_RENT', 3078600, N'Thu tiền phòng B201 tháng 10/2026', '2026-11-04 10:38:00'),
    (134, N'PT-20261105-0006', 136, NULL, N'MONTHLY_RENT', 3239800, N'Thu tiền phòng B202 tháng 10/2026', '2026-11-05 11:39:00'),
    (135, N'PT-20261108-0001', 137, NULL, N'MONTHLY_RENT', 1010000, N'Thu tiền phòng B205 tháng 10/2026', '2026-11-08 09:30:00'),
    (136, N'PT-20261111-0002', 138, NULL, N'MONTHLY_RENT', 1010000, N'Thu tiền phòng B205 tháng 10/2026', '2026-11-11 16:00:00'),
    (137, N'PT-20261127-0001', 139, NULL, N'MONTHLY_RENT', 2754800, N'Thu tiền phòng B101 tháng 11/2026', '2026-11-27 08:15:00'),
    (138, N'PT-20261127-0002', 140, NULL, N'MONTHLY_RENT', 3088600, N'Thu tiền phòng B102 tháng 11/2026', '2026-11-27 08:15:00'),
    (139, N'PT-20261127-0003', 141, NULL, N'MONTHLY_RENT', 3127000, N'Thu tiền phòng B103 tháng 11/2026', '2026-11-27 10:44:00'),
    (140, N'PT-20261127-0004', 142, NULL, N'MONTHLY_RENT', 1000000, N'Thu tiền phòng B105 tháng 11/2026', '2026-11-27 08:15:00'),
    (141, N'PT-20261127-0005', 143, NULL, N'MONTHLY_RENT', 1000000, N'Thu tiền phòng B105 tháng 11/2026', '2026-11-27 08:15:00'),
    (142, N'PT-20251115-0001', NULL, 1, N'DEPOSIT', 2800000, N'Thu cọc hợp đồng HD20251116-H101 phòng H101', '2025-11-15 15:00:00'),
    (143, N'PT-20251210-0001', NULL, 2, N'DEPOSIT', 2800000, N'Thu cọc hợp đồng HD20251211-H102 phòng H102', '2025-12-10 15:00:00'),
    (144, N'PT-20260131-0001', NULL, 3, N'DEPOSIT', 2800000, N'Thu cọc hợp đồng HD20260201-H103 phòng H103', '2026-01-31 15:00:00'),
    (145, N'PT-20260409-0001', NULL, 4, N'DEPOSIT', 3600000, N'Thu cọc hợp đồng HD20260410-H105 phòng H105', '2026-04-09 15:00:00'),
    (146, N'PT-20250731-0001', NULL, 5, N'DEPOSIT', 3600000, N'Thu cọc hợp đồng HD20250801-H106 phòng H106', '2025-07-31 15:00:00'),
    (147, N'PT-20261102-0006', NULL, 6, N'DEPOSIT', 2150000, N'Thu cọc hợp đồng HD20261103-H107 phòng H107', '2026-11-02 15:00:00'),
    (148, N'PT-20251231-0001', NULL, 7, N'DEPOSIT', 4300000, N'Thu cọc hợp đồng HD20260101-H108 phòng H108', '2025-12-31 15:00:00'),
    (149, N'PT-20251201-0001', NULL, 8, N'DEPOSIT', 2900000, N'Thu cọc hợp đồng HD20251202-H201 phòng H201', '2025-12-01 15:00:00'),
    (150, N'PT-20260814-0001', NULL, 9, N'DEPOSIT', 2900000, N'Thu cọc hợp đồng HD20260815-H202 phòng H202', '2026-08-14 15:00:00'),
    (151, N'PT-20260430-0001', NULL, 10, N'DEPOSIT', 2900000, N'Thu cọc hợp đồng HD20260501-H203 phòng H203', '2026-04-30 15:00:00'),
    (152, N'PT-20260314-0001', NULL, 11, N'DEPOSIT', 2900000, N'Thu cọc hợp đồng HD20260315-H204 phòng H204', '2026-03-14 15:00:00'),
    (153, N'PT-20250831-0001', NULL, 12, N'DEPOSIT', 3400000, N'Thu cọc hợp đồng HD20250901-H205 phòng H205', '2025-08-31 15:00:00'),
    (154, N'PT-20260531-0001', NULL, 13, N'DEPOSIT', 4400000, N'Thu cọc hợp đồng HD20260601-H208 phòng H208', '2026-05-31 15:00:00'),
    (155, N'PT-20260630-0001', NULL, 14, N'DEPOSIT', 3000000, N'Thu cọc hợp đồng HD20260701-H301 phòng H301', '2026-06-30 15:00:00'),
    (156, N'PT-20261004-0008', NULL, 15, N'DEPOSIT', 3000000, N'Thu cọc hợp đồng HD20261005-H302 phòng H302', '2026-10-04 15:00:00'),
    (157, N'PT-20260219-0001', NULL, 16, N'DEPOSIT', 3000000, N'Thu cọc hợp đồng HD20260220-H304 phòng H304', '2026-02-19 15:00:00'),
    (158, N'PT-20251220-0001', NULL, 17, N'DEPOSIT', 3800000, N'Thu cọc hợp đồng HD20251221-H305 phòng H305', '2025-12-20 15:00:00'),
    (159, N'PT-20260614-0001', NULL, 18, N'DEPOSIT', 3800000, N'Thu cọc hợp đồng HD20260615-H306 phòng H306', '2026-06-14 15:00:00'),
    (160, N'PT-20260831-0001', NULL, 19, N'DEPOSIT', 4500000, N'Thu cọc hợp đồng HD20260901-H307 phòng H307', '2026-08-31 15:00:00'),
    (161, N'PT-20251110-0001', NULL, 20, N'DEPOSIT', 2500000, N'Thu cọc hợp đồng HD20251111-B101 phòng B101', '2025-11-10 15:00:00'),
    (162, N'PT-20260709-0001', NULL, 21, N'DEPOSIT', 2500000, N'Thu cọc hợp đồng HD20260710-B102 phòng B102', '2026-07-09 15:00:00'),
    (163, N'PT-20260228-0001', NULL, 22, N'DEPOSIT', 2500000, N'Thu cọc hợp đồng HD20260301-B103 phòng B103', '2026-02-28 15:00:00'),
    (164, N'PT-20260514-0001', NULL, 23, N'DEPOSIT', 3200000, N'Thu cọc hợp đồng HD20260515-B105 phòng B105', '2026-05-14 15:00:00'),
    (165, N'PT-20260914-0001', NULL, 24, N'DEPOSIT', 3200000, N'Thu cọc hợp đồng HD20260915-B106 phòng B106', '2026-09-14 15:00:00'),
    (166, N'PT-20260109-0001', NULL, 25, N'DEPOSIT', 2500000, N'Thu cọc hợp đồng HD20260110-B201 phòng B201', '2026-01-09 15:00:00'),
    (167, N'PT-20251215-0001', NULL, 26, N'DEPOSIT', 2500000, N'Thu cọc hợp đồng HD20251216-B202 phòng B202', '2025-12-15 15:00:00'),
    (168, N'PT-20260731-0001', NULL, 27, N'DEPOSIT', 2500000, N'Thu cọc hợp đồng HD20260801-B204 phòng B204', '2026-07-31 15:00:00'),
    (169, N'PT-20260930-0001', NULL, 28, N'DEPOSIT', 3200000, N'Thu cọc hợp đồng HD20261001-B205 phòng B205', '2026-09-30 15:00:00'),
    (170, N'PT-20251231-0002', NULL, 29, N'DEPOSIT', 2800000, N'Thu cọc hợp đồng HD20260101-H104 phòng H104', '2025-12-31 15:00:00'),
    (171, N'PT-20251130-0001', NULL, 30, N'DEPOSIT', 3700000, N'Thu cọc hợp đồng HD20251201-H206 phòng H206', '2025-11-30 15:00:00'),
    (172, N'PT-20260228-0002', NULL, 31, N'DEPOSIT', 3000000, N'Thu cọc hợp đồng HD20260301-H303 phòng H303', '2026-02-28 15:00:00'),
    (173, N'PT-20260131-0002', NULL, 32, N'DEPOSIT', 2500000, N'Thu cọc hợp đồng HD20260201-B104 phòng B104', '2026-01-31 15:00:00'),
    (174, N'PT-20260331-0001', NULL, 33, N'DEPOSIT', 3200000, N'Thu cọc hợp đồng HD20260401-B206 phòng B206', '2026-03-31 15:00:00'),
    (175, N'PT-20250930-0001', NULL, 34, N'DEPOSIT', 2900000, N'Thu cọc hợp đồng HD20251001-H202 phòng H202', '2025-09-30 15:00:00'),
    (176, N'PT-20251231-0003', NULL, 35, N'DEPOSIT', 3000000, N'Thu cọc hợp đồng HD20260101-H302 phòng H302', '2025-12-31 15:00:00'),
    (177, N'PT-20251130-0002', NULL, 36, N'DEPOSIT', 2500000, N'Thu cọc hợp đồng HD20251201-B102 phòng B102', '2025-11-30 15:00:00');
    SET IDENTITY_INSERT [receipt_vouchers] OFF;
    -- partial_payment_logs: 8 dòng
    SET IDENTITY_INSERT [partial_payment_logs] ON;
    INSERT INTO [partial_payment_logs] ([partial_log_id], [invoice_id], [installment_number], [amount], [paid_date]) VALUES
    (1, 121, 1, 880000, '2026-11-03 09:30:00'),
    (2, 121, 2, 890000, '2026-11-06 16:00:00'),
    (3, 132, 1, 1330000, '2026-11-03 09:30:00'),
    (4, 132, 2, 1340000, '2026-11-06 16:00:00'),
    (5, 141, 1, 1010000, '2026-11-08 09:30:00'),
    (6, 141, 2, 1010000, '2026-11-11 16:00:00'),
    (7, 145, 1, 1000000, '2026-12-08 09:30:00'),
    (8, 145, 2, 1000000, '2026-12-11 16:00:00');
    SET IDENTITY_INSERT [partial_payment_logs] OFF;
    -- tenant_prepayments: 3 dòng
    SET IDENTITY_INSERT [tenant_prepayments] ON;
    INSERT INTO [tenant_prepayments] ([prepayment_id], [tenant_id], [excess_balance], [updated_at]) VALUES
    (1, 2, 200000, '2026-11-03 10:00:00'),
    (2, 22, 450000, '2026-11-10 09:00:00'),
    (3, 12, 0, '2026-10-05 09:00:00');
    SET IDENTITY_INSERT [tenant_prepayments] OFF;
    -- prepayment_deductions: 1 dòng
    SET IDENTITY_INSERT [prepayment_deductions] ON;
    INSERT INTO [prepayment_deductions] ([deduction_id], [prepayment_id], [target_invoice_id], [deducted_amount], [deducted_at]) VALUES
    (1, 1, 114, 300000, '2026-11-03 10:00:00');
    SET IDENTITY_INSERT [prepayment_deductions] OFF;
    -- tenant_debts: 10 dòng
    SET IDENTITY_INSERT [tenant_debts] ON;
    INSERT INTO [tenant_debts] ([debt_id], [tenant_id], [room_id], [invoice_id], [opening_debt_balance], [current_period_debt], [total_outstanding_debt], [overdue_days], [debt_status], [updated_at]) VALUES
    (1, 7, 8, 119, 0, 5386400, 5386400, 22, N'WARNING_OVERDUE', '2026-11-27 07:00:00'),
    (2, 9, 10, 121, 0, 1788400, 1788400, 22, N'WARNING_OVERDUE', '2026-11-27 07:00:00'),
    (3, 13, 16, 125, 0, 5294000, 5294000, 22, N'WARNING_OVERDUE', '2026-11-27 07:00:00'),
    (4, 14, 17, 126, 0, 3886800, 3886800, 22, N'WARNING_OVERDUE', '2026-11-27 07:00:00'),
    (5, 16, 20, 129, 3733500, 4234200, 7967700, 53, N'LONG_TERM_DEBT', '2026-11-27 07:00:00'),
    (6, 19, 23, 132, 0, 2688600, 2688600, 22, N'WARNING_OVERDUE', '2026-11-27 07:00:00'),
    (7, 24, 30, 137, 0, 4130600, 4130600, 22, N'WARNING_OVERDUE', '2026-11-27 07:00:00'),
    (8, 27, 34, 140, 0, 3145600, 3145600, 22, N'WARNING_OVERDUE', '2026-11-27 07:00:00'),
    (9, 28, 35, 141, 0, 2036000, 2036000, 17, N'WARNING_OVERDUE', '2026-11-27 07:00:00'),
    (10, 8, 9, 91, 0, 0, 0, 0, N'CLEARED', '2026-10-13 14:00:00');
    SET IDENTITY_INSERT [tenant_debts] OFF;
    -- debt_penalty_logs: 9 dòng
    SET IDENTITY_INSERT [debt_penalty_logs] ON;
    INSERT INTO [debt_penalty_logs] ([penalty_id], [debt_id], [overdue_days], [daily_penalty_rate], [calculated_penalty_amount], [created_at]) VALUES
    (1, 1, 22, 20000, 440000, '2026-11-27 07:05:00'),
    (2, 2, 22, 20000, 440000, '2026-11-27 07:05:00'),
    (3, 3, 22, 20000, 440000, '2026-11-27 07:05:00'),
    (4, 4, 22, 20000, 440000, '2026-11-27 07:05:00'),
    (5, 5, 53, 20000, 1060000, '2026-11-27 07:05:00'),
    (6, 6, 22, 20000, 440000, '2026-11-27 07:05:00'),
    (7, 7, 22, 15000, 330000, '2026-11-27 07:05:00'),
    (8, 8, 22, 15000, 330000, '2026-11-27 07:05:00'),
    (9, 9, 17, 15000, 255000, '2026-11-27 07:05:00');
    SET IDENTITY_INSERT [debt_penalty_logs] OFF;
    -- debt_reminders: 27 dòng
    SET IDENTITY_INSERT [debt_reminders] ON;
    INSERT INTO [debt_reminders] ([reminder_id], [debt_id], [reminder_level], [message_content], [sent_at]) VALUES
    (1, 1, N'FIRST_REMINDER', N'Phòng H108 còn khoản chưa thanh toán, đã quá hạn. Bạn vui lòng thanh toán sớm nhé.', '2026-11-06 08:30:00'),
    (2, 1, N'SECOND_REMINDER', N'Nhắc lần 2: khoản nợ phòng H108 đã quá hạn 22 ngày. Mong bạn thanh toán trong tuần này.', '2026-11-12 08:30:00'),
    (3, 1, N'FINAL_WARNING', N'Cảnh báo cuối cùng: phòng H108 nợ quá hạn 22 ngày. Chủ trọ có thể xem xét chấm dứt hợp đồng.', '2026-11-20 08:30:00'),
    (4, 2, N'FIRST_REMINDER', N'Phòng H202 còn khoản chưa thanh toán, đã quá hạn. Bạn vui lòng thanh toán sớm nhé.', '2026-11-06 08:30:00'),
    (5, 2, N'SECOND_REMINDER', N'Nhắc lần 2: khoản nợ phòng H202 đã quá hạn 22 ngày. Mong bạn thanh toán trong tuần này.', '2026-11-12 08:30:00'),
    (6, 2, N'FINAL_WARNING', N'Cảnh báo cuối cùng: phòng H202 nợ quá hạn 22 ngày. Chủ trọ có thể xem xét chấm dứt hợp đồng.', '2026-11-20 08:30:00'),
    (7, 3, N'FIRST_REMINDER', N'Phòng H208 còn khoản chưa thanh toán, đã quá hạn. Bạn vui lòng thanh toán sớm nhé.', '2026-11-06 08:30:00'),
    (8, 3, N'SECOND_REMINDER', N'Nhắc lần 2: khoản nợ phòng H208 đã quá hạn 22 ngày. Mong bạn thanh toán trong tuần này.', '2026-11-12 08:30:00'),
    (9, 3, N'FINAL_WARNING', N'Cảnh báo cuối cùng: phòng H208 nợ quá hạn 22 ngày. Chủ trọ có thể xem xét chấm dứt hợp đồng.', '2026-11-20 08:30:00'),
    (10, 4, N'FIRST_REMINDER', N'Phòng H301 còn khoản chưa thanh toán, đã quá hạn. Bạn vui lòng thanh toán sớm nhé.', '2026-11-06 08:30:00'),
    (11, 4, N'SECOND_REMINDER', N'Nhắc lần 2: khoản nợ phòng H301 đã quá hạn 22 ngày. Mong bạn thanh toán trong tuần này.', '2026-11-12 08:30:00'),
    (12, 4, N'FINAL_WARNING', N'Cảnh báo cuối cùng: phòng H301 nợ quá hạn 22 ngày. Chủ trọ có thể xem xét chấm dứt hợp đồng.', '2026-11-20 08:30:00'),
    (13, 5, N'FIRST_REMINDER', N'Phòng H304 còn khoản chưa thanh toán, đã quá hạn. Bạn vui lòng thanh toán sớm nhé.', '2026-11-06 08:30:00'),
    (14, 5, N'SECOND_REMINDER', N'Nhắc lần 2: khoản nợ phòng H304 đã quá hạn 53 ngày. Mong bạn thanh toán trong tuần này.', '2026-11-12 08:30:00'),
    (15, 5, N'FINAL_WARNING', N'Cảnh báo cuối cùng: phòng H304 nợ quá hạn 53 ngày. Chủ trọ có thể xem xét chấm dứt hợp đồng.', '2026-11-20 08:30:00'),
    (16, 6, N'FIRST_REMINDER', N'Phòng H307 còn khoản chưa thanh toán, đã quá hạn. Bạn vui lòng thanh toán sớm nhé.', '2026-11-06 08:30:00'),
    (17, 6, N'SECOND_REMINDER', N'Nhắc lần 2: khoản nợ phòng H307 đã quá hạn 22 ngày. Mong bạn thanh toán trong tuần này.', '2026-11-12 08:30:00'),
    (18, 6, N'FINAL_WARNING', N'Cảnh báo cuối cùng: phòng H307 nợ quá hạn 22 ngày. Chủ trọ có thể xem xét chấm dứt hợp đồng.', '2026-11-20 08:30:00'),
    (19, 7, N'FIRST_REMINDER', N'Phòng B106 còn khoản chưa thanh toán, đã quá hạn. Bạn vui lòng thanh toán sớm nhé.', '2026-11-06 08:30:00'),
    (20, 7, N'SECOND_REMINDER', N'Nhắc lần 2: khoản nợ phòng B106 đã quá hạn 22 ngày. Mong bạn thanh toán trong tuần này.', '2026-11-12 08:30:00'),
    (21, 7, N'FINAL_WARNING', N'Cảnh báo cuối cùng: phòng B106 nợ quá hạn 22 ngày. Chủ trọ có thể xem xét chấm dứt hợp đồng.', '2026-11-20 08:30:00'),
    (22, 8, N'FIRST_REMINDER', N'Phòng B204 còn khoản chưa thanh toán, đã quá hạn. Bạn vui lòng thanh toán sớm nhé.', '2026-11-06 08:30:00'),
    (23, 8, N'SECOND_REMINDER', N'Nhắc lần 2: khoản nợ phòng B204 đã quá hạn 22 ngày. Mong bạn thanh toán trong tuần này.', '2026-11-12 08:30:00'),
    (24, 8, N'FINAL_WARNING', N'Cảnh báo cuối cùng: phòng B204 nợ quá hạn 22 ngày. Chủ trọ có thể xem xét chấm dứt hợp đồng.', '2026-11-20 08:30:00'),
    (25, 9, N'FIRST_REMINDER', N'Phòng B205 còn khoản chưa thanh toán, đã quá hạn. Bạn vui lòng thanh toán sớm nhé.', '2026-11-11 08:30:00'),
    (26, 9, N'SECOND_REMINDER', N'Nhắc lần 2: khoản nợ phòng B205 đã quá hạn 17 ngày. Mong bạn thanh toán trong tuần này.', '2026-11-17 08:30:00'),
    (27, 9, N'FINAL_WARNING', N'Cảnh báo cuối cùng: phòng B205 nợ quá hạn 17 ngày. Chủ trọ có thể xem xét chấm dứt hợp đồng.', '2026-11-25 08:30:00');
    SET IDENTITY_INSERT [debt_reminders] OFF;
    -- debt_processing_logs: 2 dòng
    SET IDENTITY_INSERT [debt_processing_logs] ON;
    INSERT INTO [debt_processing_logs] ([proc_log_id], [debt_id], [promised_payment_date], [delay_reason], [staff_note], [recorded_by], [recorded_at]) VALUES
    (1, 7, '2026-11-30', N'Chờ lương cuối tháng', N'Khách hẹn trả đủ vào 30/11, đã nhắn xác nhận', 3, '2026-11-20 10:00:00'),
    (2, 6, '2026-12-03', N'Con nhỏ ốm, xin gia hạn', N'Đồng ý cho trả phần còn lại trước 3/12', 2, '2026-11-24 15:00:00');
    SET IDENTITY_INSERT [debt_processing_logs] OFF;
    -- checkout_requests: 4 dòng
    SET IDENTITY_INSERT [checkout_requests] ON;
    INSERT INTO [checkout_requests] ([checkout_id], [contract_id], [expected_checkout_date], [actual_checkout_date], [status], [created_at]) VALUES
    (1, 31, '2026-11-24', '2026-11-24', N'FINALIZED', '2026-11-10 09:00:00'),
    (2, 10, '2026-12-05', NULL, N'PENDING', '2026-11-20 09:00:00'),
    (3, 18, '2026-11-30', NULL, N'INSPECTING', '2026-11-15 09:00:00'),
    (4, 23, '2026-11-20', NULL, N'CANCELLED', '2026-11-05 09:00:00');
    SET IDENTITY_INSERT [checkout_requests] OFF;
    -- checkout_inspections: 2 dòng
    SET IDENTITY_INSERT [checkout_inspections] ON;
    INSERT INTO [checkout_inspections] ([inspection_id], [checkout_id], [final_electric_meter], [final_water_meter], [damaged_equipments_description], [damage_compensation_amount], [unpaid_utilities_amount], [inspected_by], [inspected_at]) VALUES
    (1, 1, 1725, 156, N'Tủ quần áo gãy bản lề: 200000
    Máy lạnh chưa vệ sinh: 150000', 350000, 0, 2, '2026-11-24 15:00:00'),
    (2, 3, 2405, 187, NULL, 0, 0, 2, '2026-11-27 10:00:00');
    SET IDENTITY_INSERT [checkout_inspections] OFF;
    -- deposit_refund_vouchers: 2 dòng
    SET IDENTITY_INSERT [deposit_refund_vouchers] ON;
    INSERT INTO [deposit_refund_vouchers] ([refund_id], [checkout_id], [original_deposit_amount], [deducted_debt_amount], [deducted_damage_amount], [actual_refund_amount], [refund_date], [status]) VALUES
    (1, 1, 3000000, 0, 350000, 2650000, '2026-11-26 11:00:00', N'REFUNDED'),
    (2, 3, 3800000, 0, 0, 3800000, NULL, N'PENDING');
    SET IDENTITY_INSERT [deposit_refund_vouchers] OFF;
    -- maintenance_requests: 12 dòng
    SET IDENTITY_INSERT [maintenance_requests] ON;
    INSERT INTO [maintenance_requests] ([request_id], [room_id], [tenant_id], [category], [description], [priority], [status], [created_at]) VALUES
    (1, 5, 4, N'AIR_CONDITIONER', N'Máy lạnh không mát, chảy nước ra sàn', N'NORMAL', N'CLOSED', '2026-09-03 08:30:00'),
    (2, 9, 8, N'WATER_ISSUE', N'Vòi sen yếu, nước chảy nhỏ giọt', N'NORMAL', N'CLOSED', '2026-08-12 08:30:00'),
    (3, 25, 20, N'WATER_ISSUE', N'Nghi rò nước ở ống sau bồn rửa, đồng hồ quay liên tục', N'URGENT', N'RESOLVED', '2026-11-10 08:30:00'),
    (4, 12, 11, N'ELECTRIC_ISSUE', N'Hay nhảy aptomat khi bật máy lạnh và bếp cùng lúc', N'URGENT', N'IN_PROGRESS', '2026-11-20 08:30:00'),
    (5, 22, 18, N'DOOR_LOCK', N'Ổ khóa cửa chính kẹt, khó mở', N'NORMAL', N'ASSIGNED', '2026-11-24 08:30:00'),
    (6, 18, 15, N'INTERNET', N'Wifi chập chờn buổi tối', N'LOW', N'OPEN', '2026-11-25 08:30:00'),
    (7, 32, 26, N'OTHER_INCIDENT', N'Cửa sổ phòng tắm bị kẹt, không đóng kín', N'NORMAL', N'OPEN', '2026-11-26 08:30:00'),
    (8, 3, 3, N'AIR_CONDITIONER', N'Máy lạnh kêu to khi chạy', N'LOW', N'OPEN', '2026-11-27 08:30:00'),
    (9, 17, 14, N'ELECTRIC_ISSUE', N'Ổ cắm bên giường bị lỏng, có tia lửa', N'URGENT', N'IN_PROGRESS', '2026-11-26 08:30:00'),
    (10, 29, 23, N'WATER_ISSUE', N'Bồn cầu xả nước chậm', N'NORMAL', N'CLOSED', '2026-10-08 08:30:00'),
    (11, 8, 7, N'OTHER_INCIDENT', N'Tường ẩm mốc góc phòng ngủ', N'NORMAL', N'RESOLVED', '2026-11-01 08:30:00'),
    (12, 13, 12, N'INTERNET', N'Mất mạng cả ngày', N'NORMAL', N'CLOSED', '2026-07-21 08:30:00');
    SET IDENTITY_INSERT [maintenance_requests] OFF;
    -- maintenance_logs: 9 dòng
    SET IDENTITY_INSERT [maintenance_logs] ON;
    INSERT INTO [maintenance_logs] ([maintenance_log_id], [request_id], [assigned_staff_id], [repair_cost], [tenant_rating], [resolution_notes], [completed_at]) VALUES
    (1, 1, 2, 350000, 5, N'Đã nạp gas và vệ sinh dàn lạnh', '2026-09-05 16:00:00'),
    (2, 2, 2, 120000, 4, N'Thay đầu vòi sen mới', '2026-08-13 16:00:00'),
    (3, 3, 2, 480000, NULL, N'Thay ống PVC và van khóa, đã kiểm tra lại đồng hồ', '2026-11-12 16:00:00'),
    (4, 4, 2, 0, NULL, N'Đang chờ thợ điện đo tải', NULL),
    (5, 5, 2, 0, NULL, NULL, NULL),
    (6, 9, 2, 0, NULL, N'Đã ngắt điện ổ cắm, chờ thay', NULL),
    (7, 10, 2, 200000, 4, N'Thông tắc, thay phao', '2026-10-09 16:00:00'),
    (8, 11, 2, 650000, NULL, N'Chống thấm và sơn lại, chờ khách xác nhận', '2026-11-06 16:00:00'),
    (9, 12, 2, 0, 5, N'Nhà mạng đã khôi phục đường truyền', '2026-07-21 16:00:00');
    SET IDENTITY_INSERT [maintenance_logs] OFF;
    -- room_equipment_requests: 8 dòng
    SET IDENTITY_INSERT [room_equipment_requests] ON;
    INSERT INTO [room_equipment_requests] ([equipment_request_id], [room_id], [tenant_id], [category_id], [equipment_name], [request_type], [estimated_monthly_fee], [status], [reviewed_by], [note], [created_at]) VALUES
    (1, 3, 3, (SELECT [category_id] FROM [incident_categories] WHERE [category_code] = 'EQ_WASHER'), N'Máy giặt', N'INSTALL', 80000, N'INSTALLED', 2, N'Đã lắp ngày 1/9, tính phụ phí hằng tháng', '2026-08-25 09:00:00'),
    (2, 31, 25, (SELECT [category_id] FROM [incident_categories] WHERE [category_code] = 'EQ_FRIDGE'), N'Tủ lạnh thêm', N'EXTRA_USAGE', 60000, N'INSTALLED', 2, N'Khách tự mang tủ lạnh, tính phí điện', '2026-07-28 09:00:00'),
    (3, 12, 11, (SELECT [category_id] FROM [incident_categories] WHERE [category_code] = 'EQ_AIR_CONDITIONER'), N'Máy lạnh thêm', N'INSTALL', 150000, N'INSTALLED', 2, N'Đã lắp ngày 1/10', '2026-09-20 09:00:00'),
    (4, 17, 14, (SELECT [category_id] FROM [incident_categories] WHERE [category_code] = 'EQ_WATER_HEATER'), N'Bình nước nóng', N'INSTALL', 70000, N'PENDING', NULL, NULL, '2026-11-25 09:00:00'),
    (5, 30, 24, (SELECT [category_id] FROM [incident_categories] WHERE [category_code] = 'EQ_FRIDGE'), N'Tủ lạnh 150L', N'EXTRA_USAGE', 60000, N'APPROVED', 2, N'Đồng ý, chờ khách mang vào phòng', '2026-11-22 09:00:00'),
    (6, 23, 19, (SELECT [category_id] FROM [incident_categories] WHERE [category_code] = 'EQ_OTHER'), N'Bếp nướng điện', N'EXTRA_USAGE', 90000, N'REJECTED', 2, N'Không cho phép: nguy cơ cháy nổ trong phòng', '2026-11-18 09:00:00'),
    (7, 8, 7, (SELECT [category_id] FROM [incident_categories] WHERE [category_code] = 'EQ_WASHER'), N'Máy giặt cũ', N'INSTALL', 80000, N'REMOVED', 2, N'Khách đã chuyển máy giặt đi', '2026-06-10 09:00:00'),
    (8, 26, 21, (SELECT [category_id] FROM [incident_categories] WHERE [category_code] = 'EQ_OTHER'), N'Quạt hơi nước', N'EXTRA_USAGE', 40000, N'PENDING', NULL, NULL, '2026-11-26 09:00:00');
    SET IDENTITY_INSERT [room_equipment_requests] OFF;
    -- room_addon_fees: 4 dòng
    SET IDENTITY_INSERT [room_addon_fees] ON;
    INSERT INTO [room_addon_fees] ([addon_fee_id], [room_id], [equipment_request_id], [fee_name], [amount], [billing_cycle_months], [start_date], [end_date], [is_active]) VALUES
    (1, 3, 1, N'Máy giặt', 80000, 1, '2026-09-01', NULL, 1),
    (2, 31, 2, N'Tủ lạnh thêm', 60000, 1, '2026-08-01', NULL, 1),
    (3, 12, 3, N'Máy lạnh thêm', 150000, 1, '2026-10-01', NULL, 1),
    (4, 8, 7, N'Máy giặt', 80000, 1, '2026-06-10', '2026-09-30', 0);
    SET IDENTITY_INSERT [room_addon_fees] OFF;
    -- operating_expenses: 48 dòng
    SET IDENTITY_INSERT [operating_expenses] ON;
    INSERT INTO [operating_expenses] ([expense_id], [property_id], [expense_category], [description], [amount], [expense_date], [recorded_by], [created_at]) VALUES
    (1, 1, N'Bảo trì', N'Bảo dưỡng máy lạnh, kiểm tra điện nước 06/2026', 1800000, '2026-06-05', 1, '2026-06-05 17:00:00'),
    (2, 1, N'Vệ sinh', N'Thuê dọn vệ sinh khu chung 06/2026', 1200000, '2026-06-11', 1, '2026-06-11 17:00:00'),
    (3, 1, N'Lương bảo vệ', N'Lương bảo vệ tháng 06/2026', 5500000, '2026-06-17', 1, '2026-06-17 17:00:00'),
    (4, 1, N'Thuế và phí', N'Phí vệ sinh môi trường, phí PCCC 06/2026', 650000, '2026-06-23', 1, '2026-06-23 17:00:00'),
    (5, 2, N'Bảo trì', N'Bảo dưỡng máy lạnh, kiểm tra điện nước 06/2026', 1080000, '2026-06-05', 1, '2026-06-05 17:00:00'),
    (6, 2, N'Vệ sinh', N'Thuê dọn vệ sinh khu chung 06/2026', 720000, '2026-06-11', 1, '2026-06-11 17:00:00'),
    (7, 2, N'Lương bảo vệ', N'Lương bảo vệ tháng 06/2026', 3300000, '2026-06-17', 1, '2026-06-17 17:00:00'),
    (8, 2, N'Thuế và phí', N'Phí vệ sinh môi trường, phí PCCC 06/2026', 390000, '2026-06-23', 1, '2026-06-23 17:00:00'),
    (9, 1, N'Bảo trì', N'Bảo dưỡng máy lạnh, kiểm tra điện nước 07/2026', 1800000, '2026-07-05', 1, '2026-07-05 17:00:00'),
    (10, 1, N'Vệ sinh', N'Thuê dọn vệ sinh khu chung 07/2026', 1200000, '2026-07-11', 1, '2026-07-11 17:00:00'),
    (11, 1, N'Lương bảo vệ', N'Lương bảo vệ tháng 07/2026', 5500000, '2026-07-17', 1, '2026-07-17 17:00:00'),
    (12, 1, N'Thuế và phí', N'Phí vệ sinh môi trường, phí PCCC 07/2026', 650000, '2026-07-23', 1, '2026-07-23 17:00:00'),
    (13, 2, N'Vệ sinh', N'Thuê dọn vệ sinh khu chung 07/2026', 720000, '2026-07-11', 1, '2026-07-11 17:00:00'),
    (14, 2, N'Lương bảo vệ', N'Lương bảo vệ tháng 07/2026', 3300000, '2026-07-17', 1, '2026-07-17 17:00:00'),
    (15, 2, N'Thuế và phí', N'Phí vệ sinh môi trường, phí PCCC 07/2026', 390000, '2026-07-23', 1, '2026-07-23 17:00:00'),
    (16, 1, N'Bảo trì', N'Bảo dưỡng máy lạnh, kiểm tra điện nước 08/2026', 1800000, '2026-08-05', 1, '2026-08-05 17:00:00'),
    (17, 1, N'Vệ sinh', N'Thuê dọn vệ sinh khu chung 08/2026', 1200000, '2026-08-11', 1, '2026-08-11 17:00:00'),
    (18, 1, N'Lương bảo vệ', N'Lương bảo vệ tháng 08/2026', 5500000, '2026-08-17', 1, '2026-08-17 17:00:00'),
    (19, 1, N'Thuế và phí', N'Phí vệ sinh môi trường, phí PCCC 08/2026', 650000, '2026-08-23', 1, '2026-08-23 17:00:00'),
    (20, 2, N'Bảo trì', N'Bảo dưỡng máy lạnh, kiểm tra điện nước 08/2026', 1080000, '2026-08-05', 1, '2026-08-05 17:00:00'),
    (21, 2, N'Vệ sinh', N'Thuê dọn vệ sinh khu chung 08/2026', 720000, '2026-08-11', 1, '2026-08-11 17:00:00'),
    (22, 2, N'Lương bảo vệ', N'Lương bảo vệ tháng 08/2026', 3300000, '2026-08-17', 1, '2026-08-17 17:00:00'),
    (23, 2, N'Thuế và phí', N'Phí vệ sinh môi trường, phí PCCC 08/2026', 390000, '2026-08-23', 1, '2026-08-23 17:00:00'),
    (24, 1, N'Bảo trì', N'Bảo dưỡng máy lạnh, kiểm tra điện nước 09/2026', 1800000, '2026-09-05', 1, '2026-09-05 17:00:00'),
    (25, 1, N'Vệ sinh', N'Thuê dọn vệ sinh khu chung 09/2026', 1200000, '2026-09-11', 1, '2026-09-11 17:00:00'),
    (26, 1, N'Lương bảo vệ', N'Lương bảo vệ tháng 09/2026', 5500000, '2026-09-17', 1, '2026-09-17 17:00:00'),
    (27, 1, N'Thuế và phí', N'Phí vệ sinh môi trường, phí PCCC 09/2026', 650000, '2026-09-23', 1, '2026-09-23 17:00:00'),
    (28, 2, N'Vệ sinh', N'Thuê dọn vệ sinh khu chung 09/2026', 720000, '2026-09-11', 1, '2026-09-11 17:00:00'),
    (29, 2, N'Lương bảo vệ', N'Lương bảo vệ tháng 09/2026', 3300000, '2026-09-17', 1, '2026-09-17 17:00:00'),
    (30, 2, N'Thuế và phí', N'Phí vệ sinh môi trường, phí PCCC 09/2026', 390000, '2026-09-23', 1, '2026-09-23 17:00:00'),
    (31, 1, N'Bảo trì', N'Bảo dưỡng máy lạnh, kiểm tra điện nước 10/2026', 1800000, '2026-10-05', 1, '2026-10-05 17:00:00'),
    (32, 1, N'Vệ sinh', N'Thuê dọn vệ sinh khu chung 10/2026', 1200000, '2026-10-11', 1, '2026-10-11 17:00:00'),
    (33, 1, N'Lương bảo vệ', N'Lương bảo vệ tháng 10/2026', 5500000, '2026-10-17', 1, '2026-10-17 17:00:00'),
    (34, 1, N'Thuế và phí', N'Phí vệ sinh môi trường, phí PCCC 10/2026', 650000, '2026-10-23', 1, '2026-10-23 17:00:00'),
    (35, 2, N'Bảo trì', N'Bảo dưỡng máy lạnh, kiểm tra điện nước 10/2026', 1080000, '2026-10-05', 1, '2026-10-05 17:00:00'),
    (36, 2, N'Vệ sinh', N'Thuê dọn vệ sinh khu chung 10/2026', 720000, '2026-10-11', 1, '2026-10-11 17:00:00'),
    (37, 2, N'Lương bảo vệ', N'Lương bảo vệ tháng 10/2026', 3300000, '2026-10-17', 1, '2026-10-17 17:00:00'),
    (38, 2, N'Thuế và phí', N'Phí vệ sinh môi trường, phí PCCC 10/2026', 390000, '2026-10-23', 1, '2026-10-23 17:00:00'),
    (39, 1, N'Bảo trì', N'Bảo dưỡng máy lạnh, kiểm tra điện nước 11/2026', 1800000, '2026-11-05', 1, '2026-11-05 17:00:00'),
    (40, 1, N'Vệ sinh', N'Thuê dọn vệ sinh khu chung 11/2026', 1200000, '2026-11-11', 1, '2026-11-11 17:00:00'),
    (41, 1, N'Lương bảo vệ', N'Lương bảo vệ tháng 11/2026', 5500000, '2026-11-17', 1, '2026-11-17 17:00:00'),
    (42, 1, N'Thuế và phí', N'Phí vệ sinh môi trường, phí PCCC 11/2026', 650000, '2026-11-23', 1, '2026-11-23 17:00:00'),
    (43, 2, N'Vệ sinh', N'Thuê dọn vệ sinh khu chung 11/2026', 720000, '2026-11-11', 1, '2026-11-11 17:00:00'),
    (44, 2, N'Lương bảo vệ', N'Lương bảo vệ tháng 11/2026', 3300000, '2026-11-17', 1, '2026-11-17 17:00:00'),
    (45, 2, N'Thuế và phí', N'Phí vệ sinh môi trường, phí PCCC 11/2026', 390000, '2026-11-23', 1, '2026-11-23 17:00:00'),
    (46, 1, N'Điện nước chung', N'Điện nước khu vực chung tháng 11/2026', 1350000, '2026-11-26', 1, '2026-11-26 17:00:00'),
    (47, 1, N'Dịch vụ chung', N'Thuê trông xe và vệ sinh cầu thang tháng 11/2026', 600000, '2026-11-26', 1, '2026-11-26 17:00:00'),
    (48, 1, N'Bảo trì', N'Thay bóng đèn hành lang và sơn lại cầu thang', 2400000, '2026-11-15', 2, '2026-11-15 17:00:00');
    SET IDENTITY_INSERT [operating_expenses] OFF;
    -- bank_accounts: 4 dòng
    SET IDENTITY_INSERT [bank_accounts] ON;
    INSERT INTO [bank_accounts] ([bank_account_id], [property_id], [bank_name], [account_number], [account_holder], [is_default], [is_active]) VALUES
    (1, 1, N'Vietcombank', N'0071001234567', N'NGUYEN VAN CHU TRO', 1, 1),
    (2, 1, N'MB Bank', N'0988123456789', N'NGUYEN VAN CHU TRO', 0, 1),
    (3, 2, N'Techcombank', N'19036789012345', N'NGUYEN VAN CHU TRO', 1, 1),
    (4, 2, N'ACB', N'123456789', N'NGUYEN VAN CHU TRO', 0, 0);
    SET IDENTITY_INSERT [bank_accounts] OFF;
    -- notification_templates: 7 dòng
    SET IDENTITY_INSERT [notification_templates] ON;
    INSERT INTO [notification_templates] ([notif_template_id], [template_code], [channel], [subject], [content], [is_active]) VALUES
    (1, N'INVOICE_ISSUED', N'EMAIL', N'Hóa đơn {{invoice}} đã phát hành', N'Chào bạn, hóa đơn {{invoice}} có tổng {{amount}} đ, hạn thanh toán {{dueDate}}. Bạn có thể thanh toán bằng tiền mặt hoặc quét mã QR. Cảm ơn bạn.', 1),
    (2, N'INVOICE_ADJUSTED', N'SYSTEM_APP', N'Hóa đơn của bạn đã được điều chỉnh', N'Hóa đơn {{invoice}} vừa được điều chỉnh. Ghi chú: {{note}}. Vui lòng kiểm tra lại số tiền cần thanh toán.', 1),
    (3, N'DEBT_REMINDER_1', N'SYSTEM_APP', N'Nhắc thanh toán phòng {{room}}', N'Phòng {{room}} còn khoản chưa thanh toán {{amount}}, đã quá hạn {{overdueDays}} ngày. Bạn vui lòng thanh toán sớm nhé.', 1),
    (4, N'DEBT_REMINDER_2', N'SYSTEM_APP', N'Nhắc thanh toán lần 2, phòng {{room}}', N'Khoản nợ {{amount}} của phòng {{room}} đã quá hạn {{overdueDays}} ngày. Mong bạn thanh toán trong tuần này để tránh phát sinh phí chậm trả.', 1),
    (5, N'DEBT_FINAL_WARNING', N'SYSTEM_APP', N'Cảnh báo cuối cùng, phòng {{room}}', N'Phòng {{room}} nợ {{amount}}, quá hạn {{overdueDays}} ngày. Nếu không thanh toán, chủ trọ có thể xem xét chấm dứt hợp đồng theo điều khoản đã ký.', 1),
    (6, N'CONTRACT_EXPIRING', N'SYSTEM_APP', N'Hợp đồng {{contract}} sắp hết hạn', N'Hợp đồng {{contract}} phòng {{room}} sẽ hết hạn ngày {{endDate}}. Nếu muốn gia hạn, bạn vui lòng liên hệ chủ trọ.', 1),
    (7, N'CONTRACT_EXPIRED', N'SYSTEM_APP', N'Hợp đồng {{contract}} đã hết hạn', N'Hợp đồng {{contract}} phòng {{room}} đã hết hạn ngày {{endDate}}. Vui lòng liên hệ chủ trọ để gia hạn hoặc làm thủ tục trả phòng.', 1);
    SET IDENTITY_INSERT [notification_templates] OFF;
    -- user_notifications: 31 dòng
    SET IDENTITY_INSERT [user_notifications] ON;
    INSERT INTO [user_notifications] ([user_notification_id], [user_id], [notif_template_id], [title], [content], [reference_type], [reference_id], [is_read], [created_at]) VALUES
    (1, 14, 3, N'Nhắc thanh toán phòng H304', N'Hóa đơn INV-202609-H304-101 đã quá hạn. Bạn vui lòng thanh toán sớm.', N'INVOICE', 101, 0, '2026-10-06 08:00:00'),
    (2, 7, 1, N'Hóa đơn INV-202610-H102-114 đã phát hành', N'Tổng 3.594.600 đ. hạn thanh toán 05/11/2026.', N'INVOICE', 114, 1, '2026-11-01 09:10:00'),
    (3, 8, 1, N'Hóa đơn INV-202610-H103-115 đã phát hành', N'Tổng 3.651.200 đ. hạn thanh toán 05/11/2026.', N'INVOICE', 115, 1, '2026-11-01 09:10:00'),
    (4, 9, 1, N'Hóa đơn INV-202610-H105-117 đã phát hành', N'Tổng 4.576.400 đ. hạn thanh toán 10/11/2026.', N'INVOICE', 117, 1, '2026-11-01 09:10:00'),
    (5, 10, 1, N'Hóa đơn INV-202610-H106-118 đã phát hành', N'Tổng 4.560.800 đ. hạn thanh toán 05/11/2026.', N'INVOICE', 118, 1, '2026-11-01 09:10:00'),
    (6, 11, 1, N'Hóa đơn INV-202610-H201-120 đã phát hành', N'Tổng 3.713.000 đ. hạn thanh toán 05/11/2026.', N'INVOICE', 120, 1, '2026-11-01 09:10:00'),
    (7, 12, 1, N'Hóa đơn INV-202610-H204-123 đã phát hành', N'Tổng 3.800.400 đ. hạn thanh toán 05/11/2026.', N'INVOICE', 123, 1, '2026-11-01 09:10:00'),
    (8, 13, 3, N'Nhắc thanh toán phòng H301', N'Hóa đơn INV-202610-H301-126 đã quá hạn. Bạn vui lòng thanh toán sớm.', N'INVOICE', 126, 0, '2026-11-06 08:00:00'),
    (9, 13, 1, N'Hóa đơn INV-202610-H301-126 đã phát hành', N'Tổng 3.886.800 đ. hạn thanh toán 05/11/2026.', N'INVOICE', 126, 0, '2026-11-01 09:10:00'),
    (10, 19, 1, N'Hóa đơn INV-202610-H302-127 đã phát hành', N'Tổng 3.287.303 đ. hạn thanh toán 05/11/2026.', N'INVOICE', 127, 1, '2026-11-01 09:10:00'),
    (11, 14, 3, N'Nhắc thanh toán phòng H304', N'Hóa đơn INV-202610-H304-129 đã quá hạn. Bạn vui lòng thanh toán sớm.', N'INVOICE', 129, 0, '2026-11-06 08:00:00'),
    (12, 14, 1, N'Hóa đơn INV-202610-H304-129 đã phát hành', N'Tổng 4.234.200 đ. hạn thanh toán 05/11/2026.', N'INVOICE', 129, 0, '2026-11-01 09:10:00'),
    (13, 15, 1, N'Hóa đơn INV-202610-B101-133 đã phát hành', N'Tổng 3.585.000 đ. hạn thanh toán 05/11/2026.', N'INVOICE', 133, 1, '2026-11-01 09:10:00'),
    (14, 16, 1, N'Hóa đơn INV-202610-B103-135 đã phát hành', N'Tổng 3.260.800 đ. hạn thanh toán 05/11/2026.', N'INVOICE', 135, 1, '2026-11-01 09:10:00'),
    (15, 17, 3, N'Nhắc thanh toán phòng B106', N'Hóa đơn INV-202610-B106-137 đã quá hạn. Bạn vui lòng thanh toán sớm.', N'INVOICE', 137, 0, '2026-11-06 08:00:00'),
    (16, 17, 1, N'Hóa đơn INV-202610-B106-137 đã phát hành', N'Tổng 4.130.600 đ. hạn thanh toán 05/11/2026.', N'INVOICE', 137, 0, '2026-11-01 09:10:00'),
    (17, 18, 1, N'Hóa đơn INV-202610-B201-138 đã phát hành', N'Tổng 3.078.600 đ. hạn thanh toán 05/11/2026.', N'INVOICE', 138, 1, '2026-11-01 09:10:00'),
    (18, 15, 1, N'Hóa đơn INV-202611-B101-142 đã phát hành', N'Tổng 2.754.800 đ. hạn thanh toán 05/12/2026.', N'INVOICE', 142, 1, '2026-11-26 09:10:00'),
    (19, 16, 1, N'Hóa đơn INV-202611-B103-144 đã phát hành', N'Tổng 3.127.000 đ. hạn thanh toán 05/12/2026.', N'INVOICE', 144, 1, '2026-11-26 09:10:00'),
    (20, 17, 1, N'Hóa đơn INV-202611-B106-146 đã phát hành', N'Tổng 3.928.400 đ. hạn thanh toán 05/12/2026.', N'INVOICE', 146, 0, '2026-11-26 09:10:00'),
    (21, 18, 1, N'Hóa đơn INV-202611-B201-147 đã phát hành', N'Tổng 3.085.400 đ. hạn thanh toán 05/12/2026.', N'INVOICE', 147, 0, '2026-11-26 09:10:00'),
    (22, 7, 6, N'Hợp đồng HD20251211-H102 sắp hết hạn', N'Hợp đồng phòng H102 hết hạn ngày 10/12/2026.', N'CONTRACT', 2, 0, '2026-11-10 08:00:00'),
    (23, 11, 6, N'Hợp đồng HD20251202-H201 sắp hết hạn', N'Hợp đồng phòng H201 hết hạn ngày 01/12/2026.', N'CONTRACT', 8, 0, '2026-11-01 08:00:00'),
    (24, 1, NULL, N'Hợp đồng sắp hết hạn', N'Có 5 hợp đồng hết hạn trong 30 ngày tới.', N'CONTRACT', 2, 0, '2026-11-24 08:30:00'),
    (25, 1, NULL, N'Công nợ quá hạn', N'Phòng H304 nợ kéo dài hơn 50 ngày, cần xử lý.', N'DEBT', 5, 0, '2026-11-26 08:30:00'),
    (26, 1, NULL, N'Sự cố khẩn cấp', N'Phòng H301 báo ổ cắm có tia lửa.', N'MAINTENANCE', 9, 0, '2026-11-26 08:30:00'),
    (27, 1, NULL, N'Yêu cầu trả phòng mới', N'Phòng H203 gửi yêu cầu trả phòng ngày 05/12.', N'CHECKOUT', 2, 1, '2026-11-20 08:30:00'),
    (28, 2, NULL, N'Hợp đồng sắp hết hạn', N'Có 5 hợp đồng hết hạn trong 30 ngày tới.', N'CONTRACT', 2, 0, '2026-11-24 08:30:00'),
    (29, 2, NULL, N'Công nợ quá hạn', N'Phòng H304 nợ kéo dài hơn 50 ngày, cần xử lý.', N'DEBT', 5, 0, '2026-11-26 08:30:00'),
    (30, 2, NULL, N'Sự cố khẩn cấp', N'Phòng H301 báo ổ cắm có tia lửa.', N'MAINTENANCE', 9, 0, '2026-11-26 08:30:00'),
    (31, 2, NULL, N'Yêu cầu trả phòng mới', N'Phòng H203 gửi yêu cầu trả phòng ngày 05/12.', N'CHECKOUT', 2, 1, '2026-11-20 08:30:00');
    SET IDENTITY_INSERT [user_notifications] OFF;
    -- user_activity_logs: 40 dòng
    SET IDENTITY_INSERT [user_activity_logs] ON;
    INSERT INTO [user_activity_logs] ([log_id], [user_id], [action_type], [description], [ip_address], [created_at]) VALUES
    (1, 1, N'LOGIN', N'Đăng nhập thành công', N'113.161.20.11', '2026-11-27 07:00:00'),
    (2, 2, N'CREATE_INVOICE', N'Phát hành hóa đơn tháng', N'27.72.98.44', '2026-11-27 08:07:00'),
    (3, 3, N'UPDATE_METER', N'Nhập chỉ số điện nước', N'42.114.7.130', '2026-11-26 09:14:00'),
    (4, 4, N'COLLECT_PAYMENT', N'Ghi nhận thu tiền hóa đơn', N'113.161.20.11', '2026-11-26 10:21:00'),
    (5, 1, N'LOGIN', N'Đăng nhập thành công', N'27.72.98.44', '2026-11-25 11:28:00'),
    (6, 2, N'CREATE_INVOICE', N'Phát hành hóa đơn tháng', N'42.114.7.130', '2026-11-25 12:35:00'),
    (7, 3, N'UPDATE_METER', N'Nhập chỉ số điện nước', N'113.161.20.11', '2026-11-24 13:42:00'),
    (8, 4, N'COLLECT_PAYMENT', N'Ghi nhận thu tiền hóa đơn', N'27.72.98.44', '2026-11-24 14:49:00'),
    (9, 1, N'LOGIN', N'Đăng nhập thành công', N'42.114.7.130', '2026-11-23 15:56:00'),
    (10, 2, N'CREATE_INVOICE', N'Phát hành hóa đơn tháng', N'113.161.20.11', '2026-11-23 16:03:00'),
    (11, 3, N'UPDATE_METER', N'Nhập chỉ số điện nước', N'27.72.98.44', '2026-11-22 17:10:00'),
    (12, 4, N'COLLECT_PAYMENT', N'Ghi nhận thu tiền hóa đơn', N'42.114.7.130', '2026-11-22 18:17:00'),
    (13, 1, N'LOGIN', N'Đăng nhập thành công', N'113.161.20.11', '2026-11-21 07:24:00'),
    (14, 2, N'CREATE_INVOICE', N'Phát hành hóa đơn tháng', N'27.72.98.44', '2026-11-21 08:31:00'),
    (15, 3, N'UPDATE_METER', N'Nhập chỉ số điện nước', N'42.114.7.130', '2026-11-20 09:38:00'),
    (16, 4, N'COLLECT_PAYMENT', N'Ghi nhận thu tiền hóa đơn', N'113.161.20.11', '2026-11-20 10:45:00'),
    (17, 1, N'LOGIN', N'Đăng nhập thành công', N'27.72.98.44', '2026-11-19 11:52:00'),
    (18, 2, N'CREATE_INVOICE', N'Phát hành hóa đơn tháng', N'42.114.7.130', '2026-11-19 12:59:00'),
    (19, 3, N'UPDATE_METER', N'Nhập chỉ số điện nước', N'113.161.20.11', '2026-11-18 13:06:00'),
    (20, 4, N'COLLECT_PAYMENT', N'Ghi nhận thu tiền hóa đơn', N'27.72.98.44', '2026-11-18 14:13:00'),
    (21, 1, N'LOGIN', N'Đăng nhập thành công', N'42.114.7.130', '2026-11-17 15:20:00'),
    (22, 2, N'CREATE_INVOICE', N'Phát hành hóa đơn tháng', N'113.161.20.11', '2026-11-17 16:27:00'),
    (23, 3, N'UPDATE_METER', N'Nhập chỉ số điện nước', N'27.72.98.44', '2026-11-16 17:34:00'),
    (24, 4, N'COLLECT_PAYMENT', N'Ghi nhận thu tiền hóa đơn', N'42.114.7.130', '2026-11-16 18:41:00'),
    (25, 1, N'LOGIN', N'Đăng nhập thành công', N'113.161.20.11', '2026-11-15 07:48:00'),
    (26, 2, N'CREATE_INVOICE', N'Phát hành hóa đơn tháng', N'27.72.98.44', '2026-11-15 08:55:00'),
    (27, 3, N'UPDATE_METER', N'Nhập chỉ số điện nước', N'42.114.7.130', '2026-11-14 09:02:00'),
    (28, 4, N'COLLECT_PAYMENT', N'Ghi nhận thu tiền hóa đơn', N'113.161.20.11', '2026-11-14 10:09:00'),
    (29, 1, N'LOGIN', N'Đăng nhập thành công', N'27.72.98.44', '2026-11-13 11:16:00'),
    (30, 2, N'CREATE_INVOICE', N'Phát hành hóa đơn tháng', N'42.114.7.130', '2026-11-13 12:23:00'),
    (31, 3, N'UPDATE_METER', N'Nhập chỉ số điện nước', N'113.161.20.11', '2026-11-12 13:30:00'),
    (32, 4, N'COLLECT_PAYMENT', N'Ghi nhận thu tiền hóa đơn', N'27.72.98.44', '2026-11-12 14:37:00'),
    (33, 1, N'LOGIN', N'Đăng nhập thành công', N'42.114.7.130', '2026-11-11 15:44:00'),
    (34, 2, N'CREATE_INVOICE', N'Phát hành hóa đơn tháng', N'113.161.20.11', '2026-11-11 16:51:00'),
    (35, 3, N'UPDATE_METER', N'Nhập chỉ số điện nước', N'27.72.98.44', '2026-11-10 17:58:00'),
    (36, 4, N'COLLECT_PAYMENT', N'Ghi nhận thu tiền hóa đơn', N'42.114.7.130', '2026-11-10 18:05:00'),
    (37, 1, N'LOGIN', N'Đăng nhập thành công', N'113.161.20.11', '2026-11-09 07:12:00'),
    (38, 2, N'CREATE_INVOICE', N'Phát hành hóa đơn tháng', N'27.72.98.44', '2026-11-09 08:19:00'),
    (39, 3, N'UPDATE_METER', N'Nhập chỉ số điện nước', N'42.114.7.130', '2026-11-08 09:26:00'),
    (40, 4, N'COLLECT_PAYMENT', N'Ghi nhận thu tiền hóa đơn', N'113.161.20.11', '2026-11-08 10:33:00');
    SET IDENTITY_INSERT [user_activity_logs] OFF;
    -- phòng đang giữ chỗ
    UPDATE [rooms] SET [held_booking_id] = 2 WHERE [room_id] = 24;
    UPDATE [rooms] SET [held_booking_id] = 8 WHERE [room_id] = 15;
    -- chỗ phòng đang cho thuê để khớp với hợp đồng hiện hành
    UPDATE [rooms] SET [status] = 'RENTED' WHERE [room_id] IN (SELECT [room_id] FROM [rental_contracts] WHERE [status] IN ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED'));
    -- phiên bản và chữ ký LEGACY, dùng chung khối backfill với patch 24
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
    -- điều khoản chi phí sửa chữa, dùng chung khối cập nhật với patch 26
    UPDATE dbo.contract_templates
    SET terms_content = terms_content + NCHAR(13) + NCHAR(10)
        + N'Chi phí sửa chữa: hư hỏng do hao mòn tự nhiên hoặc thiết bị cũ thì bên cho thuê chịu; hư hỏng do bên thuê gây ra thì bên thuê chịu. Khoản bên thuê chịu được bên cho thuê xác nhận rồi cộng vào hóa đơn tháng.'
    WHERE is_default = 1
        AND terms_content COLLATE Latin1_General_100_CI_AS NOT LIKE N'%chi phí sửa chữa%';
    -- điều khoản đăng ký tạm trú và lưu trú ngắn hạn, dùng chung khối cập nhật với patch 30
    UPDATE dbo.contract_templates
    SET terms_content = terms_content + NCHAR(13) + NCHAR(10)
        + N'Đăng ký tạm trú: bên thuê tự đăng ký tạm trú với cơ quan công an nơi ở theo Luật Cư trú trong thời hạn 30 ngày kể từ ngày đến ở và báo lại cho bên cho thuê khi đã đăng ký. Bạn bè, người thân ở ngắn hạn dưới 30 ngày phải được báo cho bên cho thuê để thông báo lưu trú.'
    WHERE is_default = 1
        AND terms_content COLLATE Latin1_General_100_CI_AS NOT LIKE N'%đăng ký tạm trú%';
    -- bổ sung theo góp ý thầy 12/12 (xem db/tools/sample_tro12_overlay.sql)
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
    COMMIT;
    PRINT N'Đã nạp dữ liệu mẫu test: 2 khu trọ, 36 phòng, 46 khách, 36 hợp đồng, 150 hóa đơn.';
END
GO
