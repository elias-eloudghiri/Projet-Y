package com.example.back.room;

import com.example.back.room.RoomService.Player;
import com.example.back.story.StoryBlock;
import com.example.back.story.StoryContentRepository;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Attribution board (US-06): who plays which character, the start of the reading and its position
 * (US-09). The server is the source of truth: every change is checked and saved under a lock on the
 * room row, then broadcast once committed (see RoomBroadcaster).
 */
@Service
@RequiredArgsConstructor
public class RoomBoardService {

    private final RoomRepository repository;
    private final StoryContentRepository contents;
    private final RoomPresence presence;
    private final ApplicationEventPublisher events;

    /**
     * @param meId the caller's participant id, for the front to recognize its player
     */
    public record Board(UUID meId, RoomState state) {}

    /** Full state, reserved to participants (404 otherwise, like {@link RoomService}). */
    @Transactional(readOnly = true)
    public Board get(String code, Player player) {
        Room room = repository.findByCode(code).orElseThrow(RoomException::notFound);
        RoomParticipant me =
                room.findParticipant(player.subject(), player.guest())
                        .orElseThrow(RoomException::notFound);
        return new Board(me.getId(), state(room));
    }

    /**
     * Text of the room's story, reserved to participants (404 otherwise, like {@link #get}). Empty
     * for a story imported before its PDF was analysed.
     */
    @Transactional(readOnly = true)
    public List<StoryBlock> content(String code, Player player) {
        Room room = repository.findByCode(code).orElseThrow(RoomException::notFound);
        room.findParticipant(player.subject(), player.guest()).orElseThrow(RoomException::notFound);
        return blocks(room);
    }

    /**
     * Object key of an image of the room's story, reserved to participants (404 otherwise, like
     * {@link #content}). The client names the image by its number, never by its key: only the
     * images of the room's own story can be read.
     *
     * @param number from 1, in the order of the images in the content
     */
    @Transactional(readOnly = true)
    public String imageKey(String code, int number, Player player) {
        Room room = repository.findByCode(code).orElseThrow(RoomException::notFound);
        room.findParticipant(player.subject(), player.guest()).orElseThrow(RoomException::notFound);
        List<StoryBlock.Image> images =
                blocks(room).stream()
                        .filter(StoryBlock.Image.class::isInstance)
                        .map(StoryBlock.Image.class::cast)
                        .toList();
        if (number < 1 || number > images.size()) {
            throw RoomException.imageNotFound();
        }
        return images.get(number - 1).key();
    }

    /**
     * Gives a character to a player of the room. Reserved to the creator; does not depend on the
     * room status, so that it can also be used during the reading. Giving a character to its
     * current player changes nothing and is not broadcast.
     */
    @Transactional
    public RoomState assign(String code, UUID characterId, UUID participantId, Player player) {
        Room room = lockAsCreator(code, player);
        // The attribution holds one entry per character of the story.
        if (!room.getAssignments().containsKey(characterId)) {
            throw RoomException.characterNotFound();
        }
        if (participantId == null) {
            throw RoomException.invalid("Choisis un joueur.");
        }
        if (room.findParticipant(participantId).isEmpty()) {
            throw RoomException.playerNotFound();
        }
        if (room.assign(characterId, participantId)) {
            changed(room);
        }
        return state(room);
    }

    /**
     * Starts the reading: reserved to the creator, once the planned number of players is reached
     * and each of them has a character.
     */
    @Transactional
    public RoomState start(String code, Player player) {
        Room room = lockAsCreator(code, player);
        if (room.getStatus() != RoomStatus.WAITING) {
            throw RoomException.alreadyStarted();
        }
        if (room.getParticipants().size() < room.getPlayerCount()) {
            throw RoomException.notReady("Tous les joueurs ne sont pas encore arrivés.");
        }
        if (!room.isReadyToStart()) {
            throw RoomException.notReady("Chaque joueur doit avoir au moins un personnage.");
        }
        room.start(firstLine(blocks(room)));
        changed(room);
        return state(room);
    }

    /**
     * Moves the reading (US-09): reserved to the creator, during the reading. The target is a line
     * of the story, or the end (the number of blocks): transitions and images are shown but never
     * read, so they are never a position.
     *
     * <p>Safe against double clicks: the caller sends the position it displays ({@code expected}).
     * A target already reached changes nothing and is not broadcast; a move from a position that is
     * no longer the current one is refused (409), so that two quick clicks never move twice.
     */
    @Transactional
    public RoomState moveReading(String code, Integer expected, Integer position, Player player) {
        Room room = lockAsCreator(code, player);
        if (room.getStatus() != RoomStatus.PLAYING) {
            throw RoomException.notPlaying();
        }
        if (expected == null || position == null || !isPosition(blocks(room), position)) {
            throw RoomException.invalidPosition();
        }
        if (position == room.getReadingPosition()) {
            return state(room);
        }
        if (expected != room.getReadingPosition()) {
            throw RoomException.positionConflict();
        }
        room.moveReadingTo(position);
        changed(room);
        return state(room);
    }

    /** A line of the content, or the end of the story. */
    private static boolean isPosition(List<StoryBlock> blocks, int position) {
        return position == blocks.size()
                || (position >= 0
                        && position < blocks.size()
                        && blocks.get(position) instanceof StoryBlock.Line);
    }

    /** The first line of the content; the end of the story if it has none. */
    private static int firstLine(List<StoryBlock> blocks) {
        return IntStream.range(0, blocks.size())
                .filter(i -> blocks.get(i) instanceof StoryBlock.Line)
                .findFirst()
                .orElse(blocks.size());
    }

    private List<StoryBlock> blocks(Room room) {
        return contents.find(room.getStory().getId()).orElse(List.of());
    }

    /** Non-participants get a 404, as for reading the room; other players a 403. */
    private Room lockAsCreator(String code, Player player) {
        Room room = repository.lockByCode(code).orElseThrow(RoomException::notFound);
        RoomParticipant me =
                room.findParticipant(player.subject(), player.guest())
                        .orElseThrow(RoomException::notFound);
        if (!me.isCreator()) {
            throw RoomException.notCreator();
        }
        return room;
    }

    private void changed(Room room) {
        room.stateChanged();
        events.publishEvent(new RoomBroadcaster.RoomChanged(room.getCode()));
    }

    private RoomState state(Room room) {
        return RoomState.of(room, presence.connected(room.getCode()));
    }
}
