package com.example.back.story;

/**
 * An error or a warning found while analysing a story PDF (docs/convention-pdf.md, section 9).
 *
 * @param code stable identifier of the problem, for the front
 * @param page first page concerned, or null for the whole document
 * @param text text of the PDF at fault, or null
 * @param rule rule of the convention that applies, in French
 * @param message full message for the administrator, in French
 */
public record ImportIssue(String code, Integer page, String text, String rule, String message) {

    public static final String UNREADABLE_PDF = "UNREADABLE_PDF";
    public static final String PROTECTED_PDF = "PROTECTED_PDF";
    public static final String NO_TEXT = "NO_TEXT";
    public static final String NO_CHARACTER_NAME = "NO_CHARACTER_NAME";
    public static final String UNKNOWN_CHARACTER = "UNKNOWN_CHARACTER";
    public static final String UNUSED_CHARACTER = "UNUSED_CHARACTER";
    public static final String NAME_WITHOUT_LINE = "NAME_WITHOUT_LINE";
    public static final String BRACKETS = "BRACKETS";
    public static final String UNREADABLE_IMAGE = "UNREADABLE_IMAGE";
    public static final String SIMILAR_NAMES = "SIMILAR_NAMES";

    public static final String RULE_READABLE = "PDF lisible contenant du texte (section 9)";
    public static final String RULE_NAMES = "Noms de personnages (section 3)";
    public static final String RULE_LINES = "Répliques (section 2)";
    public static final String RULE_AUDIO = "Crochets réservés à l'audio (section 7)";
    public static final String RULE_IMAGES = "Images (section 5)";
}
