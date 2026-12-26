import { describe, expect, it } from 'vitest'
import type { RoomState } from '@/api/rooms'
import type { StoryBlock, StoryLine } from '@/api/stories'
import {
  isEveryone,
  lineCount,
  lineNumber,
  nextPosition,
  previousPosition,
  readersOf,
} from '../readers'

/** Three players; the creator plays Alice and Yann, the guest the narrator, the third Mike. */
function roomState(narratorPlayer = 'p-guest'): RoomState {
  const player = (id: string, pseudo: string, color: string) => ({
    id,
    pseudo,
    color,
    isGuest: id === 'p-guest',
    isCreator: id === 'p-creator',
    connected: true,
  })
  return {
    version: 1,
    status: 'PLAYING',
    playerCount: 3,
    players: [
      player('p-creator', 'lerat-000001', '#60A5FA'),
      player('p-guest', 'lechat-000002', '#F472B6'),
      player('p-third', 'lours-000003', '#FBBF24'),
    ],
    characters: [
      { id: 'c-narrator', name: 'Narrateur', isNarrator: true, playerId: narratorPlayer },
      { id: 'c-alice', name: 'Alice', isNarrator: false, playerId: 'p-creator' },
      { id: 'c-yann', name: 'Yann', isNarrator: false, playerId: 'p-creator' },
      { id: 'c-mike', name: 'Mike', isNarrator: false, playerId: 'p-third' },
    ],
    position: 0,
  }
}

function line(characterIds: string[], extra: Partial<StoryLine> = {}): StoryLine {
  return { type: 'line', characterIds, paragraphs: ['…'], ...extra }
}

function pseudos(block: StoryBlock | undefined, state = roomState()): string[] {
  return readersOf(block, state).map((p) => p.pseudo)
}

const ALL = ['c-narrator', 'c-alice', 'c-yann', 'c-mike']

describe('readersOf', () => {
  it('gives the player of the character for a simple line', () => {
    expect(pseudos(line(['c-mike']))).toEqual(['lours-000003'])
    expect(pseudos(line(['c-narrator']))).toEqual(['lechat-000002'])
  })

  it('gives the player of each character for « X et Y »', () => {
    expect(pseudos(line(['c-mike', 'c-narrator']))).toEqual(['lours-000003', 'lechat-000002'])
  })

  it('names a player once when two of their characters speak together', () => {
    expect(pseudos(line(['c-alice', 'c-yann']))).toEqual(['lerat-000001'])
    expect(pseudos(line(['c-alice', 'c-mike', 'c-yann']))).toEqual(['lerat-000001', 'lours-000003'])
  })

  it('gives every player for « Tout le monde »', () => {
    const state = roomState()
    const readers = readersOf(line(ALL, { label: 'Tout le monde' }), state)

    expect(readers.map((p) => p.id)).toEqual(['p-guest', 'p-creator', 'p-third'])
    expect(isEveryone(readers, state)).toBe(true)
  })

  it('leaves out the player of the excluded character for « Tout le monde sauf Mike »', () => {
    const state = roomState()
    const chorus = line(['c-narrator', 'c-alice', 'c-yann'], {
      label: 'Tout le monde sauf Mike',
      excludedCharacterIds: ['c-mike'],
    })

    const readers = readersOf(chorus, state)

    expect(readers.map((p) => p.pseudo)).toEqual(['lechat-000002', 'lerat-000001'])
    expect(isEveryone(readers, state)).toBe(false)
  })

  it("leaves out the excluded character's player even when they play another character", () => {
    // The third player also plays the narrator: « sauf Mike » means without Mike's player.
    const chorus = line(['c-narrator', 'c-alice', 'c-yann'], {
      label: 'Tout le monde sauf Mike',
      excludedCharacterIds: ['c-mike'],
    })

    expect(pseudos(chorus, roomState('p-third'))).toEqual(['lerat-000001'])
  })

  it('gives the player of the hidden character for « ??? (Spade) », not its name', () => {
    const readers = readersOf(line(['c-mike'], { label: '???' }), roomState())

    expect(readers).toHaveLength(1)
    expect(readers[0]!.pseudo).toBe('lours-000003')
  })

  it('follows the attribution: a move changes the reader', () => {
    expect(pseudos(line(['c-narrator']), roomState('p-creator'))).toEqual(['lerat-000001'])
  })

  it('has nobody read a transition, an image or the end', () => {
    expect(pseudos({ type: 'transition', text: 'Plus tard' })).toEqual([])
    expect(pseudos({ type: 'image', key: 'k', width: 1, height: 1 })).toEqual([])
    expect(pseudos(undefined)).toEqual([])
  })

  it('ignores a character unknown to the room', () => {
    expect(pseudos(line(['c-ghost', 'c-mike']))).toEqual(['lours-000003'])
  })
})

describe('reading positions', () => {
  const blocks: StoryBlock[] = [
    { type: 'transition', text: 'Ailleurs' },
    line(['c-narrator']),
    { type: 'image', key: 'k', width: 1, height: 1 },
    { type: 'transition', text: 'Plus tard' },
    line(['c-mike']),
    { type: 'transition', text: 'Fin du chapitre' },
  ]

  it('skips transitions and images forwards, then reaches the end', () => {
    expect(nextPosition(blocks, 1)).toBe(4)
    expect(nextPosition(blocks, 4)).toBe(blocks.length)
    expect(nextPosition(blocks, blocks.length)).toBeNull()
    // A position on a transition (room started before US-09): the first line after it.
    expect(nextPosition(blocks, 0)).toBe(1)
  })

  it('skips transitions and images backwards, nothing before the first line', () => {
    expect(previousPosition(blocks, 4)).toBe(1)
    expect(previousPosition(blocks, 1)).toBeNull()
    expect(previousPosition(blocks, blocks.length)).toBe(4)
  })

  it('counts the lines', () => {
    expect(lineCount(blocks)).toBe(2)
    expect(lineNumber(blocks, 1)).toBe(1)
    expect(lineNumber(blocks, 4)).toBe(2)
  })

  it('has no move in a story without text', () => {
    expect(nextPosition([], 0)).toBeNull()
    expect(previousPosition([], 0)).toBeNull()
  })
})
