-- Tách giao dịch đang chờ và đã đóng khỏi giao dịch thất bại và đảo tiền.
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

    IF EXISTS (
        SELECT transaction_code
        FROM dbo.payment_transactions
        WHERE transaction_code IS NOT NULL
        GROUP BY transaction_code
        HAVING COUNT(*) > 1
    )
    BEGIN
        SELECT transaction_code, COUNT(*) AS duplicate_count
        FROM dbo.payment_transactions
        WHERE transaction_code IS NOT NULL
        GROUP BY transaction_code
        HAVING COUNT(*) > 1
        ORDER BY transaction_code;
        RAISERROR(N'Có mã giao dịch trùng. Dừng patch để kiểm tra các mã đã liệt kê.', 16, 1);
    END;

    DECLARE @paymentTable INT = OBJECT_ID(N'dbo.payment_transactions', N'U');
    -- CHECK mới đánh dấu dữ liệu cũ đã được phân loại. Các lần chạy sau giữ nguyên FAILED mới.
    IF NOT EXISTS (
        SELECT 1 FROM sys.check_constraints
        WHERE parent_object_id = @paymentTable AND name = N'CK_payment_transactions_status'
    )
    BEGIN
        DECLARE @dropChecks NVARCHAR(MAX) = N'';
        SELECT @dropChecks += N'ALTER TABLE dbo.payment_transactions DROP CONSTRAINT ' + QUOTENAME(name) + N';'
        FROM sys.check_constraints
        WHERE parent_object_id = @paymentTable
            AND (parent_column_id = COLUMNPROPERTY(@paymentTable, N'status', 'ColumnId')
                OR (parent_column_id = 0 AND definition LIKE N'%[[]status[]]%'
                    AND definition LIKE N'%''SUCCESS''%' AND definition LIKE N'%''FAILED''%'
                    AND definition LIKE N'%''REVERSED''%'));
        IF @dropChecks <> N''
            EXEC sys.sp_executesql @dropChecks;

        EXEC sys.sp_executesql N'ALTER TABLE dbo.payment_transactions WITH CHECK
            ADD CONSTRAINT CK_payment_transactions_status
            CHECK ([status] IN (''SUCCESS'', ''PENDING'', ''FAILED'', ''REVERSED'', ''CANCELLED''));';

        UPDATE dbo.payment_transactions
        SET [status] = 'PENDING'
        WHERE [status] = 'FAILED' AND payment_method IN ('QR_CODE', 'GATEWAY', 'BANK_TRANSFER');

        UPDATE t
        SET [status] = 'CANCELLED'
        FROM dbo.payment_transactions AS t
        WHERE t.[status] = 'REVERSED' AND t.payment_method IN ('QR_CODE', 'GATEWAY', 'BANK_TRANSFER')
            AND t.transaction_code IS NOT NULL AND t.transaction_code <> ''
            AND EXISTS (
                SELECT 1
                FROM dbo.user_activity_logs AS l
                WHERE l.action_type = 'CANCEL_PENDING_PAYMENT'
                    -- So khớp toàn bộ mã ở vị trí ghi mã giao dịch của nhật ký cũ.
                    AND CHARINDEX(N'Dong giao dich cho ' + t.transaction_code + N' cua hoa don ', l.[description]) = 1
            );
    END;

    IF NOT EXISTS (
        SELECT 1 FROM sys.indexes
        WHERE object_id = @paymentTable AND name = N'UX_payment_transactions_code'
    )
        CREATE UNIQUE INDEX UX_payment_transactions_code
            ON dbo.payment_transactions (transaction_code) WHERE transaction_code IS NOT NULL;

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;

PRINT N'Giao dịch REVERSED qua kênh chờ còn cần đối chiếu (mã giao dịch, số tiền):';
SELECT transaction_code, amount_paid
FROM dbo.payment_transactions
WHERE [status] = 'REVERSED' AND payment_method IN ('QR_CODE', 'GATEWAY', 'BANK_TRANSFER')
ORDER BY transaction_id;
GO
