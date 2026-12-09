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
