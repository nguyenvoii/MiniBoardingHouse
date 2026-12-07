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
