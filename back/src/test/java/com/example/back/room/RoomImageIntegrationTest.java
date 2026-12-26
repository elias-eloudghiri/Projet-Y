package com.example.back.room;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.back.MutableClock;
import com.example.back.TestcontainersConfiguration;
import com.example.back.auth.AuthCookies;
import com.example.back.storage.ObjectStorage;
import com.example.back.story.Story;
import com.example.back.story.StoryCharacter;
import com.example.back.story.StoryRepository;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * US-10: images of the story, read from the private bucket through the API, by participants only
 * and by number only: no other object of the bucket can be reached.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class RoomImageIntegrationTest {

    private static final String PASSWORD = "secret-room";

    /** Not real pictures: the API relays the bytes as they are. */
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3};

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 4, 5, 6, 7};
    private static final byte[] PDF = "%PDF-1.7 secret".getBytes(StandardCharsets.US_ASCII);

    @Autowired private MockMvc mvc;

    @Autowired private StoryRepository storyRepository;

    @Autowired private ObjectStorage storage;

    @Autowired private JdbcTemplate jdbc;

    @Autowired private MutableClock clock;

    private Cookie creator;

    @BeforeEach
    void registerCreator() throws Exception {
        clock.reset();
        creator = accessCookie(register());
    }

    @Test
    void participantsGetTheImagesWithTheirTypeAndBytes() throws Exception {
        StoredStory story = story();
        String code = room(story.id());
        Cookie guest = guest();
        join(code, guest);

        for (Cookie participant : List.of(creator, guest)) {
            image(code.toLowerCase(), 1, participant)
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                    .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, story.jpeg().length))
                    .andExpect(content().bytes(story.jpeg()));
            image(code, 2, participant)
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.IMAGE_PNG))
                    .andExpect(content().bytes(PNG));
        }
    }

    /** Never modified once imported: kept a year by the browser, never by a shared cache. */
    @Test
    void imagesAreCachedLongByTheBrowserOnly() throws Exception {
        String code = room(story().id());

        MvcResult result = image(code, 1, creator).andExpect(status().isOk()).andReturn();

        String cacheControl = result.getResponse().getHeader(HttpHeaders.CACHE_CONTROL);
        assertThat(cacheControl).contains("max-age=31536000", "private", "immutable");
        assertThat(cacheControl).doesNotContain("no-store", "no-cache", "public");
        // Spring Security's anti-cache headers are not added on top.
        assertThat(result.getResponse().getHeader(HttpHeaders.PRAGMA)).isNull();
        assertThat(result.getResponse().getHeader(HttpHeaders.EXPIRES)).isNull();
        assertThat(result.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    }

    @Test
    void nonParticipantsGet404() throws Exception {
        String code = room(story().id());

        image(code, 1, guest())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"));
        image("ZZZZZZZZ", 1, creator)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"));
        mvc.perform(get("/api/rooms/" + code + "/images/1")).andExpect(status().isUnauthorized());
    }

    @Test
    void imagesThatDoNotExistGet404() throws Exception {
        StoredStory story = story();
        String code = room(story.id());

        for (int number : List.of(0, -1, 4, 1000)) {
            image(code, number, creator)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("IMAGE_NOT_FOUND"));
        }
        // Third image of the content: missing from the bucket.
        image(code, 3, creator)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("IMAGE_NOT_FOUND"));
    }

    @Test
    void noOtherObjectOfTheBucketCanBeRead() throws Exception {
        StoredStory story = story();
        String code = room(story.id());

        // A key instead of a number: refused before anything is read.
        for (String path : List.of("story.pdf", "1.jpg", story.pdfKey())) {
            MvcResult result =
                    mvc.perform(get("/api/rooms/" + code + "/images/" + path).cookie(creator))
                            .andExpect(status().is4xxClientError())
                            .andReturn();
            assertThat(result.getResponse().getContentAsByteArray()).isNotEqualTo(PDF);
        }

        // An image number always designates an image of the room's own story.
        StoredStory other = story();
        String otherCode = room(other.id());
        image(otherCode, 1, creator).andExpect(content().bytes(other.jpeg()));
        assertThat(other.jpeg()).isNotEqualTo(story.jpeg());
        image(code, 1, creator).andExpect(content().bytes(story.jpeg()));

        // Even a content pointing at the PDF would not serve it: only JPEG and PNG are images.
        jdbc.update(
                "UPDATE story_contents SET blocks = ?::jsonb WHERE story_id = ?",
                "[" + imageBlock(story.pdfKey()) + "]",
                story.id());
        image(code, 1, creator)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("IMAGE_NOT_FOUND"));
    }

    @Test
    void storyWithoutContentHasNoImage() throws Exception {
        Story saved = storyRepository.save(newStory("stories/" + UUID.randomUUID() + "/"));
        String code = room(saved.getId());

        image(code, 1, creator)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("IMAGE_NOT_FOUND"));
    }

    // --- Helpers ---

    /**
     * @param jpeg bytes of its first image, unique to the story
     */
    private record StoredStory(UUID id, String pdfKey, byte[] jpeg) {}

    /**
     * A story of two players saved directly, its files in the bucket: the PDF and two images, a
     * JPEG and a PNG. Its content holds a third image, missing from the bucket.
     */
    private StoredStory story() throws Exception {
        String folder = "stories/" + UUID.randomUUID() + "/";
        Story saved = storyRepository.save(newStory(folder));
        // Unique per story: the bytes tell which story an image comes from.
        byte[] jpeg =
                (new String(JPEG, StandardCharsets.ISO_8859_1) + saved.getId())
                        .getBytes(StandardCharsets.ISO_8859_1);
        put(saved.getPdfKey(), PDF, "application/pdf");
        put(folder + "images/1.jpg", jpeg, "image/jpeg");
        put(folder + "images/2.png", PNG, "image/png");

        UUID narrator = saved.getCharacters().stream().map(StoryCharacter::getId).findFirst().get();
        jdbc.update(
                "INSERT INTO story_contents (story_id, blocks) VALUES (?, ?::jsonb)",
                saved.getId(),
                "[{\"type\":\"line\",\"characterIds\":[\""
                        + narrator
                        + "\"],\"paragraphs\":[\"Bonjour\"]},"
                        + imageBlock(folder + "images/1.jpg")
                        + ",{\"type\":\"transition\",\"text\":\"Plus tard\"},"
                        + imageBlock(folder + "images/2.png")
                        + ","
                        + imageBlock(folder + "images/3.jpg")
                        + "]");
        return new StoredStory(saved.getId(), saved.getPdfKey(), jpeg);
    }

    private Story newStory(String folder) {
        Story story =
                new Story(
                        "Histoire " + UUID.randomUUID(),
                        "Une description.",
                        2,
                        folder + "story.pdf",
                        PDF.length,
                        null,
                        clock.instant());
        story.addCharacter("Narrateur", true);
        story.addCharacter("Alice", false);
        return story;
    }

    private static String imageBlock(String key) {
        return "{\"type\":\"image\",\"key\":\"" + key + "\",\"width\":40,\"height\":30}";
    }

    private void put(String key, byte[] bytes, String contentType) throws Exception {
        storage.put(key, new ByteArrayInputStream(bytes), bytes.length, contentType);
    }

    private ResultActions image(String code, int number, Cookie player) throws Exception {
        return mvc.perform(get("/api/rooms/" + code + "/images/" + number).cookie(player));
    }

    /** A room of two players created by {@link #creator}. */
    private String room(UUID storyId) throws Exception {
        MvcResult result =
                mvc.perform(
                                post("/api/rooms")
                                        .cookie(creator)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"storyId\":\""
                                                        + storyId
                                                        + "\",\"playerCount\":2,\"password\":\""
                                                        + PASSWORD
                                                        + "\"}"))
                        .andExpect(status().isCreated())
                        .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.code");
    }

    private void join(String code, Cookie player) throws Exception {
        // Distinct entry times: participants are listed by entry time.
        clock.advance(Duration.ofNanos(1_000));
        mvc.perform(
                        post("/api/rooms/" + code + "/join")
                                .cookie(player)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());
    }

    private MvcResult register() throws Exception {
        return mvc.perform(
                        post("/api/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isCreated())
                .andReturn();
    }

    private Cookie guest() throws Exception {
        return accessCookie(
                mvc.perform(post("/api/auth/guest")).andExpect(status().isOk()).andReturn());
    }

    private static Cookie accessCookie(MvcResult result) {
        Cookie cookie = result.getResponse().getCookie(AuthCookies.ACCESS);
        assertThat(cookie).isNotNull();
        return new Cookie(AuthCookies.ACCESS, cookie.getValue());
    }
}
