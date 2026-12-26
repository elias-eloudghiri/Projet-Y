package com.example.back.story;

import java.util.List;

/**
 * Reads a story PDF according to docs/convention-pdf.md: who speaks, the lines, the transitions and
 * the images. The PDF is never modified: the analysis adapts to its layout.
 */
public interface StoryParser {

    /**
     * Analyses the content of a story.
     *
     * @param pdf the PDF file
     * @param characters the declared characters, in story order (the narrator first): the indexes
     *     of the parsed lines refer to this list
     */
    StoryAnalysis parse(byte[] pdf, List<String> characters);

    /**
     * Finds the characters of a story, to pre-fill the import form, and reports the problems the
     * import would meet with them.
     *
     * @param narrator name of the narrator, always declared: left out of the result
     */
    CharacterDetection detectCharacters(byte[] pdf, String narrator);

    /**
     * @param images unique images of the content, referred to by {@link ParsedBlock.Image#index()}
     */
    record StoryAnalysis(
            List<ParsedBlock> blocks,
            List<ExtractedImage> images,
            List<ImportIssue> errors,
            List<ImportIssue> warnings) {}

    /**
     * @param characters names found in the PDF, in order of first appearance, narrator left out
     */
    record CharacterDetection(
            List<String> characters, List<ImportIssue> errors, List<ImportIssue> warnings) {}

    /** A block of content whose characters are indexes in the declared list. */
    sealed interface ParsedBlock {
        record Line(
                List<Integer> characters,
                String label,
                String note,
                List<Integer> excluded,
                List<String> paragraphs)
                implements ParsedBlock {}

        record Transition(String text) implements ParsedBlock {}

        record Image(int index) implements ParsedBlock {}
    }

    /**
     * @param extension file extension: jpg or png
     */
    record ExtractedImage(
            byte[] data, String contentType, String extension, int width, int height) {}
}
