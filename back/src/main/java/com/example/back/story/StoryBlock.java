package com.example.back.story;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.util.List;
import java.util.UUID;

/**
 * A block of a story's content, in reading order: the type {@code StoryBlock} of the front
 * (front/src/api/stories.ts). Never carries a colour: it is derived from the attribution at display
 * time.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = StoryBlock.Line.class, name = "line"),
    @JsonSubTypes.Type(value = StoryBlock.Transition.class, name = "transition"),
    @JsonSubTypes.Type(value = StoryBlock.Image.class, name = "image")
})
public sealed interface StoryBlock {

    /**
     * A line, read by the players of its characters.
     *
     * @param characterIds ids of story_characters: one, several (« Yann et Rouge »), or all of them
     *     for a chorus
     * @param label shown instead of the names, in the normal text colour: « ??? » for a hidden
     *     identity, « Tout le monde »…
     * @param note shown after the names, in the normal text colour (« et une horde de robots »)
     * @param excludedCharacterIds « Tout le monde sauf Mike »: the players of these characters do
     *     not read
     * @param paragraphs one entry per paragraph
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Line(
            List<UUID> characterIds,
            String label,
            String note,
            List<UUID> excludedCharacterIds,
            List<String> paragraphs)
            implements StoryBlock {}

    /** Shown to everyone, read by no one (« Plus tard », « Ailleurs »…). */
    record Transition(String text) implements StoryBlock {}

    /**
     * An image of the story, at its place in the text.
     *
     * @param key object key of the image in the bucket; left out of the content sent to the
     *     players, who get the image by its number (GET /api/rooms/{code}/images/{number})
     * @param width width in pixels
     * @param height height in pixels
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Image(String key, int width, int height) implements StoryBlock {}
}
