package com.example.back.room;

import com.example.back.config.RoomProperties;
import com.example.back.room.RoomService.Player;
import com.example.back.storage.ObjectStorage;
import com.example.back.storage.ObjectStorage.StoredObject;
import com.example.back.story.StoryBlock;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.DisconnectedClientHelper;

/**
 * Rooms, identified by their public code. Creation is reserved to accounts (see SecurityConfig);
 * accounts and guests may join.
 */
@RestController
@RequestMapping("/api/rooms")
@RequiredArgsConstructor
public class RoomController {

    /** Images of a story never change once imported. */
    static final CacheControl IMAGE_CACHE =
            CacheControl.maxAge(Duration.ofDays(365)).cachePrivate().immutable();

    private final RoomService roomService;
    private final RoomBoardService boardService;
    private final ObjectStorage storage;
    private final RoomProperties properties;

    public record StorySummary(UUID id, String title, int maxPlayers) {}

    /**
     * @param isMe whether this participant is the caller
     */
    public record ParticipantResponse(
            String pseudo,
            String color,
            @JsonProperty("isGuest") boolean isGuest,
            @JsonProperty("isCreator") boolean isCreator,
            @JsonProperty("isMe") boolean isMe) {}

    /** Never carries the password hash nor any internal id besides the story one. */
    public record RoomResponse(
            String code,
            String shareUrl,
            StorySummary story,
            int playerCount,
            RoomStatus status,
            List<ParticipantResponse> participants) {}

    public record JoinRequest(String password) {}

    /**
     * @param blocks in reading order (docs/convention-pdf.md)
     */
    public record StoryContentResponse(List<StoryBlock> blocks) {}

    /**
     * @param participantId the player's id, as given in {@link RoomState.PlayerState#id()}
     */
    public record AssignRequest(UUID participantId) {}

    /**
     * @param expected the position the caller displays, so that a double click moves only once
     * @param position the target: a line of the story, or the number of blocks for the end
     */
    public record PositionRequest(Integer expected, Integer position) {}

    /**
     * @param participant the caller's participation
     */
    public record JoinResponse(
            ParticipantResponse participant, List<ParticipantResponse> participants) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RoomResponse create(
            @RequestBody RoomService.NewRoom room, @AuthenticationPrincipal Jwt jwt) {
        Player player = Player.from(jwt);
        return toResponse(roomService.create(room, player.subject()), player);
    }

    @GetMapping("/{code}")
    public RoomResponse get(@PathVariable String code, @AuthenticationPrincipal Jwt jwt) {
        Player player = Player.from(jwt);
        return toResponse(roomService.getForParticipant(normalize(code), player), player);
    }

    /** Reserved to participants; also tells the front whether the caller is already in. */
    @GetMapping("/{code}/participants")
    public List<ParticipantResponse> participants(
            @PathVariable String code, @AuthenticationPrincipal Jwt jwt) {
        Player player = Player.from(jwt);
        return toParticipants(roomService.getParticipants(normalize(code), player), player);
    }

    @PostMapping("/{code}/join")
    public JoinResponse join(
            @PathVariable String code,
            @RequestBody JoinRequest request,
            @AuthenticationPrincipal Jwt jwt,
            HttpServletRequest http) {
        Player player = Player.from(jwt);
        RoomService.JoinResult result =
                roomService.join(normalize(code), request.password(), player, http.getRemoteAddr());
        return new JoinResponse(
                toParticipant(result.participant(), player), toParticipants(result.room(), player));
    }

    /** Full state of the room and attribution board, reserved to participants. */
    @GetMapping("/{code}/board")
    public RoomBoardService.Board board(
            @PathVariable String code, @AuthenticationPrincipal Jwt jwt) {
        return boardService.get(normalize(code), Player.from(jwt));
    }

    /**
     * Text of the room's story, without colours; reserved to participants. Images come without
     * their object key: the front gets them by number from {@link #image}.
     */
    @GetMapping("/{code}/content")
    public StoryContentResponse content(
            @PathVariable String code, @AuthenticationPrincipal Jwt jwt) {
        return new StoryContentResponse(
                boardService.content(normalize(code), Player.from(jwt)).stream()
                        .map(RoomController::withoutKey)
                        .toList());
    }

