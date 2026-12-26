package com.example.back.story;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.back.MutableClock;
import com.example.back.TestcontainersConfiguration;
import com.example.back.auth.AuthCookies;
import com.example.back.config.StorageProperties;
import com.example.back.story.pdf.TestPdf;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.awt.Color;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import software.amazon.awssdk.services.s3.S3Client;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class AdminStoryIntegrationTest {

    /** A story following the convention: the narrator, an image, then Alice. */
    private static final byte[] PDF =
            TestPdf.story()
                    .newPage()
                    .name("Narrateur")
                    .line("Il était une fois")
                    .image(Color.GREEN, 200, 100)
                    .name("Alice")
                    .line("Bonjour [rire]")
                    .build();

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0};

    /** Each login from its own address, away from the login rate limiter. */
    private static final AtomicInteger LOGIN_IP = new AtomicInteger();

    @Autowired private MockMvc mvc;

    @Autowired private StoryRepository storyRepository;

    @Autowired private StoryContentRepository contents;

    @Autowired private S3Client s3;

    @Autowired private MutableClock clock;

    @Autowired private StorageProperties storage;

    private Cookie admin;

    @BeforeEach
    void loginAdmin() throws Exception {
        clock.reset();
        admin = accessCookie(login("admin-000000", "admin-test-password"));
    }

    // --- Access ---

    @Test
    void anonymousIsRejected() throws Exception {
        mvc.perform(get("/api/admin/stories")).andExpect(status().isUnauthorized());
        mvc.perform(upload(storyJson(uniqueTitle(), 2, "\"Alice\""), pdf()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void userIsForbidden() throws Exception {
        Cookie user =
                accessCookie(
                        mvc.perform(
                                        post("/api/auth/register")
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content(
                                                        "{\"password\":\"correct-horse-battery\"}"))
                                .andExpect(status().isCreated())
                                .andReturn());

        assertForbidden(user);
    }

    @Test
    void guestIsForbidden() throws Exception {
        Cookie guest =
                accessCookie(
                        mvc.perform(post("/api/auth/guest"))
                                .andExpect(status().isOk())
                                .andReturn());

        assertForbidden(guest);
    }

    private void assertForbidden(Cookie access) throws Exception {
        long stories = storyRepository.count();
        int objects = objectCount();

        mvc.perform(get("/api/admin/stories").cookie(access)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/stories/limits").cookie(access))
                .andExpect(status().isForbidden());
        mvc.perform(upload(storyJson(uniqueTitle(), 2, "\"Alice\""), pdf()).cookie(access))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/admin/stories/analyze").file(pdf()).cookie(access))
                .andExpect(status().isForbidden());

        assertThat(storyRepository.count()).isEqualTo(stories);
        assertThat(objectCount()).isEqualTo(objects);
    }

    // --- Creation ---

    @Test
    void adminCreatesStoryWithNarratorFirstAndPdfInBucket() throws Exception {
        String title = uniqueTitle();

        MvcResult result =
                mvc.perform(
                                upload(
                                                storyJson(
                                                        "  " + title + "  ",
                                                        3,
                                                        "\" Alice \", \"Bob\""),
                                                pdf())
                                        .cookie(admin))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.title").value(title))
                        .andExpect(jsonPath("$.description").value("Une description."))
                        .andExpect(jsonPath("$.maxPlayers").value(3))
                        .andExpect(jsonPath("$.characters[0]").value("Narrateur"))
                        .andExpect(jsonPath("$.characters[1]").value("Alice"))
                        .andExpect(jsonPath("$.characters[2]").value("Bob"))
                        .andExpect(jsonPath("$.pdfSize").value(PDF.length))
                        .andExpect(
                                jsonPath("$.warnings[*].code")
                                        .value(
                                                org.hamcrest.Matchers.containsInAnyOrder(
                                                        ImportIssue.BRACKETS,
                                                        ImportIssue.UNUSED_CHARACTER)))
                        .andExpect(jsonPath("$.warnings[1].text").value("Bob"))
                        .andReturn();

        UUID id = UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
        Story story =
                storyRepository.findAllByOrderByCreatedAtDesc().stream()
                        .filter(s -> s.getId().equals(id))
                        .findFirst()
                        .orElseThrow();
        assertThat(story.getCharacters())
                .extracting(StoryCharacter::getName, StoryCharacter::isNarrator)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Narrateur", true),
                        org.assertj.core.groups.Tuple.tuple("Alice", false),
                        org.assertj.core.groups.Tuple.tuple("Bob", false));
        assertThat(story.getCreatedBy()).isNotNull();

        var object = s3.getObjectAsBytes(b -> b.bucket(storage.bucket()).key(story.getPdfKey()));
        assertThat(object.asByteArray()).isEqualTo(PDF);
        assertThat(object.response().contentType()).isEqualTo("application/pdf");

        // Content analysed from the PDF, characters by id, image extracted next to the PDF.
        List<UUID> ids = story.getCharacters().stream().map(StoryCharacter::getId).toList();
        List<StoryBlock> blocks = contents.find(id).orElseThrow();
        String folder = story.getPdfKey().replace("story.pdf", "");
        assertThat(blocks)
                .containsExactly(
                        new StoryBlock.Line(
                                List.of(ids.get(0)),
                                null,
                                null,
                                null,
                                List.of("Il était une fois")),
                        new StoryBlock.Image(folder + "images/1.jpg", 40, 30),
                        new StoryBlock.Line(
                                List.of(ids.get(1)), null, null, null, List.of("Bonjour [rire]")));
        var image =
                s3.getObjectAsBytes(b -> b.bucket(storage.bucket()).key(folder + "images/1.jpg"));
        assertThat(image.response().contentType()).isEqualTo("image/jpeg");
    }

    @Test
    void deletingAStoryDeletesItsContent() throws Exception {
        String title = uniqueTitle();
        create(title);
        Story story =
                storyRepository.findAllByOrderByCreatedAtDesc().stream()
                        .filter(s -> s.getTitle().equals(title))
                        .findFirst()
                        .orElseThrow();
        assertThat(contents.find(story.getId())).isPresent();

        storyRepository.delete(story);

        assertThat(contents.find(story.getId())).isEmpty();
    }

    // --- PDF analysis ---

    @Test
    void pdfThatCannotBeInterpretedIsRejectedWithEveryError() throws Exception {
        byte[] wrong =
                TestPdf.story()
                        .newPage()
                        .name("Alicia")
                        .line("Un")
                        .image(Color.GREEN, 200, 100)
                        .name("Zorglub")
                        .line("Deux [rire]")
                        .build();
        long stories = storyRepository.count();
        int objects = objectCount();

        mvc.perform(upload(storyJson(uniqueTitle(), 2, "\"Alice\""), pdf(wrong)).cookie(admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PDF"))
                .andExpect(
                        jsonPath("$.message").value("Le PDF ne peut pas être importé : 2 erreurs."))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[0].code").value(ImportIssue.UNKNOWN_CHARACTER))
                .andExpect(jsonPath("$.errors[0].page").value(2))
                .andExpect(jsonPath("$.errors[0].text").value("Alicia"))
                .andExpect(jsonPath("$.errors[0].rule").value(ImportIssue.RULE_NAMES))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value(
                                        "Page 2 : « Alicia » n'est pas un personnage déclaré."
                                                + " Vouliez-vous dire « Alice » ?"))
                .andExpect(jsonPath("$.errors[1].text").value("Zorglub"))
                .andExpect(jsonPath("$.warnings[0].code").value(ImportIssue.BRACKETS));

        assertThat(storyRepository.count()).isEqualTo(stories);
        assertThat(objectCount()).isEqualTo(objects);
    }

    @Test
    void pdfWithoutTextIsRejected() throws Exception {
        assertRejected(
                storyJson(uniqueTitle(), 2, "\"Alice\""),
                pdf(TestPdf.withoutText()),
                400,
                "Le PDF ne peut pas être importé : Le PDF ne contient pas de texte exploitable"
                        + " (document scanné ?).");
    }

    @Test
    void analysisFindsTheCharactersWithoutStoringAnything() throws Exception {
        byte[] story =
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
                        .name("MONODOM")
                        .build();
        long stories = storyRepository.count();
        int objects = objectCount();

        mvc.perform(multipart("/api/admin/stories/analyze").file(pdf(story)).cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.characters.length()").value(2))
                .andExpect(jsonPath("$.characters[0]").value("Alice"))
                .andExpect(jsonPath("$.characters[1]").value("MONODOM"))
                .andExpect(jsonPath("$.errors.length()").value(0))
                .andExpect(jsonPath("$.warnings[0].code").value(ImportIssue.NAME_WITHOUT_LINE));

        assertThat(storyRepository.count()).isEqualTo(stories);
        assertThat(objectCount()).isEqualTo(objects);
    }

    @Test
    void analysisReportsAnUnusablePdf() throws Exception {
        mvc.perform(
                        multipart("/api/admin/stories/analyze")
                                .file(pdf(TestPdf.withoutText()))
                                .cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.characters.length()").value(0))
                .andExpect(jsonPath("$.errors[0].code").value(ImportIssue.NO_TEXT));
    }

    @Test
    void analysisChecksTheFile() throws Exception {
        mvc.perform(multipart("/api/admin/stories/analyze").cookie(admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Le PDF de l'histoire est obligatoire."));
        mvc.perform(
                        multipart("/api/admin/stories/analyze")
                                .file(
                                        new MockMultipartFile(
                                                "pdf", "histoire.pdf", "application/pdf", PNG))
                                .cookie(admin))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void adminListsStoriesNewestFirst() throws Exception {
        String first = uniqueTitle();
        String second = uniqueTitle();
        create(first);
        clock.advance(Duration.ofMinutes(1));
        create(second);

        MvcResult result =
                mvc.perform(get("/api/admin/stories").cookie(admin))
                        .andExpect(status().isOk())
                        .andReturn();
        String body = result.getResponse().getContentAsString();
        java.util.List<String> titles = JsonPath.read(body, "$[*].title");
        assertThat(titles).containsSubsequence(second, first);
        java.util.List<String> characters =
                JsonPath.read(body, "$[?(@.title == '" + second + "')].characters[*]");
        assertThat(characters).containsExactly("Narrateur", "Alice");
    }

    @Test
    void limitsExposePdfMaxSize() throws Exception {
        mvc.perform(get("/api/admin/stories/limits").cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pdfMaxSize").value(64 * 1024));
    }

    // --- Field validation ---

    @Test
    void missingTitleIsRejected() throws Exception {
        assertRejected(storyJson("   ", 2, "\"Alice\""), pdf(), 400, "Le titre est obligatoire.");
    }

    @Test
    void tooLongTitleIsRejected() throws Exception {
        assertRejected(
                storyJson("t".repeat(121), 2, "\"Alice\""),
                pdf(),
                400,
                "Le titre doit contenir au plus 120 caractères.");
    }

    @Test
    void missingDescriptionIsRejected() throws Exception {
        String json =
                "{\"title\":\"" + uniqueTitle() + "\",\"maxPlayers\":2,\"characters\":[\"A\"]}";
        assertRejected(json, pdf(), 400, "La description est obligatoire.");
    }

    @Test
    void maxPlayersOutsideTwoToFourIsRejected() throws Exception {
        for (String count : new String[] {"1", "5", "null"}) {
            assertRejected(
                    storyJson(uniqueTitle(), count, "\"A\", \"B\", \"C\", \"D\", \"E\""),
                    pdf(),
                    400,
                    "Le nombre maximum de joueurs doit être 2, 3 ou 4.");
        }
    }

    @Test
    void fewerCharactersThanPlayersIsRejected() throws Exception {
        assertRejected(
                storyJson(uniqueTitle(), 4, "\"Alice\", \"Bob\""),
                pdf(),
                400,
                "Il faut au moins 4 personnages, narrateur compris, pour 4 joueurs : chaque"
                        + " joueur doit en incarner au moins un.");
    }

    @Test
    void blankCharacterNameIsRejected() throws Exception {
        assertRejected(
                storyJson(uniqueTitle(), 2, "\"Alice\", \" \""),
                pdf(),
                400,
                "Le nom du personnage n° 2 est vide.");
    }

    @Test
    void duplicateCharacterIgnoringCaseIsRejected() throws Exception {
        assertRejected(
                storyJson(uniqueTitle(), 2, "\"Alice\", \"alice\""),
                pdf(),
                400,
                "Le personnage « alice » apparaît plusieurs fois.");
    }

    @Test
    void narratorCannotBeAddedTwice() throws Exception {
        assertRejected(
                storyJson(uniqueTitle(), 2, "\"narrateur\""),
                pdf(),
                400,
                "Le narrateur est ajouté automatiquement : ne le saisis pas une seconde fois.");
    }

    @Test
    void duplicateTitleIgnoringCaseIsRejected() throws Exception {
        String title = uniqueTitle();
        create(title);

        assertRejected(
                storyJson(title.toUpperCase(), 2, "\"Alice\""),
                pdf(),
                409,
                "Une histoire porte déjà ce titre.");
    }

    // --- PDF upload ---

    @Test
    void missingPdfIsRejected() throws Exception {
        assertRejected(
                storyJson(uniqueTitle(), 2, "\"Alice\""),
                null,
                400,
                "Le PDF de l'histoire est obligatoire.");
    }

    @Test
    void nonPdfContentTypeIsRejected() throws Exception {
        assertRejected(
                storyJson(uniqueTitle(), 2, "\"Alice\""),
                new MockMultipartFile("pdf", "histoire.png", "image/png", PNG),
                415,
                "Le fichier « histoire.png » n'est pas un PDF.");
    }

    @Test
    void fileDeclaredAsPdfButWithOtherContentIsRejected() throws Exception {
        assertRejected(
                storyJson(uniqueTitle(), 2, "\"Alice\""),
                new MockMultipartFile("pdf", "histoire.pdf", "application/pdf", PNG),
                415,
                "Le fichier « histoire.pdf » n'est pas un PDF.");
    }

    @Test
    void pdfOverConfiguredMaxSizeIsRejected() throws Exception {
        byte[] large = Arrays.copyOf(PDF, 64 * 1024 + 1);

        assertRejected(
                storyJson(uniqueTitle(), 2, "\"Alice\""),
                new MockMultipartFile("pdf", "histoire.pdf", "application/pdf", large),
                413,
                "Le PDF dépasse la taille maximale de 64 Ko.");
    }

    // --- Helpers ---

    /** A refused import leaves neither a row nor a file behind. */
    private void assertRejected(String json, MockMultipartFile pdf, int status, String message)
            throws Exception {
        long stories = storyRepository.count();
        int objects = objectCount();

        mvc.perform(upload(json, pdf).cookie(admin))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.message").value(message));

        assertThat(storyRepository.count()).isEqualTo(stories);
        assertThat(objectCount()).isEqualTo(objects);
    }

    private void create(String title) throws Exception {
        mvc.perform(upload(storyJson(title, 2, "\"Alice\""), pdf()).cookie(admin))
                .andExpect(status().isCreated());
    }

    private static MockMultipartHttpServletRequestBuilder upload(
            String json, MockMultipartFile pdf) {
        var request =
                multipart("/api/admin/stories")
                        .file(
                                new MockMultipartFile(
                                        "story",
                                        "",
                                        MediaType.APPLICATION_JSON_VALUE,
                                        json.getBytes(StandardCharsets.UTF_8)));
        return pdf == null ? request : request.file(pdf);
    }

    private static MockMultipartFile pdf() {
        return pdf(PDF);
    }

    private static MockMultipartFile pdf(byte[] content) {
        return new MockMultipartFile("pdf", "histoire.pdf", "application/pdf", content);
    }

    private static String storyJson(String title, Object maxPlayers, String characters) {
        return "{\"title\":\""
                + title
                + "\",\"description\":\"Une description.\",\"maxPlayers\":"
                + maxPlayers
                + ",\"characters\":["
                + characters
                + "]}";
    }

    private static String uniqueTitle() {
        return "Histoire " + UUID.randomUUID();
    }

    private int objectCount() {
        return s3.listObjectsV2(b -> b.bucket(storage.bucket())).keyCount();
    }

    private ResultActions loginRequest(String pseudo, String password) throws Exception {
        String ip = "10.9.0." + LOGIN_IP.incrementAndGet();
        return mvc.perform(
                post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                "{\"pseudo\":\"" + pseudo + "\",\"password\":\"" + password + "\"}")
                        .with(
                                request -> {
                                    request.setRemoteAddr(ip);
                                    return request;
                                }));
    }

    private MvcResult login(String pseudo, String password) throws Exception {
        return loginRequest(pseudo, password).andExpect(status().isOk()).andReturn();
    }

    private static Cookie accessCookie(MvcResult result) {
        Cookie cookie = result.getResponse().getCookie(AuthCookies.ACCESS);
        assertThat(cookie).isNotNull();
        return new Cookie(AuthCookies.ACCESS, cookie.getValue());
    }
}
