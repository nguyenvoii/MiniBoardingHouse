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
