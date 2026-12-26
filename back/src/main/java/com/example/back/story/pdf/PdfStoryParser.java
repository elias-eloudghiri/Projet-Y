package com.example.back.story.pdf;

import com.example.back.story.ImportIssue;
import com.example.back.story.StoryParser;
import com.example.back.story.pdf.CharacterResolver.Resolution;
import com.example.back.story.pdf.CharacterResolver.Speaker;
import com.example.back.story.pdf.PdfLayoutReader.Image;
import com.example.back.story.pdf.PdfLayoutReader.Layout;
import com.example.back.story.pdf.PdfLayoutReader.Line;
import com.example.back.story.pdf.PdfLayoutReader.Page;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.springframework.stereotype.Component;

/**
 * Reads a story PDF with Apache PDFBox according to docs/convention-pdf.md. Every element is
 * recognized from the real layout (font, bold, alignment, vertical gaps) with tolerances; the
 * margins and the centring axis are measured on each document.
 */
@Component
public class PdfStoryParser implements StoryParser {

    /** Size of the character names (Word writes 20.88 pt for 21 pt: tolerated). */
    static final float NAME_SIZE = 21f;

    static final float NAME_SIZE_TOLERANCE = 1f;

    /** A line starting at most this far (pt) from the left margin starts at the margin. */
    static final float MARGIN_TOLERANCE = 3f;

    /** A line whose centre is at most this far (pt) from the centring axis is centred. */
    static final float CENTER_TOLERANCE = 6f;

    /**
     * New paragraph above this vertical gap between baselines (about 24 pt for a continuing line,
     * 30 pt and more for a new paragraph), or above this ratio of the font size for large text.
     */
    static final float PARAGRAPH_GAP = 27f;

    static final float PARAGRAPH_GAP_RATIO = 1.5f;

    /** A change of font size larger than this (pt) starts a new paragraph. */
    static final float SIZE_CHANGE = 1.5f;

    /** Header and footer zones, as a share of the page height. */
    static final float MARGIN_ZONE = 0.12f;

    /** An image closer than this (pt) to an edge of the page is a border. */
    static final float EDGE = 10f;

    /** Minimum number of pages for a repeated text or image to be a header, footer or border. */
    static final int REPEATED_MIN_PAGES = 3;

    private static final Pattern PAGE_NUMBER =
            Pattern.compile(
                    "^[-–—\\s]*(?:page\\s*)?\\d+(?:\\s*(?:/|sur)\\s*\\d+)?[-–—\\s]*$",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern BRACKETS = Pattern.compile("\\[[^\\]]*\\]");

    private final PdfLayoutReader reader = new PdfLayoutReader();

    @Override
    public StoryAnalysis parse(byte[] pdf, List<String> characters) {
        Loaded loaded = load(pdf);
        if (loaded.error() != null) {
            return new StoryAnalysis(List.of(), List.of(), List.of(loaded.error()), List.of());
        }
        return new Analysis(loaded.layout(), new CharacterResolver(characters)).run();
    }

    @Override
    public CharacterDetection detectCharacters(byte[] pdf, String narrator) {
        Loaded loaded = load(pdf);
        if (loaded.error() != null) {
            return new CharacterDetection(List.of(), List.of(loaded.error()), List.of());
        }
        List<Line> body = body(loaded.layout());
        List<String> nameTexts =
                body.stream()
                        .filter(PdfStoryParser::isNameStyled)
                        .map(l -> CharacterResolver.normalize(l.text()))
                        .filter(t -> !t.isEmpty())
                        .toList();
        Set<String> standalone = new HashSet<>();
        nameTexts.forEach(t -> standalone.add(CharacterResolver.key(t)));
        // Key → spelling → occurrences, in order of first appearance.
        Map<String, Map<String, Integer>> spellings = new LinkedHashMap<>();
        for (String text : nameTexts) {
            for (String candidate : CharacterResolver.candidates(text, standalone)) {
                String name = CharacterResolver.normalize(candidate);
                if (!name.isEmpty()) {
                    spellings
                            .computeIfAbsent(CharacterResolver.key(name), k -> new HashMap<>())
                            .merge(name, 1, Integer::sum);
                }
            }
        }
        String narratorKey = CharacterResolver.key(narrator);
        List<String> names = new ArrayList<>();
        spellings.forEach(
                (key, counts) -> {
                    if (!key.equals(narratorKey)) {
                        names.add(
                                counts.entrySet().stream()
                                        .max(Map.Entry.comparingByValue())
                                        .orElseThrow()
                                        .getKey());
                    }
                });
        List<String> declared = new ArrayList<>();
        declared.add(narrator);
        declared.addAll(names);
        StoryAnalysis analysis =
                new Analysis(loaded.layout(), new CharacterResolver(declared)).run();
        List<ImportIssue> warnings = new ArrayList<>(similarNames(names));
        analysis.warnings().stream()
                // The narrator is always declared: whether he speaks is no news here.
                .filter(w -> !ImportIssue.UNUSED_CHARACTER.equals(w.code()))
                .forEach(warnings::add);
        return new CharacterDetection(List.copyOf(names), analysis.errors(), warnings);
    }

    private static List<ImportIssue> similarNames(List<String> names) {
        List<ImportIssue> warnings = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            for (int j = i + 1; j < names.size(); j++) {
                String a = CharacterResolver.key(names.get(i));
                String b = CharacterResolver.key(names.get(j));
                if (Math.min(a.length(), b.length()) >= 4
                        && CharacterResolver.distance(a, b) <= 2) {
                    warnings.add(
                            new ImportIssue(
                                    ImportIssue.SIMILAR_NAMES,
                                    null,
                                    names.get(j),
                                    ImportIssue.RULE_NAMES,
                                    "« "
                                            + names.get(i)
                                            + " » et « "
                                            + names.get(j)
                                            + " » se ressemblent : s'agit-il d'une faute de"
                                            + " frappe ?"));
                }
            }
        }
        return warnings;
    }

