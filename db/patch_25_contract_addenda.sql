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
