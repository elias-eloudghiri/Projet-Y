package com.example.back.story;

import com.example.back.config.StoryProperties;
import com.example.back.storage.ObjectStorage;
import com.example.back.story.StoryParser.CharacterDetection;
import com.example.back.story.StoryParser.ExtractedImage;
import com.example.back.story.StoryParser.ParsedBlock;
import com.example.back.story.StoryParser.StoryAnalysis;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class StoryService {

    public static final String NARRATOR_NAME = "Narrateur";
    public static final int TITLE_MAX_LENGTH = 120;
    public static final int DESCRIPTION_MAX_LENGTH = 2000;
    public static final int CHARACTER_NAME_MAX_LENGTH = 60;

    /** Characters besides the narrator. */
    public static final int MAX_CHARACTERS = 50;

    public static final int MIN_PLAYERS = 2;
    public static final int MAX_PLAYERS = 4;

    static final String PDF_CONTENT_TYPE = "application/pdf";
    private static final byte[] PDF_SIGNATURE = "%PDF-".getBytes(StandardCharsets.US_ASCII);

    private final StoryRepository repository;
    private final StoryContentRepository contents;
    private final StoryParser parser;
    private final ObjectStorage storage;
    private final StoryProperties properties;
    private final Clock clock;
    private final TransactionTemplate transaction;

    /**
     * @param characters the characters besides the narrator, who is always added first
     */
    public record NewStory(
            String title, String description, Integer maxPlayers, List<String> characters) {}

    /**
     * @param warnings problems of the PDF that did not prevent the import
     */
    public record CreatedStory(Story story, List<ImportIssue> warnings) {}

    /**
     * Characters found in a PDF, to pre-fill the import form, with the problems the import would
     * meet.
     */
    public record CharacterAnalysis(
            List<String> characters, List<ImportIssue> errors, List<ImportIssue> warnings) {}

    /**
     * Validates the story and analyses its PDF (docs/convention-pdf.md), then uploads the PDF and
     * its images and saves the story with its content in one transaction. A refused PDF leaves
     * nothing behind; the uploaded files are removed again if the story cannot be saved, so no
     * orphan file stays in the bucket.
     */
    public CreatedStory create(NewStory request, MultipartFile pdf, UUID adminId) {
        String title = strip(request.title());
        String description = strip(request.description());
        int maxPlayers = validateMaxPlayers(request.maxPlayers());
        validateTitle(title);
        validateDescription(description);
        List<String> characters = validateCharacters(request.characters(), maxPlayers);
        validatePdf(pdf);
        if (repository.existsByTitleIgnoreCase(title)) {
            throw titleTaken();
        }

        List<String> declared = new ArrayList<>();
        declared.add(NARRATOR_NAME);
        declared.addAll(characters);
        StoryAnalysis analysis = parser.parse(bytes(pdf), declared);
        if (!analysis.errors().isEmpty()) {
            throw new StoryImportException(analysis.errors(), analysis.warnings());
        }

        String folder = "stories/" + UUID.randomUUID() + "/";
        Story story =
                new Story(
                        title,
                        description,
                        maxPlayers,
                        folder + "story.pdf",
                        pdf.getSize(),
                        adminId,
                        clock.instant());
        declared.forEach(name -> story.addCharacter(name, name.equals(NARRATOR_NAME)));

        List<String> uploaded = new ArrayList<>();
        try {
            try (InputStream content = pdf.getInputStream()) {
                storage.put(story.getPdfKey(), content, pdf.getSize(), PDF_CONTENT_TYPE);
            }
            uploaded.add(story.getPdfKey());
            List<String> imageKeys = new ArrayList<>();
            for (ExtractedImage image : analysis.images()) {
                String key = folder + "images/" + (imageKeys.size() + 1) + "." + image.extension();
                storage.put(
                        key,
                        new ByteArrayInputStream(image.data()),
                        image.data().length,
                        image.contentType());
                uploaded.add(key);
                imageKeys.add(key);
            }
            Story saved =
                    transaction.execute(
                            status -> {
                                Story persisted = repository.saveAndFlush(story);
                                contents.save(
                                        persisted.getId(),
                                        toBlocks(analysis, persisted.getCharacters(), imageKeys));
                                return persisted;
                            });
            return new CreatedStory(saved, analysis.warnings());
        } catch (IOException e) {
            uploaded.forEach(storage::deleteQuietly);
            throw new UncheckedIOException(e);
        } catch (RuntimeException e) {
            uploaded.forEach(storage::deleteQuietly);
            // Same title saved by a concurrent import since the check above.
            throw e instanceof DataIntegrityViolationException ? titleTaken() : e;
        }
    }

    /** Analyses a PDF without storing anything. */
    public CharacterAnalysis analyze(MultipartFile pdf) {
        validatePdf(pdf);
        CharacterDetection detection = parser.detectCharacters(bytes(pdf), NARRATOR_NAME);
        return new CharacterAnalysis(
                detection.characters(), detection.errors(), detection.warnings());
    }

    /** Character indexes become story_characters ids, image indexes object keys. */
    private static List<StoryBlock> toBlocks(
            StoryAnalysis analysis, List<StoryCharacter> characters, List<String> imageKeys) {
        List<UUID> ids = characters.stream().map(StoryCharacter::getId).toList();
        return analysis.blocks().stream()
                .map(
                        block ->
                                switch (block) {
                                    case ParsedBlock.Line line ->
                                            (StoryBlock)
                                                    new StoryBlock.Line(
                                                            line.characters().stream()
                                                                    .map(ids::get)
                                                                    .toList(),
                                                            line.label(),
                                                            line.note(),
                                                            line.excluded() == null
                                                                    ? null
                                                                    : line.excluded().stream()
                                                                            .map(ids::get)
                                                                            .toList(),
                                                            line.paragraphs());
                                    case ParsedBlock.Transition transition ->
                                            new StoryBlock.Transition(transition.text());
                                    case ParsedBlock.Image image -> {
                                        ExtractedImage extracted =
                                                analysis.images().get(image.index());
                                        yield new StoryBlock.Image(
                                                imageKeys.get(image.index()),
                                                extracted.width(),
                                                extracted.height());
                                    }
                                })
                .toList();
    }

    private static byte[] bytes(MultipartFile pdf) {
        try {
            return pdf.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Transactional(readOnly = true)
    public List<Story> list() {
        return repository.findAllByOrderByCreatedAtDesc();
    }

    /** The story with its characters, or a 404 error with a clear message. */
    @Transactional(readOnly = true)
    public Story get(UUID id) {
        return repository
                .findWithCharactersById(id)
                .orElseThrow(StoryValidationException::notFound);
    }

    private static int validateMaxPlayers(Integer maxPlayers) {
        if (maxPlayers == null || maxPlayers < MIN_PLAYERS || maxPlayers > MAX_PLAYERS) {
            throw StoryValidationException.invalid(
                    "Le nombre maximum de joueurs doit être 2, 3 ou 4.");
        }
        return maxPlayers;
    }

    private static void validateTitle(String title) {
        if (title.isEmpty()) {
            throw StoryValidationException.invalid("Le titre est obligatoire.");
        }
        if (title.length() > TITLE_MAX_LENGTH) {
            throw StoryValidationException.invalid(
                    "Le titre doit contenir au plus " + TITLE_MAX_LENGTH + " caractères.");
        }
    }

    private static void validateDescription(String description) {
        if (description.isEmpty()) {
            throw StoryValidationException.invalid("La description est obligatoire.");
        }
        if (description.length() > DESCRIPTION_MAX_LENGTH) {
            throw StoryValidationException.invalid(
                    "La description doit contenir au plus "
                            + DESCRIPTION_MAX_LENGTH
                            + " caractères.");
        }
    }

    private static List<String> validateCharacters(List<String> input, int maxPlayers) {
        List<String> names = input == null ? List.of() : input;
        if (names.size() > MAX_CHARACTERS) {
            throw StoryValidationException.invalid(
                    "Une histoire compte au plus "
                            + MAX_CHARACTERS
                            + " personnages en plus du"
                            + " narrateur.");
        }
        Set<String> seen = new HashSet<>(Set.of(NARRATOR_NAME.toLowerCase(Locale.ROOT)));
        List<String> result = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            String name = strip(names.get(i));
            if (name.isEmpty()) {
                throw StoryValidationException.invalid(
                        "Le nom du personnage n° " + (i + 1) + " est vide.");
            }
            if (name.length() > CHARACTER_NAME_MAX_LENGTH) {
                throw StoryValidationException.invalid(
                        "Le nom du personnage « "
                                + name
                                + " » doit contenir au plus "
                                + CHARACTER_NAME_MAX_LENGTH
                                + " caractères.");
            }
            if (name.equalsIgnoreCase(NARRATOR_NAME)) {
                throw StoryValidationException.invalid(
                        "Le narrateur est ajouté automatiquement : ne le saisis pas une seconde"
                                + " fois.");
            }
            if (!seen.add(name.toLowerCase(Locale.ROOT))) {
                throw StoryValidationException.invalid(
                        "Le personnage « " + name + " » apparaît plusieurs fois.");
            }
            result.add(name);
        }
        // Each player must embody at least one character.
        if (result.size() + 1 < maxPlayers) {
            throw StoryValidationException.invalid(
                    "Il faut au moins "
                            + maxPlayers
                            + " personnages, narrateur compris, pour "
                            + maxPlayers
                            + " joueurs : chaque joueur doit en incarner au moins un.");
        }
        return result;
    }

    private void validatePdf(MultipartFile pdf) {
        if (pdf == null || pdf.isEmpty()) {
            throw StoryValidationException.invalid("Le PDF de l'histoire est obligatoire.");
        }
        long maxSize = properties.pdfMaxSize().toBytes();
        if (pdf.getSize() > maxSize) {
            throw tooLarge(maxSize);
        }
        if (!PDF_CONTENT_TYPE.equalsIgnoreCase(pdf.getContentType()) || !hasPdfSignature(pdf)) {
            throw new StoryValidationException(
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "INVALID_FILE_TYPE",
                    "Le fichier « " + pdf.getOriginalFilename() + " » n'est pas un PDF.");
        }
    }

    /** The declared type comes from the browser: the file content must confirm it. */
    private static boolean hasPdfSignature(MultipartFile pdf) {
        try (InputStream content = pdf.getInputStream()) {
            return Arrays.equals(content.readNBytes(PDF_SIGNATURE.length), PDF_SIGNATURE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static StoryValidationException tooLarge(long maxSize) {
        return new StoryValidationException(
                HttpStatus.CONTENT_TOO_LARGE,
                "FILE_TOO_LARGE",
                "Le PDF dépasse la taille maximale de " + formatSize(maxSize) + ".");
    }

    private static StoryValidationException titleTaken() {
        return new StoryValidationException(
                HttpStatus.CONFLICT, "TITLE_TAKEN", "Une histoire porte déjà ce titre.");
    }

    static String formatSize(long bytes) {
        long mega = 1024 * 1024;
        if (bytes >= mega) {
            return bytes % mega == 0
                    ? bytes / mega + " Mo"
                    : String.format(Locale.FRANCE, "%.1f Mo", (double) bytes / mega);
        }
        return Math.max(1, bytes / 1024) + " Ko";
    }

    private static String strip(String value) {
        return value == null ? "" : value.strip();
    }
}
