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