    private record Loaded(Layout layout, ImportIssue error) {}

    private Loaded load(byte[] pdf) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            if (document.isEncrypted()
                    && !document.getCurrentAccessPermission().canExtractContent()) {
                return new Loaded(null, protectedPdf());
            }
            return new Loaded(reader.read(document), null);
        } catch (InvalidPasswordException e) {
            return new Loaded(null, protectedPdf());
        } catch (IOException | RuntimeException e) {
            return new Loaded(
                    null,
                    new ImportIssue(
                            ImportIssue.UNREADABLE_PDF,
                            null,
                            null,
                            ImportIssue.RULE_READABLE,
                            "Le PDF est illisible ou endommagé."));
        }
    }

    private static ImportIssue protectedPdf() {
        return new ImportIssue(
                ImportIssue.PROTECTED_PDF,
                null,
                null,
                ImportIssue.RULE_READABLE,
                "Le PDF est protégé : retirez la protection avant de l'importer.");
    }

    static boolean isNameStyled(Line line) {
        return line.boldTimes()
                && Math.abs(line.minSize() - NAME_SIZE) <= NAME_SIZE_TOLERANCE
                && Math.abs(line.maxSize() - NAME_SIZE) <= NAME_SIZE_TOLERANCE;
    }

    /**
     * The lines of the story: without the title page, the page numbers and the texts repeated at
     * the same place of the top or bottom margin on many pages (headers, footers).
     */
    static List<Line> body(Layout layout) {
        Map<Integer, Page> pages = new HashMap<>();
        layout.pages().forEach(p -> pages.put(p.number(), p));
        int contentPages = layout.pages().size() - 1;
        int repeatedThreshold = Math.max(REPEATED_MIN_PAGES, (contentPages + 1) / 2);
        Map<String, Set<Integer>> positions = new HashMap<>();
        for (Line line : layout.lines()) {
            if (line.page() > 1) {
                positions.computeIfAbsent(repeatKey(line), k -> new HashSet<>()).add(line.page());
            }
        }
        List<Line> body = new ArrayList<>();
        for (Line line : layout.lines()) {
            if (line.page() <= 1) {
                continue;
            }
            Page page = pages.get(line.page());
            boolean inMarginZone =
                    line.y() < page.height() * MARGIN_ZONE
                            || line.y() > page.height() * (1 - MARGIN_ZONE);
            if (inMarginZone && PAGE_NUMBER.matcher(line.text()).matches()) {
                continue;
            }
            // A name at the top of many pages stays a name.
            if (inMarginZone
                    && !isNameStyled(line)
                    && contentPages >= REPEATED_MIN_PAGES
                    && positions.get(repeatKey(line)).size() >= repeatedThreshold) {
                continue;
            }
            body.add(line);
        }
        return body;
    }

    private static String repeatKey(Line line) {
        return line.text().replaceAll("\\d+", "#") + "@" + Math.round(line.y() / 2);
    }

    private enum Alignment {
        LEFT,
        CENTER,
        AMBIGUOUS
    }

    /** Consecutive lines of the same paragraph. */
    private static final class Paragraph {
        final List<Line> lines = new ArrayList<>();
        final List<Alignment> alignments = new ArrayList<>();
        Alignment alignment;

        int page() {
            return lines.getFirst().page();
        }

        String text() {
            return String.join(" ", lines.stream().map(Line::text).toList());
        }

        String font() {
            Map<String, Integer> counts = new HashMap<>();
            lines.forEach(l -> counts.merge(l.font(), l.text().length(), Integer::sum));
            return counts.entrySet().stream()
                    .max(Map.Entry.comparingByValue())
                    .orElseThrow()
                    .getKey();
        }
    }

    private sealed interface Entry {}

    private record NameEntry(Line line) implements Entry {}

    private record ParagraphEntry(Paragraph paragraph) implements Entry {}

    private record ImageEntry(int index) implements Entry {}

    /** One analysis of one document. */
    private static final class Analysis {

        private final Layout layout;
        private final CharacterResolver resolver;
        private final List<ImportIssue> errors = new ArrayList<>();
        private final List<ImportIssue> warnings = new ArrayList<>();
        private final List<ParsedBlock> blocks = new ArrayList<>();
        private final List<ExtractedImage> images = new ArrayList<>();

        /** Unknown name text → pages and unknown names, for one error per name. */
        private final Map<String, Unknown> unknown = new LinkedHashMap<>();

        private final Set<Integer> spoken = new HashSet<>();

        private float axis;
        private float leftMargin;

        private record Unknown(Set<Integer> pages, Map<String, String> names) {}

        Analysis(Layout layout, CharacterResolver resolver) {
            this.layout = layout;
            this.resolver = resolver;
        }

        StoryAnalysis run() {
            List<Line> body = body(layout);
            if (body.isEmpty()) {
                errors.add(
                        new ImportIssue(
                                ImportIssue.NO_TEXT,
                                null,
                                null,
                                ImportIssue.RULE_READABLE,
                                "Le PDF ne contient pas de texte exploitable (document scanné"
                                        + " ?)."));
                return result();
            }
            calibrate(body);
            List<Entry> entries = entries(body);
            if (entries.stream().noneMatch(e -> e instanceof NameEntry)) {
                errors.add(
                        new ImportIssue(
                                ImportIssue.NO_CHARACTER_NAME,
                                null,
                                null,
                                ImportIssue.RULE_NAMES,
                                "Aucun nom de personnage trouvé : vérifiez la police des noms"
                                        + " (Times New Roman gras)."));
                return result();
            }
            build(entries);
            unknownErrors();
            unusedWarnings();
            return result();
        }

        private StoryAnalysis result() {
            return new StoryAnalysis(
                    List.copyOf(blocks),
                    List.copyOf(images),
                    List.copyOf(errors),
                    List.copyOf(warnings));
        }

        /** Centring axis from the names, left margin from the text. */
        private void calibrate(List<Line> body) {
            List<Float> centers =
                    body.stream()
                            .filter(PdfStoryParser::isNameStyled)
                            .map(Line::center)
                            .sorted()
                            .toList();
            if (centers.isEmpty()) {
                List<Float> widths =
                        layout.pages().stream().map(p -> p.width() / 2).sorted().toList();
                axis = widths.get(widths.size() / 2);
            } else {
                axis = centers.get(centers.size() / 2);
            }
            List<Float> starts = body.stream().map(Line::x0).sorted().toList();
            leftMargin = starts.get((int) Math.floor((starts.size() - 1) * 0.02));
        }

        private boolean isName(Line line) {
            return isNameStyled(line) || resolver.isDeclared(line.text());
        }

        private Alignment alignment(Line line) {
            boolean atMargin = line.x0() <= leftMargin + MARGIN_TOLERANCE;
            boolean centered = Math.abs(line.center() - axis) <= CENTER_TOLERANCE;
            if (atMargin) {
                return centered ? Alignment.AMBIGUOUS : Alignment.LEFT;
            }
            return Alignment.CENTER;
        }

        /** Names, paragraphs and images in reading order. */
        private List<Entry> entries(List<Line> body) {
            List<Image> kept = contentImages();
            List<Entry> entries = new ArrayList<>();
            Paragraph paragraph = null;
            Line previous = null;
            int nextImage = 0;
            for (Line line : body) {
                while (nextImage < kept.size() && before(kept.get(nextImage), line)) {
                    paragraph = close(entries, paragraph);
                    entries.add(image(kept.get(nextImage++)));
                    previous = null;
                }
                if (isName(line)) {
                    paragraph = close(entries, paragraph);
                    entries.add(new NameEntry(line));
                    previous = null;
                    continue;
                }
                Alignment alignment = alignment(line);
                if (paragraph != null
                        && (previous == null
                                || newParagraph(previous, line, paragraph, alignment))) {
                    paragraph = close(entries, paragraph);
                }
                if (paragraph == null) {
                    paragraph = new Paragraph();
                }
                paragraph.lines.add(line);
                paragraph.alignments.add(alignment);
                previous = line;
            }
            close(entries, paragraph);
            while (nextImage < kept.size()) {
                entries.add(image(kept.get(nextImage++)));
            }
            resolveAlignments(entries);
            return entries;
        }

        private static boolean before(Image image, Line line) {
            return image.page() < line.page()
                    || (image.page() == line.page() && image.top() + image.height() / 2 < line.y());
        }

        private static boolean newParagraph(
                Line previous, Line line, Paragraph paragraph, Alignment alignment) {
            if (line.page() != previous.page()) {
                return true;
            }
            float gap = line.y() - previous.y();
            if (gap > Math.max(PARAGRAPH_GAP, PARAGRAPH_GAP_RATIO * previous.size())) {
                return true;
            }
            if (Math.abs(line.size() - previous.size()) > SIZE_CHANGE) {
                return true;
            }
            Alignment last = paragraph.alignments.getLast();
            return (last == Alignment.LEFT && alignment == Alignment.CENTER)
                    || (last == Alignment.CENTER && alignment == Alignment.LEFT);
        }

        private static Paragraph close(List<Entry> entries, Paragraph paragraph) {
            if (paragraph != null && !paragraph.lines.isEmpty()) {
                entries.add(new ParagraphEntry(paragraph));
            }
            return null;
        }

        /**
         * A paragraph takes the alignment of its unambiguous lines. A full-width single line is
         * ambiguous: it is a transition if written in the font of the transitions of this document
         * but not in that of the lines (Aptos and Arial in RED MOON).
         */
        private static void resolveAlignments(List<Entry> entries) {
            Map<String, Integer> leftFonts = new HashMap<>();
            Map<String, Integer> centerFonts = new HashMap<>();
            List<Paragraph> ambiguous = new ArrayList<>();
            for (Entry entry : entries) {
                if (entry instanceof ParagraphEntry(Paragraph p)) {
                    if (p.alignments.contains(Alignment.LEFT)) {
                        p.alignment = Alignment.LEFT;
                        p.lines.forEach(l -> leftFonts.merge(l.font(), 1, Integer::sum));
                    } else if (p.alignments.contains(Alignment.CENTER)) {
                        p.alignment = Alignment.CENTER;
                        p.lines.forEach(l -> centerFonts.merge(l.font(), 1, Integer::sum));
                    } else {
                        ambiguous.add(p);
                    }
                }
            }
            String transitionFont = dominant(leftFonts);
            String lineFont = dominant(centerFonts);
            for (Paragraph p : ambiguous) {
                String font = p.font();
                p.alignment =
                        font.equals(transitionFont) && !font.equals(lineFont)
                                ? Alignment.LEFT
                                : Alignment.CENTER;
            }
        }

        private static String dominant(Map<String, Integer> counts) {
            return counts.entrySet().stream()
                    .max(Map.Entry.comparingByValue())
                    .map(Map.Entry::getKey)
                    .orElse(null);
        }

        /**
         * Images of the story, title page and borders left out: an image repeated on many pages, or
         * touching an edge of its page. Images sorted in reading order.
         */
        private List<Image> contentImages() {
            Map<Integer, Page> pages = new HashMap<>();
            layout.pages().forEach(p -> pages.put(p.number(), p));
            int contentPages = layout.pages().size() - 1;
            int repeatedThreshold = Math.max(REPEATED_MIN_PAGES, (contentPages + 1) / 2);
            Map<String, Set<Integer>> pagesByHash = new HashMap<>();
            layout.images()
                    .forEach(
                            i ->
                                    pagesByHash
                                            .computeIfAbsent(i.hash(), h -> new TreeSet<>())
                                            .add(i.page()));
            return layout.images().stream()
                    .filter(i -> i.page() > 1)
                    .filter(i -> pagesByHash.get(i.hash()).size() < repeatedThreshold)
                    .filter(
                            i -> {
                                Page page = pages.get(i.page());
                                return i.x() >= EDGE
                                        && i.top() >= EDGE
                                        && i.x() + i.width() <= page.width() - EDGE
                                        && i.top() + i.height() <= page.height() - EDGE;
                            })
                    .sorted(Comparator.comparingInt(Image::page).thenComparingDouble(Image::top))
                    .toList();
        }

        private final Map<String, Integer> imageIndexes = new HashMap<>();

        /** Each distinct image is extracted once, even if drawn several times. */
        private Entry image(Image image) {
            if (image.data() == null) {
                warnings.add(
                        new ImportIssue(
                                ImportIssue.UNREADABLE_IMAGE,
                                image.page(),
                                null,
                                ImportIssue.RULE_IMAGES,
                                "Page "
                                        + image.page()
                                        + " : une image n'a pas pu être lue, elle est"
                                        + " ignorée (formats acceptés : JPEG, PNG)."));
                return new ImageEntry(-1);
            }
            Integer index = imageIndexes.get(image.hash());
            if (index == null) {
                index = images.size();
                imageIndexes.put(image.hash(), index);
                images.add(
                        new ExtractedImage(
                                image.data(),
                                "jpg".equals(image.extension()) ? "image/jpeg" : "image/png",
                                image.extension(),
                                image.pixelWidth(),
                                image.pixelHeight()));
            }
            return new ImageEntry(index);
        }

        /** The line being read: who speaks and its paragraphs so far. */
        private static final class Current {
            final Speaker speaker; // null when the name is unknown: its text is dropped
            final Line name;
            final boolean continuation; // split by an image: no « first paragraph » rule
            final List<String> paragraphs = new ArrayList<>();

            Current(Speaker speaker, Line name, boolean continuation) {
                this.speaker = speaker;
                this.name = name;
                this.continuation = continuation;
            }
        }

        private Current current;

        private void build(List<Entry> entries) {
            for (Entry entry : entries) {
                switch (entry) {
                    case NameEntry(Line line) -> {
                        flush();
                        Resolution resolution = resolver.resolve(line.text());
                        if (resolution.resolved()) {
                            spoken.addAll(resolution.speaker().named());
                        } else {
                            String text = CharacterResolver.normalize(line.text());
                            unknown.computeIfAbsent(
                                            text,
                                            t -> new Unknown(new TreeSet<>(), resolution.unknown()))
                                    .pages()
                                    .add(line.page());
                        }
                        current = new Current(resolution.speaker(), line, false);
                    }
                    case ParagraphEntry(Paragraph paragraph) -> paragraph(paragraph);
                    case ImageEntry(int index) -> {
                        if (index < 0) {
                            continue;
                        }
                        // Waiting for its first paragraph: the name keeps it after the image.
                        boolean waiting =
                                current != null
                                        && !current.continuation
                                        && current.paragraphs.isEmpty();
                        Current speaking = current;
                        if (!waiting) {
                            flush();
                        }
                        blocks.add(new ParsedBlock.Image(index));
                        if (!waiting && speaking != null) {
                            current = new Current(speaking.speaker, speaking.name, true);
                        }
                    }
                }
            }
            flush();
        }

        private void paragraph(Paragraph paragraph) {
            String text = paragraph.text();
            bracketWarnings(paragraph.page(), text);
            if (current != null && !current.continuation && current.paragraphs.isEmpty()) {
                // The first paragraph after a name always belongs to its line.
                current.paragraphs.add(text);
            } else if (paragraph.alignment == Alignment.LEFT || current == null) {
                // Left-aligned, or centred after a transition without a new name.
                flush();
                blocks.add(new ParsedBlock.Transition(text));
            } else {
                current.paragraphs.add(text);
            }
        }

        private void flush() {
            Current line = current;
            current = null;
            if (line == null) {
                return;
            }
            if (line.paragraphs.isEmpty()) {
                if (!line.continuation) {
                    String name = CharacterResolver.normalize(line.name.text());
                    warnings.add(
                            new ImportIssue(
                                    ImportIssue.NAME_WITHOUT_LINE,
                                    line.name.page(),
                                    name,
                                    ImportIssue.RULE_LINES,
                                    "Page "
                                            + line.name.page()
                                            + " : « "
                                            + name
                                            + " » n'est suivi d'aucune réplique."));
                }
                return;
            }
            if (line.speaker == null) {
                return;
            }
            Speaker s = line.speaker;
            blocks.add(
                    new ParsedBlock.Line(
                            s.characters(),
                            s.label(),
                            s.note(),
                            s.excluded(),
                            List.copyOf(line.paragraphs)));
        }

        private void bracketWarnings(int page, String text) {
            Matcher matcher = BRACKETS.matcher(text);
            while (matcher.find()) {
                warnings.add(
                        new ImportIssue(
                                ImportIssue.BRACKETS,
                                page,
                                matcher.group(),
                                ImportIssue.RULE_AUDIO,
                                "Page "
                                        + page
                                        + " : « "
                                        + matcher.group()
                                        + " » — les crochets seront réservés aux commandes"
                                        + " audio."));
            }
        }

        private void unknownErrors() {
            unknown.forEach(
                    (text, occurrence) -> {
                        StringBuilder message = new StringBuilder(pages(occurrence.pages()));
                        message.append(" : « ").append(text).append(" »");
                        boolean whole =
                                occurrence.names().size() == 1
                                        && occurrence.names().containsKey(text);
                        occurrence
                                .names()
                                .forEach(
                                        (name, suggestion) -> {
                                            message.append(whole ? " " : " — « " + name + " » ");
                                            message.append("n'est pas un personnage déclaré.");
                                            if (suggestion != null) {
                                                message.append(" Vouliez-vous dire « ")
                                                        .append(suggestion)
                                                        .append(" » ?");
                                            }
                                        });
                        errors.add(
                                new ImportIssue(
                                        ImportIssue.UNKNOWN_CHARACTER,
                                        occurrence.pages().iterator().next(),
                                        text,
                                        ImportIssue.RULE_NAMES,
                                        message.toString()));
                    });
        }

        private static String pages(Set<Integer> pages) {
            List<String> numbers = pages.stream().map(String::valueOf).toList();
            if (numbers.size() == 1) {
                return "Page " + numbers.getFirst();
            }
            return "Pages "
                    + String.join(", ", numbers.subList(0, numbers.size() - 1))
                    + " et "
                    + numbers.getLast();
        }

        private void unusedWarnings() {
            List<String> names = resolver.names();
            for (int i = 0; i < names.size(); i++) {
                if (!spoken.contains(i)) {
                    warnings.add(
                            new ImportIssue(
                                    ImportIssue.UNUSED_CHARACTER,
                                    null,
                                    names.get(i),
                                    ImportIssue.RULE_NAMES,
                                    "« "
                                            + names.get(i)
                                            + " » est déclaré mais ne parle jamais dans"
                                            + " l'histoire."));
                }
            }
        }
    }
}
