package com.example.back.story;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.back.TestcontainersConfiguration;
import com.example.back.auth.AuthCookies;
import com.example.back.config.StorageProperties;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Import of RED MOON, the story the convention was written from (docs/convention-pdf.md, section
 * 8). The PDF belongs to the client and is not committed: set REDMOON_PDF to its path to run this
 * test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestPropertySource(properties = "app.stories.pdf-max-size=10MB")
@EnabledIfEnvironmentVariable(named = "REDMOON_PDF", matches = ".+")
class RedMoonImportIntegrationTest {

    /** Section 8 of the convention, narrator left out (always added). */
    private static final List<String> CAST =
            List.of(
                    "???",
                    "Spade",
                    "Alice",
                    "Yann",
                    "Mike",
                    "Mohliot",
                    "Wendy",
                    "Stella",
                    "Rouge",
                    "Luminès",
                    "MONODOM",
                    "Draculord",
                    "Ruby");

    @Autowired private MockMvc mvc;

    @Autowired private StoryRepository stories;

    @Autowired private StoryContentRepository contents;

    @Autowired private S3Client s3;

    @Autowired private StorageProperties storage;

    @Test
    void redMoonIsImportedWithoutAnyChange() throws Exception {
        byte[] pdf = Files.readAllBytes(Path.of(System.getenv("REDMOON_PDF")));
        Cookie admin = admin();
        MockMultipartFile file =
                new MockMultipartFile("pdf", "red-moon.pdf", "application/pdf", pdf);

        // The form is pre-filled with the characters of section 8.
        String analysis =
                mvc.perform(multipart("/api/admin/stories/analyze").file(file).cookie(admin))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        List<String> detected = JsonPath.read(analysis, "$.characters");
        assertThat(detected).containsExactlyInAnyOrderElementsOf(CAST);
        assertThat((List<?>) JsonPath.read(analysis, "$.errors")).isEmpty();

        String title = "RED MOON " + UUID.randomUUID();
        MvcResult result =
                mvc.perform(
                                multipart("/api/admin/stories")
                                        .file(story(title))
                                        .file(file)
                                        .cookie(admin))
                        .andExpect(status().isCreated())
                        .andReturn();
        String body = result.getResponse().getContentAsString();
        // MONODOM ends page 46 without a line: an image follows, then Mohliot.
        List<String> warnings = JsonPath.read(body, "$.warnings[*].message");
        assertThat(warnings)
                .containsExactly("Page 46 : « MONODOM » n'est suivi d'aucune réplique.");

        UUID id = UUID.fromString(JsonPath.read(body, "$.id"));
        Story saved = stories.findWithCharactersById(id).orElseThrow();
        List<UUID> ids = saved.getCharacters().stream().map(StoryCharacter::getId).toList();
        List<StoryBlock> blocks = contents.find(id).orElseThrow();

        assertThat(blocks).hasSize(550);
        assertThat(blocks.stream().filter(b -> b instanceof StoryBlock.Line)).hasSize(498);
        assertThat(blocks.stream().filter(b -> b instanceof StoryBlock.Transition)).hasSize(43);
        List<StoryBlock.Image> images =
                blocks.stream()
                        .filter(b -> b instanceof StoryBlock.Image)
                        .map(StoryBlock.Image.class::cast)
                        .toList();
        assertThat(images).hasSize(9);
        String folder = saved.getPdfKey().replace("story.pdf", "");
        for (StoryBlock.Image image : images) {
            assertThat(image.key()).startsWith(folder + "images/").endsWith(".jpg");
            s3.headObject(b -> b.bucket(storage.bucket()).key(image.key()));
        }

        Lines lines = new Lines(ids);
        // Page 2: hidden voice, transition at the left.
        assertThat(blocks.subList(0, 9))
                .containsExactly(
                        lines.of("Spade", "C’est une rude pluie aujourd’hui"),
                        lines.of("???", "…"),
                        lines.of(
                                "Spade",
                                "Ton âme a quitté ton corps ? La vie peut vraiment faire mal"
                                        + " parfois"),
                        lines.of("???", "…"),
                        lines.of("Spade", "Je peux t’aider, je réitère ma proposition"),
                        lines.of("???", "…"),
                        lines.of(
                                "Spade",
                                "Je te garantis que si tu acceptes, ton plus grand rêve sera à ta"
                                        + " portée"),
                        lines.of("???", "J’accepte"),
                        new StoryBlock.Transition("Retour au présent"));
        // Page 3: « Alice : » and a line on two lines.
        assertThat(blocks)
                .containsSubsequence(
                        lines.of(
                                "Alice",
                                "Wow, elle fonctionne ! J’ai une vraie prothèse métallique !"),
                        lines.of("Yann", "Des options ?"),
                        lines.of("Alice", "Du genre, rayon laser, rocket punch, wi-fi …"));
        // Page 29: precision after the name.
        assertThat(blocks)
                .contains(
                        new StoryBlock.Line(
                                List.of(lines.id("Draculord")),
                                null,
                                "et une horde de robots",
                                null,
                                List.of(
                                        "Nous avons appris la vérité, nous machines humanoïdes de"
                                                + " la Spirit Forest vous avez détruit notre"
                                                + " habitat")));
        // Page 38: « ??? » in Aptos at the left, first paragraph on the left, didascalies.
        assertThat(blocks)
                .containsSubsequence(
                        new StoryBlock.Transition("*pièces métalliques s’assemblent*"),
                        lines.of("Mohliot", "Qu’est ce qui se passe ?"),
                        lines.of("???", "*se lève*"),
                        lines.of("Mohliot", "Toi ? Mais …"),
                        lines.of("???", "NOUVELLES DIRECTIVES ACTIVEES", "*se déplace*"),
                        lines.of("Mohliot", "MONODOM ?!"),
                        lines.of("MONODOM", "*assemble des pièces*"));
        // Page 57: 47 pt inside a line, narration at the left shown as a transition.
        assertThat(blocks)
                .containsSubsequence(
                        lines.of("Wendy", "CREVE !!!!!!", "*explosion*"),
                        lines.of("MONODOM", "*s’effondre*"),
                        new StoryBlock.Transition(
                                "Mohliot activa le générateur et accompagna Wendy au vaisseau pour"
                                        + " la soigner"),
                        new StoryBlock.Transition("Générateurs activés 3/5"),
                        new StoryBlock.Transition("Ailleurs"));
        // Page 69: two characters together, then two transitions.
        assertThat(blocks.subList(blocks.size() - 3, blocks.size()))
                .containsExactly(
                        new StoryBlock.Line(
                                List.of(lines.id("Mike"), lines.id("Rouge")),
                                null,
                                null,
                                null,
                                List.of("*s’effondre*")),
                        new StoryBlock.Transition("Je compte sur vous"),
                        new StoryBlock.Transition("A SUIVRE"));
        // Chorus with an exception.
        assertThat(blocks)
                .anySatisfy(
                        b ->
                                assertThat(b)
                                        .isInstanceOfSatisfying(
                                                StoryBlock.Line.class,
                                                l -> {
                                                    assertThat(l.label())
                                                            .isEqualTo("Tout le monde sauf Mike");
                                                    assertThat(l.excludedCharacterIds())
                                                            .containsExactly(lines.id("Mike"));
                                                    assertThat(l.characterIds())
                                                            .hasSize(13)
                                                            .doesNotContain(lines.id("Mike"));
                                                }));
    }

