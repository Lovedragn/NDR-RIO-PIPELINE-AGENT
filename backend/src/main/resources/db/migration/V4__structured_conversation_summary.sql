-- Structured conversation summary fields (H2 PostgreSQL-mode & PostgreSQL 15+ compatible)
ALTER TABLE conversations ADD COLUMN summary_preferred_date VARCHAR(32);
ALTER TABLE conversations ADD COLUMN summary_preferred_slot VARCHAR(32);
ALTER TABLE conversations ADD COLUMN summary_open_issue VARCHAR(255);
ALTER TABLE conversations ADD COLUMN summary_customer_tone VARCHAR(64);
ALTER TABLE conversations ADD COLUMN summary_resolved_facts VARCHAR(1000);
ALTER TABLE conversations ADD COLUMN summary_json VARCHAR(2000);
