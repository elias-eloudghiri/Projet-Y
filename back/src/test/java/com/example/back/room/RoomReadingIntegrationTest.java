package com.example.back.room;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.back.MutableClock;
import com.example.back.TestcontainersConfiguration;
import com.example.back.auth.AuthCookies;
import com.example.back.story.Story;
import com.example.back.story.StoryCharacter;
import com.example.back.story.StoryRepository;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * US-09: reading position, moved by the creator only, from line to line (transitions and images are
 * never a position), saved with the shared state.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class RoomReadingIntegrationTest {

    private static final String PASSWORD = "secret-room";

    /** Positions of the content saved by {@link #room}: lines at 1, 3 and 5, end at 6. */
    private static final int FIRST_LINE = 1;

    private static final int CHORUS = 3;
    private static final int LAST_LINE = 5;
    private static final int END = 6;

    @Autowired private MockMvc mvc;

    @Autowired private StoryRepository storyRepository;

    @Autowired private JdbcTemplate jdbc;

    @Autowired private MutableClock clock;

    private Cookie creator;

    @BeforeEach
    void registerCreator() throws Exception {
        clock.reset();
        creator = accessCookie(register());
    }

    @Test
    void startPutsTheReadingOnTheFirstLine() throws Exception {
        String code = room(true);
        Cookie guest = guest();
        join(code, guest);
        assertThat(position(code, guest)).isZero();

        start(code)
                .andExpect(status().isOk())
                // The leading transition is shown but not read.
                .andExpect(jsonPath("$.position").value(FIRST_LINE));

        assertThat(position(code, guest)).isEqualTo(FIRST_LINE);
    }

    @Test
    void creatorMovesForwardAndBackAndEveryoneGetsThePosition() throws Exception {
        String code = room(true);
        Cookie guest = guest();
        join(code, guest);
        start(code).andExpect(status().isOk());
        long version = version(code, creator);

        move(code, FIRST_LINE, CHORUS, creator)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.position").value(CHORUS))
                .andExpect(jsonPath("$.version").value(version + 1));
        // Saved: a player who arrives or reloads finds the current position.
        assertThat(position(code, guest)).isEqualTo(CHORUS);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT reading_position FROM rooms WHERE code = ?",
                                Integer.class,
                                code))
                .isEqualTo(CHORUS);

        move(code, CHORUS, FIRST_LINE, creator)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.position").value(FIRST_LINE))
                .andExpect(jsonPath("$.version").value(version + 2));
    }

    @Test
    void otherParticipantsCannotMoveTheReading() throws Exception {
        String code = room(true);
        Cookie guest = guest();
        join(code, guest);
        start(code).andExpect(status().isOk());
        long version = version(code, guest);

        move(code, FIRST_LINE, CHORUS, guest)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_CREATOR"));

        assertThat(position(code, guest)).isEqualTo(FIRST_LINE);
        assertThat(version(code, guest)).isEqualTo(version);
    }

    @Test
    void nonParticipantsGet404() throws Exception {
        String code = playing();

        move(code, FIRST_LINE, CHORUS, guest())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"));
        move("ZZZZZZZZ", FIRST_LINE, CHORUS, creator).andExpect(status().isNotFound());

        assertThat(position(code, creator)).isEqualTo(FIRST_LINE);
    }

    @Test
    void theEndIsAPositionAndNothingLiesBeyond() throws Exception {
        String code = playing();
        move(code, FIRST_LINE, LAST_LINE, creator).andExpect(status().isOk());

        move(code, LAST_LINE, END, creator)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.position").value(END));
        move(code, END, END + 1, creator)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_POSITION"));
        move(code, END, LAST_LINE, creator)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.position").value(LAST_LINE));
    }

    @Test
    void onlyLinesAreValidPositions() throws Exception {
        String code = playing();
        long version = version(code, creator);

        // Leading transition (nothing before the first line), image, trailing transition.
        for (int position : List.of(-1, 0, 2, 4)) {
            move(code, FIRST_LINE, position, creator)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_POSITION"));
        }
        mvc.perform(
                        put("/api/rooms/" + code + "/position")
                                .cookie(creator)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"position\":3}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_POSITION"));
        mvc.perform(
                        put("/api/rooms/" + code + "/position")
                                .cookie(creator)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"expected\":\"un\",\"position\":3}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        assertThat(position(code, creator)).isEqualTo(FIRST_LINE);
        assertThat(version(code, creator)).isEqualTo(version);
    }

    /** Two clicks on « Suivant » before the first answer: the reading moves once. */
    @Test
    void doubleClickMovesOnce() throws Exception {
        String code = playing();
        long version = version(code, creator);

        move(code, FIRST_LINE, CHORUS, creator).andExpect(status().isOk());
        move(code, FIRST_LINE, CHORUS, creator)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.position").value(CHORUS))
                .andExpect(jsonPath("$.version").value(version + 1));

        assertThat(version(code, creator)).isEqualTo(version + 1);
    }

    /** A view out of date (another tab of the creator moved meanwhile) cannot move further. */
    @Test
    void moveFromAnOutdatedPositionIsRefused() throws Exception {
        String code = playing();
        move(code, FIRST_LINE, CHORUS, creator).andExpect(status().isOk());
        long version = version(code, creator);

        move(code, FIRST_LINE, LAST_LINE, creator)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("POSITION_CONFLICT"));

        assertThat(position(code, creator)).isEqualTo(CHORUS);
        assertThat(version(code, creator)).isEqualTo(version);
    }

    @Test
    void readingCannotMoveBeforeTheStart() throws Exception {
        String code = room(true);
        join(code, guest());

        move(code, 0, FIRST_LINE, creator)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_PLAYING"));
    }

    @Test
    void reassignmentDuringTheReadingKeepsThePosition() throws Exception {
        String code = playing();
        move(code, FIRST_LINE, CHORUS, creator).andExpect(status().isOk());
        String board = board(code, creator);
        String narrator = JsonPath.read(board, "$.state.characters[0].id");
        String creatorId = JsonPath.read(board, "$.meId");

        mvc.perform(
                        put("/api/rooms/" + code + "/assignments/" + narrator)
                                .cookie(creator)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"participantId\":\"" + creatorId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.position").value(CHORUS));
    }

    @Test
    void storyWithoutTextStartsAtItsEnd() throws Exception {
        String code = room(false);
        join(code, guest());

        start(code).andExpect(status().isOk()).andExpect(jsonPath("$.position").value(0));
        move(code, 0, 0, creator).andExpect(status().isOk());
        move(code, 0, 1, creator).andExpect(status().isBadRequest());
    }

    // --- Helpers ---

    /** A room of two players, started, with the creator and a guest. */
    private String playing() throws Exception {
        String code = room(true);
        join(code, guest());
        start(code).andExpect(status().isOk());
        return code;
    }

    private ResultActions move(String code, int expected, int position, Cookie player)
            throws Exception {
        return mvc.perform(
                put("/api/rooms/" + code + "/position")
                        .cookie(player)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expected\":" + expected + ",\"position\":" + position + "}"));
    }

    private ResultActions start(String code) throws Exception {
        return mvc.perform(post("/api/rooms/" + code + "/start").cookie(creator));
    }

    private String board(String code, Cookie player) throws Exception {
        return mvc.perform(get("/api/rooms/" + code + "/board").cookie(player))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private int position(String code, Cookie player) throws Exception {
        return JsonPath.read(board(code, player), "$.state.position");
    }

    private long version(String code, Cookie player) throws Exception {
        return JsonPath.<Number>read(board(code, player), "$.state.version").longValue();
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

    /**
     * A room of two players created by {@link #creator}, on a story of three characters saved
     * directly. With text: transition, line, image, chorus, transition, line.
     */
    private String room(boolean withText) throws Exception {
        Story story =
                new Story(
                        "Histoire " + UUID.randomUUID(),
                        "Une description.",
                        2,
                        "stories/" + UUID.randomUUID() + "/story.pdf",
                        1,
                        null,
                        clock.instant());
        story.addCharacter("Narrateur", true);
        story.addCharacter("Alice", false);
        story.addCharacter("Yann", false);
        Story saved = storyRepository.save(story);
        if (withText) {
            List<UUID> ids = saved.getCharacters().stream().map(StoryCharacter::getId).toList();
            jdbc.update(
                    "INSERT INTO story_contents (story_id, blocks) VALUES (?, ?::jsonb)",
                    saved.getId(),
                    "[{\"type\":\"transition\",\"text\":\"Ailleurs\"},"
                            + line(List.of(ids.get(0)), null)
                            + ",{\"type\":\"image\",\"key\":\"k\",\"width\":1,\"height\":1},"
                            + line(ids, "Tout le monde")
                            + ",{\"type\":\"transition\",\"text\":\"Plus tard\"},"
                            + line(List.of(ids.get(1)), null)
                            + "]");
        }
        MvcResult result =
                mvc.perform(
                                post("/api/rooms")
                                        .cookie(creator)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"storyId\":\""
                                                        + saved.getId()
                                                        + "\",\"playerCount\":2,\"password\":\""
                                                        + PASSWORD
                                                        + "\"}"))
                        .andExpect(status().isCreated())
                        .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.code");
    }

    private static String line(List<UUID> characters, String label) {
        StringBuilder ids = new StringBuilder();
        for (UUID id : characters) {
            ids.append(ids.isEmpty() ? "" : ",").append('"').append(id).append('"');
        }
        return "{\"type\":\"line\",\"characterIds\":["
                + ids
                + "]"
                + (label == null ? "" : ",\"label\":\"" + label + "\"")
                + ",\"paragraphs\":[\"Bonjour\"]}";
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
