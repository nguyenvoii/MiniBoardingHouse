-- Mỗi phòng chỉ có một hợp đồng đang chiếm phòng.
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

    DECLARE @duplicateRooms TABLE (room_id INT, contract_count INT);

    -- Giữ dữ liệu ổn định từ lúc kiểm tra trùng đến khi tạo chỉ mục.
    INSERT INTO @duplicateRooms (room_id, contract_count)
    SELECT room_id, COUNT(*)
    FROM dbo.rental_contracts WITH (TABLOCKX, HOLDLOCK)
    WHERE [status] IN ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED')
    GROUP BY room_id
    HAVING COUNT(*) > 1;

    IF EXISTS (SELECT 1 FROM @duplicateRooms)
    BEGIN
        SELECT room_id, contract_count FROM @duplicateRooms ORDER BY room_id;
        RAISERROR(N'Có phòng có nhiều hơn một hợp đồng đang chiếm phòng. Xem danh sách room_id ở trên.', 16, 1);
    END;

    IF NOT EXISTS (
        SELECT 1 FROM sys.indexes
        WHERE object_id = OBJECT_ID(N'dbo.rental_contracts') AND name = N'UX_rental_contracts_room_occupying'
    )
        CREATE UNIQUE INDEX UX_rental_contracts_room_occupying
            ON dbo.rental_contracts (room_id)
            WHERE [status] IN ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED');

    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0
        ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO
