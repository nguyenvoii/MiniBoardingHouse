-- Hoàn tác patch 34 (chỉ dùng khi cần quay lại; mất dữ liệu cách tính điện nước, ngày vào ở thực tế, xe của người ở cùng).
-- Chạy bằng: sqlcmd -S localhost -E -C -f 65001 -b -I -d <tên DB> -i rollback_patch_34.sql
SET XACT_ABORT ON;
SET QUOTED_IDENTIFIER ON;
GO
BEGIN TRY
    BEGIN TRANSACTION;

    IF EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = OBJECT_ID(N'dbo.tenant_vehicles') AND name = N'UX_tenant_vehicles_plate_norm')
        DROP INDEX UX_tenant_vehicles_plate_norm ON dbo.tenant_vehicles;
    IF COL_LENGTH(N'dbo.tenant_vehicles', N'resident_id') IS NOT NULL
    BEGIN
        ALTER TABLE dbo.tenant_vehicles DROP CONSTRAINT FK_tenant_vehicles_resident;
        ALTER TABLE dbo.tenant_vehicles DROP COLUMN resident_id;
    END
    IF COL_LENGTH(N'dbo.tenant_vehicles', N'plate_normalized') IS NOT NULL
        ALTER TABLE dbo.tenant_vehicles DROP COLUMN plate_normalized;

    IF COL_LENGTH(N'dbo.rooms', N'water_fixed_price') IS NOT NULL ALTER TABLE dbo.rooms DROP COLUMN water_fixed_price;
    IF COL_LENGTH(N'dbo.rooms', N'water_mode') IS NOT NULL
    BEGIN ALTER TABLE dbo.rooms DROP CONSTRAINT CK_rooms_water_mode; ALTER TABLE dbo.rooms DROP COLUMN water_mode; END
    IF COL_LENGTH(N'dbo.rooms', N'electric_mode') IS NOT NULL
    BEGIN ALTER TABLE dbo.rooms DROP CONSTRAINT CK_rooms_electric_mode; ALTER TABLE dbo.rooms DROP COLUMN electric_mode; END

    IF COL_LENGTH(N'dbo.properties', N'shared_allocation') IS NOT NULL
    BEGIN
        ALTER TABLE dbo.properties DROP CONSTRAINT CK_properties_shared_allocation;
        ALTER TABLE dbo.properties DROP CONSTRAINT DF_properties_shared_allocation;
        ALTER TABLE dbo.properties DROP COLUMN shared_allocation;
    END
    IF COL_LENGTH(N'dbo.properties', N'water_fixed_price') IS NOT NULL ALTER TABLE dbo.properties DROP COLUMN water_fixed_price;
    IF COL_LENGTH(N'dbo.properties', N'water_mode') IS NOT NULL
    BEGIN
        ALTER TABLE dbo.properties DROP CONSTRAINT CK_properties_water_mode;
        ALTER TABLE dbo.properties DROP CONSTRAINT DF_properties_water_mode;
        ALTER TABLE dbo.properties DROP COLUMN water_mode;
    END
    IF COL_LENGTH(N'dbo.properties', N'electric_mode') IS NOT NULL
    BEGIN
        ALTER TABLE dbo.properties DROP CONSTRAINT CK_properties_electric_mode;
        ALTER TABLE dbo.properties DROP CONSTRAINT DF_properties_electric_mode;
        ALTER TABLE dbo.properties DROP COLUMN electric_mode;
    END

    IF COL_LENGTH(N'dbo.rental_contracts', N'water_fixed_price') IS NOT NULL ALTER TABLE dbo.rental_contracts DROP COLUMN water_fixed_price;
    IF COL_LENGTH(N'dbo.rental_contracts', N'water_mode') IS NOT NULL
    BEGIN
        ALTER TABLE dbo.rental_contracts DROP CONSTRAINT CK_rental_contracts_water_mode;
        ALTER TABLE dbo.rental_contracts DROP CONSTRAINT DF_rental_contracts_water_mode;
        ALTER TABLE dbo.rental_contracts DROP COLUMN water_mode;
    END
    IF COL_LENGTH(N'dbo.rental_contracts', N'electric_mode') IS NOT NULL
    BEGIN
        ALTER TABLE dbo.rental_contracts DROP CONSTRAINT CK_rental_contracts_electric_mode;
        ALTER TABLE dbo.rental_contracts DROP CONSTRAINT DF_rental_contracts_electric_mode;
        ALTER TABLE dbo.rental_contracts DROP COLUMN electric_mode;
    END
    IF COL_LENGTH(N'dbo.rental_contracts', N'moved_in_on') IS NOT NULL ALTER TABLE dbo.rental_contracts DROP COLUMN moved_in_on;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF @@TRANCOUNT > 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH
GO
