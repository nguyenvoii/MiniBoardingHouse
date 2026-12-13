-- PATCH TONG HOP: chay 1 lan cho DB cu, gom cac patch ben duoi, an toan chay lai nhieu lan.
-- Cuoi file la phan KIEM TRA: in ra tung muc con THIEU (khong co dong nao = DB da du cho cac use case hien tai).
-- Cach chay (PHAI dung thu muc db/ vi :r doc file theo duong dan tuong doi):
--   cd db
--   sqlcmd -S localhost -E -C -f 65001 -b -I -i patch_all.sql
-- Dung SSMS/Azure Data Studio: bat che do SQLCMD roi mo file nay tu thu muc db/.
-- Them patch moi: them 1 dong :r o duoi + 1 dong vao bang kiem tra.
:on error exit
USE [MiniBoardingHouseDB];
GO
:r patch_01_users_unique.sql
:r patch_02_checkin_inspections.sql
:r patch_03_must_change_password.sql
:r patch_04_fee_per_contract.sql
:r patch_05_incident_categories.sql
:r patch_06_room_types.sql
:r patch_07_assign_room_types.sql
:r patch_08_standard_furnishings.sql
:r patch_09_room_meter_changes.sql
:r patch_10_guest_booking_holds.sql
:r patch_11_room_cleaning_status.sql
:r patch_12_tenant_residence_dates.sql
:r patch_13_contract_service_terms.sql
:r patch_14_transfer_closing_reading.sql
:r patch_15_segmented_meter_readings.sql
:r patch_16_job_settings.sql
:r patch_17_resident_stay_info.sql
:r patch_18_resident_id_card.sql
:r patch_19_temp_residence.sql
:r patch_20_repair_prices.sql
:r patch_21_payment_pending_cancelled.sql
:r patch_22_receipt_contract_link.sql
:r patch_23_room_one_live_contract.sql
:r patch_24_contract_workflow.sql
:r patch_25_contract_addenda.sql
:r patch_26_repair_charge.sql
:r patch_27_signed_scans.sql
:r patch_28_contract_charges.sql
:r patch_29_rent_billing_mode.sql
:r patch_30_short_stay.sql
:r patch_31_default_utility_terms.sql
:r patch_32_contract_utility_prices.sql
:r patch_33_contract_template_9_dieu.sql
:r patch_34_utility_modes_moved_in_plate.sql
GO
USE [MiniBoardingHouseDB];
GO

