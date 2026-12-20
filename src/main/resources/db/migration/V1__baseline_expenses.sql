-- V1: the ORIGINAL schema, exactly as Hibernate's ddl-auto=update created it.
-- Databases that already have this table are "baselined" at version 1 (see application.properties),
-- so this file only runs on a brand-new empty database.
CREATE TABLE expenses (
    id       BIGINT       NOT NULL AUTO_INCREMENT,
    title    VARCHAR(255),
    amount   DOUBLE,
    category VARCHAR(255),
    `date`   DATE,
    PRIMARY KEY (id)
);
