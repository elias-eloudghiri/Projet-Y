import type { BoardPlayer, RoomState } from '@/api/rooms'
import type { StoryBlock, StoryLine } from '@/api/stories'

/**
 * Who reads and where the reading goes (US-09), derived at display time from the content, the
 * reading position and the attribution: nothing of it is stored, so a move of the attribution
 * changes the reader at once.
 *
 * The position is the index of the current block (`RoomState.position`): a line once the reading
 * has started, or `blocks.length` for the end of the story. Transitions and images are shown to
 * everyone but never read (docs/convention-pdf.md, section 4): they are never a position.
 */

export function isLine(block: StoryBlock | undefined): block is StoryLine {
  return block?.type === 'line'
}

/**
 * Players who read a block, without duplicates, in the order of the characters of the line:
 * - a line: the players of its characters (`X et Y`: of each of them, a player once);
 * - a chorus: `characterIds` holds every character but the excluded ones, and the players of the
 *   excluded characters do not read at all, even for another character (« Tout le monde sauf
 *   Mike »: everyone but Mike's player);
 * - a hidden identity (`??? (Spade)`): Spade's player, the indicator shows no character name.
 *
 * Nobody reads a transition, an image or the end of the story.
 */
export function readersOf(block: StoryBlock | undefined, state: RoomState): BoardPlayer[] {
  if (!isLine(block)) {
    return []
  }
  const players = new Map(state.players.map((p) => [p.id, p]))
  const playerOf = new Map(state.characters.map((c) => [c.id, c.playerId]))
  const excluded = new Set((block.excludedCharacterIds ?? []).map((id) => playerOf.get(id)))
  const readers = new Map<string, BoardPlayer>()
  for (const characterId of block.characterIds) {
    const player = players.get(playerOf.get(characterId) ?? '')
    if (player && !excluded.has(player.id)) {
      readers.set(player.id, player)
    }
  }
  return [...readers.values()]
}

/** Whether every player of the room reads (shown « Tout le monde »). */
export function isEveryone(readers: BoardPlayer[], state: RoomState): boolean {
  return state.players.length > 1 && readers.length === state.players.length
}

/** The next line, or the end after the last line; null at the end. */
export function nextPosition(blocks: StoryBlock[], position: number): number | null {
  if (position >= blocks.length) {
    return null
  }
  for (let i = Math.max(position + 1, 0); i < blocks.length; i++) {
    if (isLine(blocks[i])) {
      return i
    }
  }
  return blocks.length
}

/** The previous line (the last one from the end); null on the first line. */
export function previousPosition(blocks: StoryBlock[], position: number): number | null {
  for (let i = Math.min(position, blocks.length) - 1; i >= 0; i--) {
    if (isLine(blocks[i])) {
      return i
    }
  }
  return null
}

/** Number of the line at a position among the lines of the story (1 for the first), 0 if none. */
export function lineNumber(blocks: StoryBlock[], position: number): number {
  return blocks.slice(0, position + 1).filter(isLine).length
}

export function lineCount(blocks: StoryBlock[]): number {
  return blocks.filter(isLine).length
}
