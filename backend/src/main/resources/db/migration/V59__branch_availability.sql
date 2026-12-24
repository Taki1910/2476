ALTER TABLE org_branch ADD
    opens_at TIME(0) NOT NULL CONSTRAINT DF_branch_open DEFAULT '09:00',
    closes_at TIME(0) NOT NULL CONSTRAINT DF_branch_close DEFAULT '21:00';
ALTER TABLE org_location ADD
    show_branch_stock BIT NOT NULL CONSTRAINT DF_location_show_branch_stock DEFAULT 0;
GO

ALTER TABLE org_branch ADD CONSTRAINT CK_branch_hours CHECK (
    opens_at < closes_at AND DATEPART(SECOND, opens_at) = 0 AND DATEPART(SECOND, closes_at) = 0
);

UPDATE l SET show_branch_stock = 1
FROM org_location l JOIN org_branch b ON b.id = l.branch_id
WHERE b.code = 'DEMO-A' AND l.code = 'DEMO-FLOOR';
