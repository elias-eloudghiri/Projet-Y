package com.example.back.story;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Content of the stories, stored as JSONB next to them (table story_contents). */
@Repository
@RequiredArgsConstructor
public class StoryContentRepository {

    private static final TypeReference<List<StoryBlock>> BLOCKS = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final JsonMapper json;

    /** To be called in the transaction that saves the story. */
    void save(UUID storyId, List<StoryBlock> blocks) {
        jdbc.sql("INSERT INTO story_contents (story_id, blocks) VALUES (?, ?::jsonb)")
                .params(storyId, json.writerFor(BLOCKS).writeValueAsString(blocks))
                .update();
    }

    /** Empty for a story imported before its PDF was analysed. */
    public Optional<List<StoryBlock>> find(UUID storyId) {
        return jdbc.sql("SELECT blocks::text FROM story_contents WHERE story_id = ?")
                .param(storyId)
                .query(String.class)
                .optional()
                .map(blocks -> json.readValue(blocks, BLOCKS));
    }
}