-- KIEM TRA: moi dong ket qua = 1 muc con thieu (lien quan patch nao).
SET NOCOUNT ON;
SELECT x.patch AS patch_con_thieu, x.tbl AS bang, x.col AS cot
FROM (VALUES
    ('02', 'checkin_inspections', NULL),
    ('03', 'users', 'must_change_password'),
    ('06', 'room_types', NULL),
    ('07', 'rooms', 'room_type_id'),
    ('08', 'standard_furnishings', NULL),
    ('09', 'room_meter_changes', NULL),
    ('10', 'booking_requests', 'guest_name'),
    ('10', 'booking_requests', 'guest_phone'),
    ('10', 'booking_requests', 'hold_until'),
    ('10', 'rooms', 'held_booking_id'),
    ('12', 'tenants', 'residence_start_date'),
    ('12', 'tenants', 'residence_end_date'),
    ('13', 'rental_contracts', 'service_terms'),
    ('14', 'meter_readings', 'closing_contract_id'),
    ('16', 'job_settings', NULL),
    ('17', 'room_residents', 'date_of_birth'),
    ('17', 'room_residents', 'permanent_address'),
    ('17', 'room_residents', 'temp_residence_registered_on'),
    ('18', 'room_residents', 'id_front_image_url'),
    ('18', 'room_residents', 'id_back_image_url'),
    ('19', 'rental_contracts', 'temp_residence_registered_on'),
    ('19', 'rental_contracts', 'temp_residence_move_in_on'),
    ('19', 'rental_contracts', 'temp_residence_exempt'),
    ('19', 'rental_contracts', 'temp_residence_note'),
    ('19', 'room_residents', 'temp_residence_move_in_on'),
    ('19', 'room_residents', 'temp_residence_exempt'),
    ('19', 'room_residents', 'temp_residence_note'),
    ('20', 'repair_prices', NULL),
    ('20', 'maintenance_requests', 'priced_items'),
    ('22', 'receipt_vouchers', 'contract_id'),
    ('24', 'rental_contracts', 'handover_date'),
    ('24', 'rental_contracts', 'actual_end_date'),
    ('24', 'rental_contracts', 'payment_method'),
    ('24', 'properties', 'landlord_name'),
    ('24', 'properties', 'landlord_address'),
    ('24', 'properties', 'landlord_identity_number'),
    ('24', 'properties', 'landlord_phone'),
    ('24', 'properties', 'house_rules'),
    ('24', 'contract_versions', NULL),
    ('24', 'contract_signatures', NULL),
    ('24', 'contract_change_requests', NULL),
    ('25', 'contract_addenda', NULL),
    ('26', 'maintenance_requests', NULL),
    ('26', 'maintenance_requests', 'charge_to'),
    ('26', 'maintenance_requests', 'charge_reason'),
    ('26', 'maintenance_requests', 'charge_confirmed_by'),
    ('26', 'maintenance_requests', 'charge_confirmed_at'),
    ('26', 'maintenance_requests', 'reject_reason'),
    ('26', 'fee_item_details', NULL),
    ('26', 'fee_item_details', 'source_request_id'),
    ('26', 'contract_templates', NULL),
    ('27', 'invoice_scans', NULL),
    ('27', 'invoice_scans', 'scan_id'),
    ('27', 'invoice_scans', 'invoice_id'),
    ('27', 'invoice_scans', 'file_url'),
    ('27', 'invoice_scans', 'original_name'),
    ('27', 'invoice_scans', 'uploaded_by'),
    ('27', 'invoice_scans', 'uploaded_at'),
    ('27', 'invoice_scans', 'note'),
    ('28', 'contract_charges', 'charge_id'),
    ('28', 'fee_item_details', 'source_charge_id'),
    ('29', 'properties', 'rent_billing_mode'),
    ('29', 'properties', 'refund_unused_rent'),
    ('29', 'monthly_billing_periods', 'rent_billing_mode'),
    ('29', 'fee_item_details', 'meter_reading_id'),
    ('29', 'deposit_refund_vouchers', 'unused_rent_credit'),
    ('29', 'deposit_refund_vouchers', 'unused_rent_days'),
    ('29', 'deposit_refund_vouchers', 'final_electric_amount'),
    ('29', 'deposit_refund_vouchers', 'final_water_amount'),
    ('29', 'deposit_refund_vouchers', 'utility_from_date'),
    ('29', 'deposit_refund_vouchers', 'utility_to_date'),
    ('30', 'short_stay_guests', NULL),
    ('30', 'rental_contracts', 'residence_reminded_on'),
    ('31', 'properties', 'default_electric_terms'),
    ('31', 'properties', 'default_water_terms'),
    ('32', 'rental_contracts', 'electric_unit_price'),
    ('32', 'rental_contracts', 'water_unit_price'),
    ('32', 'rental_contracts', 'rent_increase_notice_days'),
    ('32', 'rental_contracts', 'handover_electric_meter'),
    ('32', 'rental_contracts', 'handover_water_meter'),
    ('32', 'contract_addenda', 'new_electric_price'),
    ('32', 'contract_addenda', 'new_water_price'),
    ('32', 'booking_requests', 'deposit_outcome'),
    ('32', 'booking_requests', 'deposit_outcome_note'),
    ('32', 'booking_requests', 'deposit_outcome_at'),
    ('32', 'monthly_billing_periods', 'utility_provider_bill')
) AS x(patch, tbl, col)
WHERE (x.col IS NULL AND OBJECT_ID('dbo.' + x.tbl, 'U') IS NULL)
   OR (x.col IS NOT NULL AND COL_LENGTH('dbo.' + x.tbl, x.col) IS NULL)
UNION ALL
SELECT '33', 'contract_templates', 'thieu mau Hop dong thue phong tro (mau 9 Dieu)'
WHERE EXISTS (SELECT 1 FROM contract_templates)
    AND NOT EXISTS (SELECT 1 FROM contract_templates WHERE template_name = N'Hợp đồng thuê phòng trọ (mẫu 9 Điều)')
UNION ALL
SELECT '05', 'incident_categories', 'thieu nhom su co INCIDENT (can >= 7)'
WHERE (SELECT COUNT(*) FROM incident_categories WHERE category_type = 'INCIDENT') < 7
UNION ALL
SELECT '04', 'calculated_monthly_fees', 'thieu UQ_period_room_contract_calculated'
WHERE NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = 'UQ_period_room_contract_calculated')
UNION ALL
SELECT '15', 'meter_readings', 'thieu UQ_period_room_contract_reading'
WHERE NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = 'UQ_period_room_contract_reading')
UNION ALL
SELECT '21', 'payment_transactions', 'thieu UX_payment_transactions_code'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE object_id = OBJECT_ID(N'dbo.payment_transactions') AND name = 'UX_payment_transactions_code'
        AND is_unique = 1 AND has_filter = 1 AND is_disabled = 0
)
UNION ALL
SELECT '22', 'receipt_vouchers', 'thieu FK_receipt_vouchers_contract'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.foreign_keys
    WHERE parent_object_id = OBJECT_ID(N'dbo.receipt_vouchers') AND name = N'FK_receipt_vouchers_contract'
)
UNION ALL
SELECT '24', 'rental_contracts', 'thieu status NVARCHAR(21) hoac CK_rental_contracts_status'
WHERE ISNULL(COL_LENGTH(N'dbo.rental_contracts', N'status'), 0) < 42
    OR NOT EXISTS (
        SELECT 1 FROM sys.check_constraints
        WHERE parent_object_id = OBJECT_ID(N'dbo.rental_contracts') AND name = N'CK_rental_contracts_status'
            AND is_disabled = 0 AND is_not_trusted = 0
    )
