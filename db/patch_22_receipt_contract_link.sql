-- Gắn phiếu thu cọc với hợp đồng.
SET XACT_ABORT ON;

BEGIN TRY
    BEGIN TRANSACTION;

    IF COL_LENGTH(N'dbo.receipt_vouchers', N'contract_id') IS NULL
        ALTER TABLE dbo.receipt_vouchers ADD contract_id INT NULL;

    -- Biên dịch sau khi cột mới đã có trong schema.
    IF NOT EXISTS (
        SELECT 1
        FROM sys.foreign_keys
        WHERE parent_object_id = OBJECT_ID(N'dbo.receipt_vouchers')
            AND name = N'FK_receipt_vouchers_contract'
    )
        EXEC sys.sp_executesql N'ALTER TABLE dbo.receipt_vouchers WITH CHECK
            ADD CONSTRAINT FK_receipt_vouchers_contract
            FOREIGN KEY (contract_id) REFERENCES dbo.rental_contracts(contract_id);';

    EXEC sys.sp_executesql N'
        UPDATE rv
        SET contract_id = c.contract_id
        FROM dbo.receipt_vouchers rv
        JOIN dbo.rental_contracts c ON rv.note LIKE N''Thu cọc hợp đồng '' + c.contract_code + N'' phòng %''
        WHERE rv.voucher_type = ''DEPOSIT'' AND rv.contract_id IS NULL;';

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO

PRINT N'Số phiếu thu cọc còn chưa gắn hợp đồng:';
SELECT COUNT(*) AS unlinked_deposit_count
FROM dbo.receipt_vouchers
WHERE voucher_type = 'DEPOSIT' AND contract_id IS NULL;
GO
