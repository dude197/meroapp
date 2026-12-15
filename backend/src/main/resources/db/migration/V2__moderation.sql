ALTER TABLE events ADD COLUMN IF NOT EXISTS moderation_status VARCHAR(20) NOT NULL DEFAULT 'approved';
ALTER TABLE events ADD COLUMN IF NOT EXISTS moderation_comment TEXT;
ALTER TABLE events ADD COLUMN IF NOT EXISTS moderated_by UUID;
ALTER TABLE events ADD COLUMN IF NOT EXISTS moderated_at TIMESTAMP;
ALTER TABLE events DROP CONSTRAINT IF EXISTS events_moderated_by_fkey;
ALTER TABLE events ADD CONSTRAINT events_moderated_by_fkey
    FOREIGN KEY(moderated_by) REFERENCES users(id) ON DELETE SET NULL;

ALTER TABLE messages ADD COLUMN IF NOT EXISTS is_hidden BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE messages ADD COLUMN IF NOT EXISTS moderation_reason TEXT;
ALTER TABLE messages ADD COLUMN IF NOT EXISTS moderated_by UUID;
ALTER TABLE messages ADD COLUMN IF NOT EXISTS moderated_at TIMESTAMP;
ALTER TABLE messages DROP CONSTRAINT IF EXISTS messages_moderated_by_fkey;
ALTER TABLE messages ADD CONSTRAINT messages_moderated_by_fkey
    FOREIGN KEY(moderated_by) REFERENCES users(id) ON DELETE SET NULL;
