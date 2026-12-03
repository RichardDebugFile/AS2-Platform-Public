ALTER TABLE documents ADD COLUMN mdn_wait_since TIMESTAMP WITH TIME ZONE;
ALTER TABLE documents ADD COLUMN mdn_notice_count INTEGER NOT NULL DEFAULT 0;
CREATE INDEX ix_documents_mdn_wait ON documents (status, mdn_wait_since);

ALTER TABLE document_mdn ADD COLUMN delivery_mode VARCHAR(10);
ALTER TABLE document_mdn ADD COLUMN delivery_succeeded BOOLEAN;
