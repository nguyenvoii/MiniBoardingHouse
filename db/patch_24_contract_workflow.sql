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