UNION ALL
SELECT '24', 'rental_contracts', 'thieu UX_rental_contracts_room_occupying voi du 7 trang thai chiem phong'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE object_id = OBJECT_ID(N'dbo.rental_contracts') AND name = N'UX_rental_contracts_room_occupying'
        AND is_unique = 1 AND has_filter = 1 AND is_disabled = 0
        AND filter_definition LIKE N'%''DRAFT''%'
        AND filter_definition LIKE N'%''PENDING_TENANT_SIGN''%'
        AND filter_definition LIKE N'%''CHANGE_REQUESTED''%'
        AND filter_definition LIKE N'%''PENDING_LANDLORD_SIGN''%'
        AND filter_definition LIKE N'%''ACTIVE''%'
        AND filter_definition LIKE N'%''EXPIRING_SOON''%'
        AND filter_definition LIKE N'%''EXPIRED''%'
        AND filter_definition NOT LIKE N'%''TERMINATED''%'
        AND filter_definition NOT LIKE N'%''CANCELLED''%'
)
UNION ALL
SELECT '24', x.tbl, 'thieu ' + x.index_name
FROM (VALUES
    ('contract_versions', 'UQ_contract_versions_contract_version'),
    ('contract_signatures', 'UQ_contract_signatures_contract_version_addendum_party')
) AS x(tbl, index_name)
WHERE NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE object_id = OBJECT_ID('dbo.' + x.tbl) AND name = x.index_name
        AND is_unique = 1 AND has_filter = 0 AND is_disabled = 0
)
UNION ALL
SELECT '25', x.tbl, 'thieu ' + x.fk_name
FROM (VALUES
    ('contract_addenda', 'rental_contracts', 'FK_contract_addenda_contract'),
    ('contract_addenda', 'users', 'FK_contract_addenda_created_by'),
    ('contract_signatures', 'contract_addenda', 'FK_contract_signatures_addendum')
) AS x(tbl, target_tbl, fk_name)
WHERE NOT EXISTS (
    SELECT 1 FROM sys.foreign_keys
    WHERE parent_object_id = OBJECT_ID('dbo.' + x.tbl) AND referenced_object_id = OBJECT_ID('dbo.' + x.target_tbl)
        AND name = x.fk_name AND is_disabled = 0 AND is_not_trusted = 0
)
UNION ALL
SELECT '25', 'contract_addenda', 'thieu UQ_contract_addenda_contract_no'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE object_id = OBJECT_ID(N'dbo.contract_addenda') AND name = N'UQ_contract_addenda_contract_no'
        AND is_unique = 1 AND has_filter = 0 AND is_disabled = 0
)
UNION ALL
SELECT '26', 'maintenance_requests', 'thieu ' + x.check_name
FROM (VALUES
    ('CK_maintenance_requests_status', N'%''REJECTED''%'),
    ('CK_maintenance_requests_charge_to', N'%''UNDECIDED''%')
) AS x(check_name, required_value)
WHERE NOT EXISTS (
    SELECT 1 FROM sys.check_constraints
    WHERE parent_object_id = OBJECT_ID(N'dbo.maintenance_requests') AND name = x.check_name
        AND is_disabled = 0 AND is_not_trusted = 0 AND definition LIKE x.required_value
)
UNION ALL
SELECT '26', x.tbl, 'thieu ' + x.fk_name
FROM (VALUES
    ('maintenance_requests', 'users', 'FK_maintenance_requests_charge_confirmed_by'),
    ('fee_item_details', 'maintenance_requests', 'FK_fee_item_details_source_request')
) AS x(tbl, target_tbl, fk_name)
WHERE NOT EXISTS (
    SELECT 1 FROM sys.foreign_keys
    WHERE parent_object_id = OBJECT_ID('dbo.' + x.tbl) AND referenced_object_id = OBJECT_ID('dbo.' + x.target_tbl)
        AND name = x.fk_name AND is_disabled = 0 AND is_not_trusted = 0 AND delete_referential_action = 0
)
UNION ALL
SELECT '26', 'fee_item_details', 'thieu UX_fee_item_source_request'
WHERE NOT EXISTS (
    SELECT 1
    FROM sys.indexes AS i
    JOIN sys.index_columns AS c ON c.object_id = i.object_id AND c.index_id = i.index_id
    WHERE i.object_id = OBJECT_ID(N'dbo.fee_item_details') AND i.name = N'UX_fee_item_source_request'
        AND i.is_unique = 1 AND i.has_filter = 1 AND i.is_disabled = 0
        AND CHARINDEX(N'[source_request_id] IS NOT NULL', i.filter_definition) > 0
        AND c.key_ordinal > 0
    GROUP BY i.object_id, i.index_id
    HAVING COUNT(*) = 1 AND MAX(COL_NAME(i.object_id, c.column_id)) = N'source_request_id'
)
UNION ALL
SELECT '26', 'contract_templates', N'thiếu điều khoản chi phí sửa chữa trong mẫu mặc định'
WHERE EXISTS (
    SELECT 1 FROM dbo.contract_templates
    WHERE is_default = 1
        AND terms_content COLLATE Latin1_General_100_CI_AS NOT LIKE N'%chi phí sửa chữa%'
)
UNION ALL
SELECT '27', 'contract_signatures', 'thieu CK_contract_signatures_method voi gia tri PAPER'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.check_constraints
    WHERE parent_object_id = OBJECT_ID(N'dbo.contract_signatures')
        AND name = N'CK_contract_signatures_method' AND definition LIKE N'%''PAPER''%'
        AND is_disabled = 0 AND is_not_trusted = 0
)
UNION ALL
SELECT '27', 'invoice_scans', 'thieu IX_invoice_scans_invoice'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE object_id = OBJECT_ID(N'dbo.invoice_scans') AND name = N'IX_invoice_scans_invoice' AND is_disabled = 0
)
UNION ALL
SELECT '27', 'invoice_scans', 'thieu ' + x.fk_name
FROM (VALUES
    ('invoices', 'FK_invoice_scans_invoice'),
    ('users', 'FK_invoice_scans_uploader')
) AS x(target_tbl, fk_name)
WHERE NOT EXISTS (
    SELECT 1 FROM sys.foreign_keys
    WHERE parent_object_id = OBJECT_ID(N'dbo.invoice_scans') AND referenced_object_id = OBJECT_ID('dbo.' + x.target_tbl)
        AND name = x.fk_name AND is_disabled = 0 AND is_not_trusted = 0
)
UNION ALL
SELECT '28', 'fee_item_details', 'thieu FK_fee_item_details_source_charge'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.foreign_keys
    WHERE parent_object_id = OBJECT_ID(N'dbo.fee_item_details')
        AND referenced_object_id = OBJECT_ID(N'dbo.contract_charges')
        AND name = N'FK_fee_item_details_source_charge' AND is_disabled = 0 AND is_not_trusted = 0
)
UNION ALL
SELECT '28', 'fee_item_details', 'thieu UX_fee_item_source_charge'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE object_id = OBJECT_ID(N'dbo.fee_item_details') AND name = N'UX_fee_item_source_charge'
        AND is_unique = 1 AND has_filter = 1 AND is_disabled = 0
)
UNION ALL
SELECT '28', 'fee_item_details', 'item_name ngan hon nvarchar(220)'
WHERE ISNULL(COL_LENGTH(N'dbo.fee_item_details', N'item_name'), 0) < 440
UNION ALL
SELECT '34', t.tbl, 'thieu cot ' + t.col
FROM (VALUES
    ('rental_contracts', 'moved_in_on'), ('rental_contracts', 'electric_mode'), ('rental_contracts', 'water_mode'),
    ('rental_contracts', 'water_fixed_price'), ('properties', 'electric_mode'), ('properties', 'water_mode'),
    ('properties', 'water_fixed_price'), ('properties', 'shared_allocation'), ('rooms', 'electric_mode'),
    ('rooms', 'water_mode'), ('rooms', 'water_fixed_price'), ('tenant_vehicles', 'plate_normalized'),
    ('tenant_vehicles', 'resident_id')
) AS t(tbl, col)
WHERE COL_LENGTH('dbo.' + t.tbl, t.col) IS NULL
UNION ALL
SELECT '34', 'tenant_vehicles', 'thieu UX_tenant_vehicles_plate_norm'
WHERE NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE object_id = OBJECT_ID(N'dbo.tenant_vehicles') AND name = N'UX_tenant_vehicles_plate_norm'
        AND is_unique = 1 AND has_filter = 1 AND is_disabled = 0
);

IF @@ROWCOUNT = 0 PRINT N'DU: DB da co day du doi tuong cua cac patch.';
ELSE PRINT N'THIEU: xem cac dong o tren, roi bao Phi.';
GO
