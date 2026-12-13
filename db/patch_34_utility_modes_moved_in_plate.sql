-- Cách tính điện nước theo khu/phòng, hợp đồng chụp lại cách tính, ngày vào ở thực tế, biển số chuẩn hóa, xe của người ở cùng.
-- Chạy lại an toàn nhiều lần. Hợp đồng đã có nhận 'BY_METER' nên số tiền phải thu không đổi.
-- Biển số trùng sau chuẩn hóa: patch DỪNG và liệt kê cặp trùng, không tự gộp. Dịch vụ tên Điện/Nước chỉ được liệt kê.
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

    -- Hợp đồng: ngày vào ở thực tế (khác handover_date là ngày lập biên bản bàn giao) và cách tính điện nước đã thỏa thuận
    IF COL_LENGTH(N'dbo.rental_contracts', N'moved_in_on') IS NULL
        ALTER TABLE dbo.rental_contracts ADD moved_in_on DATE NULL;
    IF COL_LENGTH(N'dbo.rental_contracts', N'electric_mode') IS NULL
        ALTER TABLE dbo.rental_contracts ADD electric_mode VARCHAR(12) NOT NULL
            CONSTRAINT DF_rental_contracts_electric_mode DEFAULT 'BY_METER'
            CONSTRAINT CK_rental_contracts_electric_mode CHECK (electric_mode IN ('BY_METER','SHARED'));
    IF COL_LENGTH(N'dbo.rental_contracts', N'water_mode') IS NULL
        ALTER TABLE dbo.rental_contracts ADD water_mode VARCHAR(12) NOT NULL
            CONSTRAINT DF_rental_contracts_water_mode DEFAULT 'BY_METER'
            CONSTRAINT CK_rental_contracts_water_mode CHECK (water_mode IN ('BY_METER','FIXED_ROOM','PER_PERSON','SHARED'));
    IF COL_LENGTH(N'dbo.rental_contracts', N'water_fixed_price') IS NULL
        ALTER TABLE dbo.rental_contracts ADD water_fixed_price DECIMAL(18,2) NULL;

    -- Khu trọ: cách tính mặc định + cách chia công tơ tổng
    IF COL_LENGTH(N'dbo.properties', N'electric_mode') IS NULL
        ALTER TABLE dbo.properties ADD electric_mode VARCHAR(12) NOT NULL
            CONSTRAINT DF_properties_electric_mode DEFAULT 'BY_METER'
            CONSTRAINT CK_properties_electric_mode CHECK (electric_mode IN ('BY_METER','SHARED'));
    IF COL_LENGTH(N'dbo.properties', N'water_mode') IS NULL
        ALTER TABLE dbo.properties ADD water_mode VARCHAR(12) NOT NULL
            CONSTRAINT DF_properties_water_mode DEFAULT 'BY_METER'
            CONSTRAINT CK_properties_water_mode CHECK (water_mode IN ('BY_METER','FIXED_ROOM','PER_PERSON','SHARED'));
    IF COL_LENGTH(N'dbo.properties', N'water_fixed_price') IS NULL
        ALTER TABLE dbo.properties ADD water_fixed_price DECIMAL(18,2) NULL;
    IF COL_LENGTH(N'dbo.properties', N'shared_allocation') IS NULL
        ALTER TABLE dbo.properties ADD shared_allocation VARCHAR(12) NOT NULL
            CONSTRAINT DF_properties_shared_allocation DEFAULT 'PER_RESIDENT'
            CONSTRAINT CK_properties_shared_allocation CHECK (shared_allocation IN ('PER_RESIDENT','PER_ROOM'));

    -- Phòng: để trống = theo khu
    IF COL_LENGTH(N'dbo.rooms', N'electric_mode') IS NULL
        ALTER TABLE dbo.rooms ADD electric_mode VARCHAR(12) NULL
            CONSTRAINT CK_rooms_electric_mode CHECK (electric_mode IN ('BY_METER','SHARED'));
    IF COL_LENGTH(N'dbo.rooms', N'water_mode') IS NULL
        ALTER TABLE dbo.rooms ADD water_mode VARCHAR(12) NULL
            CONSTRAINT CK_rooms_water_mode CHECK (water_mode IN ('BY_METER','FIXED_ROOM','PER_PERSON','SHARED'));
    IF COL_LENGTH(N'dbo.rooms', N'water_fixed_price') IS NULL
        ALTER TABLE dbo.rooms ADD water_fixed_price DECIMAL(18,2) NULL;

    -- Xe: biển số chuẩn hóa (chữ hoa, chỉ chữ và số) và xe của người ở cùng (tenant_id vẫn là người đứng tên hợp đồng)
    IF COL_LENGTH(N'dbo.tenant_vehicles', N'plate_normalized') IS NULL
        ALTER TABLE dbo.tenant_vehicles ADD plate_normalized VARCHAR(20) NULL;
    IF COL_LENGTH(N'dbo.tenant_vehicles', N'resident_id') IS NULL
        ALTER TABLE dbo.tenant_vehicles ADD resident_id INT NULL
            CONSTRAINT FK_tenant_vehicles_resident FOREIGN KEY REFERENCES dbo.room_residents(resident_id);

    -- Câu lệnh dùng cột mới phải chạy qua EXEC (cột chưa có lúc biên dịch cả lô)
    EXEC(N'
        UPDATE v SET plate_normalized = x.p
        FROM dbo.tenant_vehicles v
        CROSS APPLY (
            SELECT (SELECT UPPER(SUBSTRING(v.license_plate, n.n, 1))
                    FROM (VALUES (1),(2),(3),(4),(5),(6),(7),(8),(9),(10),(11),(12),(13),(14),(15),(16),(17),(18),(19),(20)) n(n)
                    WHERE n.n <= LEN(v.license_plate)
                      AND SUBSTRING(v.license_plate, n.n, 1) COLLATE Latin1_General_BIN2 LIKE ''[A-Za-z0-9]''
                    ORDER BY n.n FOR XML PATH('''')) AS p
        ) x
        WHERE v.plate_normalized IS NULL;');

    IF EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = OBJECT_ID(N'dbo.tenant_vehicles') AND name = N'UX_tenant_vehicles_plate_norm')
        PRINT N'Chi muc bien so chuan hoa da co.';
    ELSE
    BEGIN
        EXEC(N'
            IF EXISTS (SELECT 1 FROM dbo.tenant_vehicles WHERE plate_normalized IS NOT NULL
                       GROUP BY plate_normalized HAVING COUNT(*) > 1)
            BEGIN
                SELECT v.vehicle_id, v.tenant_id, v.license_plate, v.plate_normalized, v.is_active
                FROM dbo.tenant_vehicles v
                WHERE v.plate_normalized IN (SELECT plate_normalized FROM dbo.tenant_vehicles
                                             WHERE plate_normalized IS NOT NULL GROUP BY plate_normalized HAVING COUNT(*) > 1)
                ORDER BY v.plate_normalized, v.vehicle_id;
                THROW 51034, N''Co bien so trung nhau sau khi chuan hoa (xem danh sach o tren). Xu ly tay roi chay lai patch.'', 1;
            END
            CREATE UNIQUE INDEX UX_tenant_vehicles_plate_norm ON dbo.tenant_vehicles(plate_normalized)
                WHERE plate_normalized IS NOT NULL;');
    END

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF @@TRANCOUNT > 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH
GO

-- Chỉ liệt kê, KHÔNG sửa: dịch vụ đặt tên Điện/Nước. Hợp đồng cũ vẫn tính 'theo công tơ', dịch vụ này vẫn tính như trước.
SELECT property_id, rate_id, service_name, charge_type, unit_price, is_active
FROM dbo.property_service_rates
WHERE LTRIM(RTRIM(service_name)) COLLATE Vietnamese_CI_AI IN (N'Điện', N'Dien', N'Nước', N'Nuoc')
ORDER BY property_id, rate_id;
GO
