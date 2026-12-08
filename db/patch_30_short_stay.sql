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
