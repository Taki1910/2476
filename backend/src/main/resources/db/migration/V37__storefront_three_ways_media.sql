ALTER TABLE storefront_section DROP CONSTRAINT CK_storefront_section_media;

ALTER TABLE storefront_section ADD CONSTRAINT CK_storefront_section_media CHECK(
    media_key IS NULL OR media_key IN ('COURT_CLASSIC','METRO_RUNNER','STUDIO_LOW','TRAIL_FORM',
        'AFTER_DARK','DAILY_CANVAS','COURT_HIGH','PACE_KNIT','THREE_WAYS_HOME')
);
