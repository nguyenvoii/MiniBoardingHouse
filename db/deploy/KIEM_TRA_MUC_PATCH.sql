-- KIEM TRA CSDL DANG O PATCH SO MAY (chi DOC, khong sua gi). Chay vao dung CSDL cua ung dung:
--   sqlcmd -S <may-chu> -d <ten-CSDL> -U <tai-khoan> -P <mat-khau> -C -f 65001 -b -I -i KIEM_TRA_MUC_PATCH.sql
-- Ket qua: moi patch tu 29 den 34 la "da chay" hay "CHUA chay", va dong ket luan cho biet nen chay file nao.
-- Neu ca patch 29 cung CHUA chay thi chay thang patch_tong_hop_01_34.sql (chay lai an toan, patch nao co roi thi bo qua).
SET NOCOUNT ON;

DECLARE @p TABLE (n INT, ten VARCHAR(60), da BIT);
INSERT INTO @p VALUES
 (29, 'rent_billing_mode (thu tien phong truoc/sau)', CASE WHEN COL_LENGTH('dbo.properties', 'rent_billing_mode') IS NOT NULL THEN 1 ELSE 0 END),
 (30, 'khach luu tru ngan han', CASE WHEN OBJECT_ID('dbo.short_stay_guests', 'U') IS NOT NULL THEN 1 ELSE 0 END),
 (31, 'dieu khoan dien nuoc mac dinh cua khu', CASE WHEN COL_LENGTH('dbo.properties', 'default_electric_terms') IS NOT NULL THEN 1 ELSE 0 END),
 (32, 'don gia dien nuoc ghi trong hop dong', CASE WHEN COL_LENGTH('dbo.rental_contracts', 'electric_unit_price') IS NOT NULL THEN 1 ELSE 0 END),
 (33, 'mau hop dong 9 Dieu', CASE WHEN EXISTS (SELECT 1 FROM dbo.contract_templates WHERE template_name LIKE N'%9 %u%') THEN 1 ELSE 0 END),
 (34, 'cach tinh dien nuoc, ngay vao o, bien so chuan hoa',
      CASE WHEN COL_LENGTH('dbo.rental_contracts', 'moved_in_on') IS NOT NULL AND COL_LENGTH('dbo.rental_contracts', 'water_mode') IS NOT NULL
            AND COL_LENGTH('dbo.tenant_vehicles', 'plate_normalized') IS NOT NULL THEN 1 ELSE 0 END);

SELECT 'patch ' + CAST(n AS VARCHAR(3)) AS patch, ten AS noi_dung, CASE WHEN da = 1 THEN 'da chay' ELSE 'CHUA chay' END AS trang_thai
FROM @p ORDER BY n;

DECLARE @first INT = (SELECT MIN(n) FROM @p WHERE da = 0);
IF @first IS NULL
    PRINT 'KET LUAN: da co day du den patch 34. Khong can chay them gi.';
ELSE IF @first = 29
    PRINT 'KET LUAN: chua co patch 29. Chay patch_tong_hop_01_34.sql (an toan, patch nao co roi thi bo qua).';
ELSE IF @first = 34
    PRINT 'KET LUAN: da den patch 33. Chi can chay mot file: db/patch_34_utility_modes_moved_in_plate.sql (hoac patch_tong_hop_01_34.sql cung duoc).';
ELSE
    PRINT 'KET LUAN: da den patch ' + CAST(@first - 1 AS VARCHAR(3)) + '. Chi can chay tu patch ' + CAST(@first AS VARCHAR(3))
        + ' den 34 (cac file db/patch_NN_*.sql theo thu tu), hoac chay patch_tong_hop_01_34.sql cung duoc.';
