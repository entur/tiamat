ALTER TABLE IF EXISTS quay
    ADD COLUMN platform_height numeric(10, 2),
    ADD COLUMN length numeric(10, 2),
    ADD COLUMN width numeric(10, 2);

ALTER TABLE IF EXISTS accessibility_limitation
    ADD COLUMN tactile_guidance_available varchar(255);
