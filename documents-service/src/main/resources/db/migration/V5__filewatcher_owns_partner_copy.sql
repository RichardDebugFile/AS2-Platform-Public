ALTER TABLE documents DROP CONSTRAINT ck_documents_copy;
ALTER TABLE documents ADD CONSTRAINT ck_documents_copy
    CHECK (partner_copy_status IN ('COPIED', 'PENDING', 'WATCHER_MANAGED'));
