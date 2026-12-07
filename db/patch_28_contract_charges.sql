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
