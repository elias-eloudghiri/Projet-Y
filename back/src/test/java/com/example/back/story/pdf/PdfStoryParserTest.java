package com.example.back.story.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.back.story.ImportIssue;
import com.example.back.story.StoryParser.CharacterDetection;
import com.example.back.story.StoryParser.ParsedBlock;
import com.example.back.story.StoryParser.ParsedBlock.Line;
import com.example.back.story.StoryParser.ParsedBlock.Transition;
import com.example.back.story.StoryParser.StoryAnalysis;
import java.awt.Color;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** The convention (docs/convention-pdf.md) on PDFs generated with PDFBox. */
class PdfStoryParserTest {

    private static final List<String> CAST =
            List.of(
                    "Narrateur",
                    "Alice",
                    "Yann",
                    "Rouge",
                    "Mike",
                    "Spade",
                    "???",
                    "MONODOM",
                    "Draculord");

    private final PdfStoryParser parser = new PdfStoryParser();

    private StoryAnalysis parse(TestPdf pdf) {
        return parser.parse(pdf.build(), CAST);
    }

    private StoryAnalysis parseOk(TestPdf pdf) {
        StoryAnalysis analysis = parse(pdf);
        assertThat(analysis.errors()).isEmpty();
        return analysis;
    }

    private static int id(String name) {
        return CAST.indexOf(name);
    }

    private static Line line(String name, String... paragraphs) {
        return new Line(List.of(id(name)), null, null, null, List.of(paragraphs));
    }

    private static List<String> messages(List<ImportIssue> issues) {
        return issues.stream().map(ImportIssue::message).toList();
    }

    @Nested
    class Names {

        @Test
        void nameThenLine() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .name("Alice")
                                    .line("Bonjour")
                                    .name("Yann")
                                    .line("Salut"));

