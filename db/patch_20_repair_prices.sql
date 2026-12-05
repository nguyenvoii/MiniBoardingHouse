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
