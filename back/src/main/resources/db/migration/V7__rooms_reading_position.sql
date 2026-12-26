-- Reading position (US-09): index of the current block in the content of the room's story
-- (story_contents.blocks), always a line once the reading has started. The number of blocks means
-- the end of the story. Part of the shared state: a change increases state_version.
ALTER TABLE rooms ADD COLUMN reading_position INTEGER NOT NULL DEFAULT 0;
ALTER TABLE rooms ADD CONSTRAINT rooms_reading_position_ck CHECK (reading_position >= 0);