            assertThat(analysis.blocks())
                    .containsExactly(line("Alice", "Bonjour"), line("Yann", "Salut"));
        }

        @Test
        void namesAreNormalized() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .name("Alice :")
                                    .line("Un")
                                    .name("monodom")
                                    .line("Deux")
                                    .name("  Yann  ")
                                    .line("Trois"));

            assertThat(analysis.blocks())
                    .containsExactly(
                            line("Alice", "Un"), line("MONODOM", "Deux"), line("Yann", "Trois"));
        }

        @Test
        void precisionBetweenParenthesesIsANote() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .name("Draculord (et une horde de robots)")
                                    .line("Nous avons appris la vérité"));

            assertThat(analysis.blocks())
                    .containsExactly(
                            new Line(
                                    List.of(id("Draculord")),
                                    null,
                                    "et une horde de robots",
                                    null,
                                    List.of("Nous avons appris la vérité")));
        }

        @Test
        void chorus() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .name("Tout le monde")
                                    .line("*mange*")
                                    .name("Tout le monde sauf Mike")
                                    .line("C'est dégueu !"));

            List<Integer> everyone = List.of(0, 1, 2, 3, 4, 5, 6, 7, 8);
            List<Integer> allButMike = List.of(0, 1, 2, 3, 5, 6, 7, 8);
            assertThat(analysis.blocks())
                    .containsExactly(
                            new Line(everyone, "Tout le monde", null, null, List.of("*mange*")),
                            new Line(
                                    allButMike,
                                    "Tout le monde sauf Mike",
                                    null,
                                    List.of(id("Mike")),
                                    List.of("C'est dégueu !")));
        }

        @Test
        void severalCharactersTogether() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .name("Yann et Rouge")
                                    .line("C'est parti")
                                    .name("Alice, Yann et Rouge")
                                    .line("Ensemble"));

            assertThat(analysis.blocks())
                    .containsExactly(
                            new Line(
                                    List.of(id("Yann"), id("Rouge")),
                                    null,
                                    null,
                                    null,
                                    List.of("C'est parti")),
                            new Line(
                                    List.of(id("Alice"), id("Yann"), id("Rouge")),
                                    null,
                                    null,
                                    null,
                                    List.of("Ensemble")));
        }

        @Test
        void hiddenIdentityAndDeclaredMystery() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .name("??? (Spade)")
                                    .line("Je peux t'aider")
                                    .name("???")
                                    .line("J'accepte"));

            assertThat(analysis.blocks())
                    .containsExactly(
                            new Line(
                                    List.of(id("Spade")),
                                    "???",
                                    null,
                                    null,
                                    List.of("Je peux t'aider")),
                            line("???", "J'accepte"));
        }

        @Test
        void aDeclaredNamePrevailsOverTheSpecialForms() {
            List<String> cast = List.of("Narrateur", "Yann", "Rouge", "Yann et Rouge");
            StoryAnalysis analysis =
                    parser.parse(
                            TestPdf.story().newPage().name("Yann et Rouge").line("Duo").build(),
                            cast);

            assertThat(analysis.blocks())
                    .containsExactly(new Line(List.of(3), null, null, null, List.of("Duo")));
        }

        @Test
        void aDeclaredNameInAnotherFontIsAName() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .transition("Ailleurs")
                                    .transition("???")
                                    .transition("*se lève*")
                                    .name("Alice")
                                    .line("Toi ?"));

            assertThat(analysis.blocks())
                    .containsExactly(
                            new Transition("Ailleurs"),
                            line("???", "*se lève*"),
                            line("Alice", "Toi ?"));
        }

        @Test
        void unknownNameIsAnErrorWithASuggestion() {
            StoryAnalysis analysis = parse(TestPdf.story().newPage().name("Monodome").line("Grr"));

            assertThat(analysis.errors())
                    .singleElement()
                    .satisfies(
                            e -> {
                                assertThat(e.code()).isEqualTo(ImportIssue.UNKNOWN_CHARACTER);
                                assertThat(e.page()).isEqualTo(2);
                                assertThat(e.text()).isEqualTo("Monodome");
                                assertThat(e.rule()).isEqualTo(ImportIssue.RULE_NAMES);
                                assertThat(e.message())
                                        .isEqualTo(
                                                "Page 2 : « Monodome » n'est pas un personnage"
                                                        + " déclaré. Vouliez-vous dire « MONODOM »"
                                                        + " ?");
                            });
        }

        @Test
        void unknownNameInASpecialForm() {
            StoryAnalysis analysis =
                    parse(TestPdf.story().newPage().name("Yann et Rougee").line("Go"));

            assertThat(messages(analysis.errors()))
                    .containsExactly(
                            "Page 2 : « Yann et Rougee » — « Rougee » n'est pas un personnage"
                                    + " déclaré. Vouliez-vous dire « Rouge » ?");
        }

        @Test
        void everyErrorIsListedOncePerName() {
            StoryAnalysis analysis =
                    parse(
                            TestPdf.story()
                                    .newPage()
                                    .name("Bob")
                                    .line("Un")
                                    .name("Zorglub")
                                    .line("Deux")
                                    .newPage()
                                    .name("Bob")
                                    .line("Trois"));

            assertThat(messages(analysis.errors()))
                    .containsExactly(
                            "Pages 2 et 3 : « Bob » n'est pas un personnage déclaré.",
                            "Page 2 : « Zorglub » n'est pas un personnage déclaré.");
        }
    }

    @Nested
    class Lines {

        @Test
        void aLineCanSpanSeveralLinesAndParagraphs() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .name("Alice")
                                    .line("Wow, elle fonctionne ! J'ai une", "vraie prothèse !")
                                    .line("*soupire* *respire*")
                                    .line("Je suis calme"));

            assertThat(analysis.blocks())
                    .containsExactly(
                            line(
                                    "Alice",
                                    "Wow, elle fonctionne ! J'ai une vraie prothèse !",
                                    "*soupire* *respire*",
                                    "Je suis calme"));
        }

        @Test
        void theFirstParagraphAfterANameBelongsToItsLineEvenOnTheLeft() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .name("???")
                                    .transition("*se lève*")
                                    .transition("*silence*"));

            assertThat(analysis.blocks())
                    .containsExactly(line("???", "*se lève*"), new Transition("*silence*"));
        }

        @Test
        void aTransitionEndsTheLineAndIsReadByNoOne() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .name("Yann")
                                    .line("C'est bon")
                                    .transition("Plus tard")
                                    .name("Alice")
                                    .line("Bonjour"));

            assertThat(analysis.blocks())
                    .containsExactly(
                            line("Yann", "C'est bon"),
                            new Transition("Plus tard"),
                            line("Alice", "Bonjour"));
        }

        @Test
        void centredTextAfterATransitionIsATransition() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .name("Yann")
                                    .line("Au revoir")
                                    .transition("Je compte sur vous")
                                    .line("A SUIVRE"));

            assertThat(analysis.blocks())
                    .containsExactly(
                            line("Yann", "Au revoir"),
                            new Transition("Je compte sur vous"),
                            new Transition("A SUIVRE"));
        }

        @Test
        void aMultiLineTransitionIsOneBlock() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .name("Yann")
                                    .line("Allons-y")
                                    .transition("Mohliot activa le générateur", "pour la soigner"));

            assertThat(analysis.blocks())
                    .containsExactly(
                            line("Yann", "Allons-y"),
                            new Transition("Mohliot activa le générateur pour la soigner"));
        }

        @Test
        void largeTextInALineStaysInTheLine() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .name("Yann")
                                    .line("Fils de-")
                                    .centered(TestPdf.HELVETICA, 47, "*explosion*"));

            assertThat(analysis.blocks()).containsExactly(line("Yann", "Fils de-", "*explosion*"));
        }

        @Test
        void aFullWidthLineIsDecidedByTheFontOfTheTransitions() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .transition("Ailleurs")
                                    .name("Yann")
                                    .line("Bon")
                                    .fullWidth(
                                            TestPdf.HELVETICA, "Une longue phrase de la réplique")
                                    .fullWidth(TestPdf.COURIER, "Une narration pleine largeur"));

            assertThat(analysis.blocks())
                    .containsExactly(
                            new Transition("Ailleurs"),
                            line("Yann", "Bon", "Une longue phrase de la réplique"),
                            new Transition("Une narration pleine largeur"));
        }

        @Test
        void aPageBreakChangesNothing() {
            TestPdf pdf = TestPdf.story().newPage();
            for (int i = 0; i < 9; i++) {
                pdf.name("Alice").line("Réplique " + i);
            }
            pdf.name("Yann"); // last name of the page
            pdf.newPage().line("Sur la page suivante").pageNumbers();

            StoryAnalysis analysis = parseOk(pdf);

            assertThat(analysis.blocks().getLast()).isEqualTo(line("Yann", "Sur la page suivante"));
            assertThat(analysis.blocks()).hasSize(10);
        }

        @Test
        void repeatedHeadersAreIgnoredButNotNames() {
            TestPdf pdf = TestPdf.story().header("RED MOON - The Ending");
            for (int page = 0; page < 4; page++) {
                pdf.newPage().name("Alice").line("Page " + page);
            }

            StoryAnalysis analysis = parseOk(pdf);

            assertThat(analysis.blocks())
                    .containsExactly(
                            line("Alice", "Page 0"),
                            line("Alice", "Page 1"),
                            line("Alice", "Page 2"),
                            line("Alice", "Page 3"));
        }

        @Test
        void titlePageAndPageNumbersAreIgnored() {
            StoryAnalysis analysis =
                    parseOk(TestPdf.story().newPage().name("Alice").line("Un").pageNumbers());

            assertThat(analysis.blocks()).containsExactly(line("Alice", "Un"));
            assertThat(analysis.images()).isEmpty();
        }
    }

    @Nested
    class Images {

        @Test
        void imagesAreKeptAtTheirPlace() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .name("Alice")
                                    .line("Elle les a massacrés")
                                    .image(Color.GREEN, 300, 200)
                                    .name("Yann")
                                    .line("Quoi ?"));

            assertThat(analysis.blocks())
                    .containsExactly(
                            line("Alice", "Elle les a massacrés"),
                            new ParsedBlock.Image(0),
                            line("Yann", "Quoi ?"));
            assertThat(analysis.images())
                    .singleElement()
                    .satisfies(
                            i -> {
                                assertThat(i.extension()).isEqualTo("jpg");
                                assertThat(i.contentType()).isEqualTo("image/jpeg");
                                assertThat(i.width()).isEqualTo(40);
                                assertThat(i.height()).isEqualTo(30);
                                assertThat(i.data()).startsWith((byte) 0xFF, (byte) 0xD8);
                            });
        }

        @Test
        void anImageInsideALineKeepsTheSpeaker() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .name("Narrateur")
                                    .line("Avant")
                                    .image(Color.GREEN, 200, 100)
                                    .line("Après")
                                    .transition("Plus tard"));

            assertThat(analysis.blocks())
                    .containsExactly(
                            line("Narrateur", "Avant"),
                            new ParsedBlock.Image(0),
                            line("Narrateur", "Après"),
                            new Transition("Plus tard"));
        }

        @Test
        void repeatedBorderImagesAreIgnored() {
            TestPdf pdf = TestPdf.story().border();
            for (int page = 0; page < 4; page++) {
                pdf.newPage().name("Alice").line("Page " + page);
            }

            StoryAnalysis analysis = parseOk(pdf);

            assertThat(analysis.images()).isEmpty();
            assertThat(analysis.blocks()).hasSize(4);
        }
    }

    @Nested
    class Problems {

        @Test
        void pdfWithoutText() {
            StoryAnalysis analysis = parser.parse(TestPdf.withoutText(), CAST);

            assertThat(analysis.errors())
                    .extracting(ImportIssue::code)
                    .containsExactly(ImportIssue.NO_TEXT);
        }

        @Test
        void unreadablePdf() {
            StoryAnalysis analysis =
                    parser.parse("%PDF-1.7 broken".getBytes(StandardCharsets.US_ASCII), CAST);

            assertThat(messages(analysis.errors()))
                    .containsExactly("Le PDF est illisible ou endommagé.");
        }

        @Test
        void protectedPdf() {
            StoryAnalysis analysis =
                    parse(TestPdf.story().newPage().name("Alice").line("Un").protectedBy("x"));

            assertThat(analysis.errors())
                    .extracting(ImportIssue::code)
                    .containsExactly(ImportIssue.PROTECTED_PDF);
        }

        @Test
        void noCharacterName() {
            StoryAnalysis analysis =
                    parse(TestPdf.story().newPage().line("Du texte").transition("Ailleurs"));

            assertThat(messages(analysis.errors()))
                    .containsExactly(
                            "Aucun nom de personnage trouvé : vérifiez la police des noms (Times"
                                    + " New Roman gras).");
        }

        @Test
        void warningsDoNotBlock() {
            StoryAnalysis analysis =
                    parseOk(
                            TestPdf.story()
                                    .newPage()
                                    .name("Mike")
                                    .name("Alice")
                                    .line("Il rit [rire]"));

            assertThat(messages(analysis.warnings()))
                    .contains(
                            "Page 2 : « Mike » n'est suivi d'aucune réplique.",
                            "Page 2 : « [rire] » — les crochets seront réservés aux commandes"
                                    + " audio.",
                            "« Yann » est déclaré mais ne parle jamais dans l'histoire.")
                    // Mike is named, even without a line.
                    .doesNotContain("« Mike » est déclaré mais ne parle jamais dans l'histoire.");
            assertThat(analysis.blocks()).containsExactly(line("Alice", "Il rit [rire]"));
        }
    }

    @Nested
    class Detection {

        @Test
        void charactersAreFoundAndNormalized() {
            byte[] pdf =
                    TestPdf.story()
                            .newPage()
                            .name("Narrateur")
                            .line("Il était une fois")
                            .name("Alice :")
                            .line("Un")
                            .name("MONODOM")
                            .line("Deux")
                            .name("Monodom")
                            .line("Trois")
                            .name("MONODOM ")
                            .line("Quatre")
                            .name("Draculord (et une horde de robots)")
                            .line("Cinq")
                            .name("??? (Spade)")
                            .line("Six")
                            .newPage()
                            .name("Yann")
                            .line("Sept")
                            .name("Rouge")
                            .line("Huit")
                            .name("Yann et Rouge")
                            .line("Neuf")
                            .name("Tout le monde sauf Mike")
                            .line("Dix")
                            .build();

            CharacterDetection detection = parser.detectCharacters(pdf, "Narrateur");

            assertThat(detection.characters())
                    .containsExactly(
                            "Alice", "MONODOM", "Draculord", "Spade", "Yann", "Rouge", "Mike");
            assertThat(detection.errors()).isEmpty();
        }

        @Test
        void similarNamesAreReported() {
            byte[] pdf =
                    TestPdf.story()
                            .newPage()
                            .name("MONODOM")
                            .line("Un")
                            .name("Monodome")
                            .line("Deux")
                            .build();

            CharacterDetection detection = parser.detectCharacters(pdf, "Narrateur");

            assertThat(detection.characters()).containsExactly("MONODOM", "Monodome");
            assertThat(messages(detection.warnings()))
                    .contains(
                            "« MONODOM » et « Monodome » se ressemblent : s'agit-il d'une faute de"
                                    + " frappe ?");
        }

        @Test
        void problemsAreReported() {
            CharacterDetection detection =
                    parser.detectCharacters(TestPdf.withoutText(), "Narrateur");

            assertThat(detection.characters()).isEmpty();
            assertThat(detection.errors())
                    .extracting(ImportIssue::code)
                    .containsExactly(ImportIssue.NO_TEXT);
        }
    }
}
