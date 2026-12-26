-- Content of a story, analysed from its PDF at import (US-03b, docs/convention-pdf.md): the list
-- of blocks shown in the reading view (type StoryBlock of the front). Character ids refer to
-- story_characters; images are object keys in the bucket. No colour: it comes from the attribution.
CREATE TABLE story_contents (
    story_id  UUID   PRIMARY KEY REFERENCES stories (id) ON DELETE CASCADE,
    blocks    JSONB  NOT NULL,
    CONSTRAINT story_contents_blocks_ck CHECK (jsonb_typeof(blocks) = 'array')
);
