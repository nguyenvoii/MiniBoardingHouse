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
