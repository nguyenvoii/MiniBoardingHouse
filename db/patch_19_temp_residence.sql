SET XACT_ABORT ON;
BEGIN TRANSACTION;

IF COL_LENGTH(N'dbo.rental_contracts', N'temp_residence_registered_on') IS NULL
    ALTER TABLE dbo.rental_contracts ADD temp_residence_registered_on DATE NULL;
IF COL_LENGTH(N'dbo.rental_contracts', N'temp_residence_move_in_on') IS NULL
    ALTER TABLE dbo.rental_contracts ADD temp_residence_move_in_on DATE NULL;
IF COL_LENGTH(N'dbo.rental_contracts', N'temp_residence_exempt') IS NULL
    ALTER TABLE dbo.rental_contracts ADD temp_residence_exempt BIT NULL;
IF COL_LENGTH(N'dbo.rental_contracts', N'temp_residence_note') IS NULL
    ALTER TABLE dbo.rental_contracts ADD temp_residence_note NVARCHAR(255) NULL;
IF COL_LENGTH(N'dbo.room_residents', N'temp_residence_exempt') IS NULL
    ALTER TABLE dbo.room_residents ADD temp_residence_exempt BIT NULL;
IF COL_LENGTH(N'dbo.room_residents', N'temp_residence_note') IS NULL
    ALTER TABLE dbo.room_residents ADD temp_residence_note NVARCHAR(255) NULL;

IF COL_LENGTH(N'dbo.room_residents', N'temp_residence_move_in_on') IS NULL
    ALTER TABLE dbo.room_residents ADD temp_residence_move_in_on DATE NULL;

COMMIT TRANSACTION;