    /**
     * Image of the room's story (US-10), read from the private bucket; reserved to participants,
     * 404 otherwise or for an image that does not exist.
     *
     * <p>A story is never modified once imported: the browser may keep the image for a year. {@code
     * private}, because the answer depends on the caller: no shared cache may keep it.
     *
     * @param number from 1, in the order of the images in the content
     */
    @GetMapping("/{code}/images/{number}")
    public void image(
            @PathVariable String code,
            @PathVariable int number,
            @AuthenticationPrincipal Jwt jwt,
            HttpServletResponse response)
            throws IOException {
        String key = boardService.imageKey(normalize(code), number, Player.from(jwt));
        // Never anything but an image, even if the content pointed elsewhere.
        MediaType type = imageType(key).orElseThrow(RoomException::imageNotFound);
        // Written by hand rather than returned, so that the S3 stream is closed whatever happens.
        try (StoredObject image = storage.open(key).orElseThrow(RoomException::imageNotFound)) {
            response.setContentType(type.toString());
            response.setContentLengthLong(image.size());
            response.setHeader(HttpHeaders.CACHE_CONTROL, IMAGE_CACHE.getHeaderValue());
            image.content().transferTo(response.getOutputStream());
        } catch (IOException e) {
            // A player who leaves the page stops the download: not an error of the server.
            if (!DisconnectedClientHelper.isClientDisconnectedException(e)) {
                throw e;
            }
        }
    }

    /** Gives a character to a player; reserved to the creator. Returns the new state. */
    @PutMapping("/{code}/assignments/{characterId}")
    public RoomState assign(
            @PathVariable String code,
            @PathVariable UUID characterId,
            @RequestBody AssignRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return boardService.assign(
                normalize(code), characterId, request.participantId(), Player.from(jwt));
    }

    /** Starts the reading; reserved to the creator. Returns the new state. */
    @PostMapping("/{code}/start")
    public RoomState start(@PathVariable String code, @AuthenticationPrincipal Jwt jwt) {
        return boardService.start(normalize(code), Player.from(jwt));
    }

    /**
     * Moves the reading (next, previous or a given line); reserved to the creator. Returns the new
     * state; 409 POSITION_CONFLICT when the caller's position is out of date.
     */
    @PutMapping("/{code}/position")
    public RoomState moveReading(
            @PathVariable String code,
            @RequestBody PositionRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return boardService.moveReading(
                normalize(code), request.expected(), request.position(), Player.from(jwt));
    }

    private static String normalize(String code) {
        return code.toUpperCase(Locale.ROOT);
    }

    private static StoryBlock withoutKey(StoryBlock block) {
        return block instanceof StoryBlock.Image image
                ? new StoryBlock.Image(null, image.width(), image.height())
                : block;
    }

    /** From the extension given at import (StoryService): JPEG or PNG, nothing else. */
    private static Optional<MediaType> imageType(String key) {
        String name = key.toLowerCase(Locale.ROOT);
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) {
            return Optional.of(MediaType.IMAGE_JPEG);
        }
        return name.endsWith(".png") ? Optional.of(MediaType.IMAGE_PNG) : Optional.empty();
    }

    private RoomResponse toResponse(Room room, Player player) {
        return new RoomResponse(
                room.getCode(),
                shareUrl(room.getCode()),
                new StorySummary(
                        room.getStory().getId(),
                        room.getStory().getTitle(),
                        room.getStory().getMaxPlayers()),
                room.getPlayerCount(),
                room.getStatus(),
                toParticipants(room, player));
    }

    private static List<ParticipantResponse> toParticipants(Room room, Player player) {
        return room.getParticipants().stream().map(p -> toParticipant(p, player)).toList();
    }

    private static ParticipantResponse toParticipant(RoomParticipant p, Player player) {
        UUID id = player.guest() ? p.getGuestId() : p.getUserId();
        return new ParticipantResponse(
                p.getPseudo(),
                p.getColor(),
                p.isGuest(),
                p.isCreator(),
                player.subject().equals(id));
    }

    private String shareUrl(String code) {
        return properties.publicBaseUrl().replaceAll("/+$", "") + "/room/" + code;
    }
}
