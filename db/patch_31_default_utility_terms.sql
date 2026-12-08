-- Điều khoản điện nước mặc định của khu trọ: hợp đồng mới tự điền, vẫn sửa được từng hợp đồng.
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

    IF COL_LENGTH(N'dbo.properties', N'default_electric_terms') IS NULL
        ALTER TABLE dbo.properties ADD default_electric_terms NVARCHAR(255) NULL;
    IF COL_LENGTH(N'dbo.properties', N'default_water_terms') IS NULL
        ALTER TABLE dbo.properties ADD default_water_terms NVARCHAR(255) NULL;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