    /** Lines of RED MOON by character name. */
    private record Lines(List<UUID> ids) {
        UUID id(String name) {
            return name.equals("Narrateur") ? ids.getFirst() : ids.get(CAST.indexOf(name) + 1);
        }

        StoryBlock.Line of(String name, String... paragraphs) {
            return new StoryBlock.Line(List.of(id(name)), null, null, null, List.of(paragraphs));
        }
    }

    private static MockMultipartFile story(String title) {
        String characters = String.join("\",\"", CAST);
        String json =
                "{\"title\":\""
                        + title
                        + "\",\"description\":\"La fin.\",\"maxPlayers\":4,\"characters\":[\""
                        + characters
                        + "\"]}";
        return new MockMultipartFile(
                "story",
                "",
                MediaType.APPLICATION_JSON_VALUE,
                json.getBytes(StandardCharsets.UTF_8));
    }

    private Cookie admin() throws Exception {
        MvcResult login =
                mvc.perform(
                                post("/api/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"pseudo\":\"admin-000000\",\"password\":\"admin-test-password\"}")
                                        .with(
                                                request -> {
                                                    request.setRemoteAddr("10.8.0.1");
                                                    return request;
                                                }))
                        .andExpect(status().isOk())
                        .andReturn();
        return new Cookie(
                AuthCookies.ACCESS, login.getResponse().getCookie(AuthCookies.ACCESS).getValue());
    }
}
