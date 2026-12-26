import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ReadingScript from '../ReadingScript.vue'
import type { RoomState } from '@/api/rooms'
import type { StoryBlock } from '@/api/stories'

const CREATOR = '#60A5FA'
const GUEST = '#F472B6'

function roomState(alicePlayer = 'p-creator', narratorPlayer = 'p-guest'): RoomState {
  return {
    version: 4,
    status: 'PLAYING',
    playerCount: 2,
    players: [
      {
        id: 'p-creator',
        pseudo: 'lerat-000001',
        color: CREATOR,
        isGuest: false,
        isCreator: true,
        connected: true,
      },
      {
        id: 'p-guest',
        pseudo: 'lechat-000002',
        color: GUEST,
        isGuest: true,
        isCreator: false,
        connected: true,
      },
    ],
    characters: [
      { id: 'c-narrator', name: 'Narrateur', isNarrator: true, playerId: narratorPlayer },
      { id: 'c-alice', name: 'Alice', isNarrator: false, playerId: alicePlayer },
      { id: 'c-yann', name: 'Yann', isNarrator: false, playerId: 'p-creator' },
    ],
  }
}

function line(characterIds: string[], ...paragraphs: string[]): StoryBlock {
  return { type: 'line', characterIds, paragraphs }
}

function mountScript(blocks: StoryBlock[], state = roomState()) {
  return mount(ReadingScript, { props: { blocks, state } })
}

function speakers(wrapper: ReturnType<typeof mountScript>) {
  return wrapper.findAll('[data-test="speaker"]')
}

describe('ReadingScript', () => {
  it('shows the name of the character in the colour of its player', () => {
    const [name] = speakers(mountScript([line(['c-alice'], 'Tu as entendu ?')]))

    expect(name!.text()).toBe('Alice')
    expect(name!.attributes('style')).toContain(`--name-color: ${CREATOR}`)
  })

  it('keeps the reply in the normal text colour, without any player colour', () => {
    const wrapper = mountScript([line(['c-alice'], 'Tu as entendu ?', '*croise les bras*')])

    const texts = wrapper.findAll('[data-test="text"]')
    expect(texts.map((t) => t.text())).toEqual(['Tu as entendu ?', '*croise les bras*'])
    for (const text of texts) {
      expect(text.attributes('style')).toBeUndefined()
    }
    expect(wrapper.find('[data-test="line"]').attributes('style')).toBeUndefined()
    expect(wrapper.html()).not.toContain(GUEST)
  })

  it('gives every character of a player the colour of that player', () => {
    const wrapper = mountScript([line(['c-alice'], 'Bonjour'), line(['c-yann'], 'Salut')])

    const [alice, yann] = speakers(wrapper)
    expect(alice!.attributes('style')).toContain(`--name-color: ${CREATOR}`)
    expect(yann!.attributes('style')).toContain(`--name-color: ${CREATOR}`)
  })

  it('colours the narrator like any other character', () => {
    const [name] = speakers(mountScript([line(['c-narrator'], 'La pluie tombe.')]))

    expect(name!.text()).toBe('Narrateur')
    expect(name!.attributes('style')).toContain(`--name-color: ${GUEST}`)
  })

  it('recolours the names when the attribution changes, without remounting', async () => {
    const wrapper = mountScript([line(['c-alice'], 'Tu as entendu ?')])

    await wrapper.setProps({ state: roomState('p-guest') })

    expect(speakers(wrapper)[0]!.attributes('style')).toContain(`--name-color: ${GUEST}`)
  })

  it('shows a character without player in the normal text colour', () => {
    const [name] = speakers(
      mountScript([line(['c-alice'], 'Tu as entendu ?')], roomState('p-gone')),
    )

    expect(name!.text()).toBe('Alice')
    expect(name!.attributes('style')).toBeUndefined()
  })

  it('colours each name of a line spoken by several characters', () => {
    const wrapper = mountScript([line(['c-alice', 'c-narrator'], 'Qui est là ?!')])

    const [alice, narrator] = speakers(wrapper)
    expect(wrapper.find('.speakers').text()).toBe('Alice et Narrateur')
    expect(alice!.attributes('style')).toContain(`--name-color: ${CREATOR}`)
    expect(narrator!.attributes('style')).toContain(`--name-color: ${GUEST}`)
  })

  it('shows a label such as « ??? » in the normal text colour, hiding who speaks', () => {
    const wrapper = mountScript([
      {
        type: 'line',
        characterIds: ['c-alice'],
        label: '???',
        paragraphs: ['Vous ne devriez pas être ici.'],
      },
    ])

    const [name] = speakers(wrapper)
    expect(name!.text()).toBe('???')
    expect(name!.attributes('style')).toBeUndefined()
    expect(wrapper.text()).not.toContain('Alice')
  })

  it('shows transitions without any speaker or player colour', () => {
    const wrapper = mountScript([{ type: 'transition', text: 'Plus tard' }])

    expect(wrapper.find('[data-test="transition"]').text()).toBe('Plus tard')
    expect(speakers(wrapper)).toHaveLength(0)
    expect(wrapper.html()).not.toContain('--name-color')
  })

  it('renders the text as plain text, never as HTML', () => {
    const wrapper = mountScript([line(['c-alice'], '<b>gras</b>')])

    expect(wrapper.find('[data-test="text"]').text()).toBe('<b>gras</b>')
    expect(wrapper.find('b').exists()).toBe(false)
  })

  it('shows the precision after the names, in the normal text colour', () => {
    const wrapper = mountScript([
      {
        type: 'line',
        characterIds: ['c-alice'],
        note: 'et une horde de robots',
        paragraphs: ['Grr'],
      },
    ])

    const note = wrapper.find('[data-test="note"]')
    expect(note.text()).toBe('(et une horde de robots)')
    expect(note.attributes('style')).toBeUndefined()
    expect(note.classes()).not.toContain('name')
    expect(wrapper.find('[data-test="speaker"]').text()).toBe('Alice')
  })

  it('ignores image blocks without error', () => {
    const wrapper = mountScript([
      line(['c-alice'], 'Avant'),
      { type: 'image', key: 'stories/x/images/1.jpg', width: 40, height: 30 },
      line(['c-yann'], 'Après'),
    ])

    expect(wrapper.findAll('[data-test="line"]')).toHaveLength(2)
    expect(wrapper.find('img').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('stories/x')
  })

  it('says when the story has no text yet', () => {
    expect(mountScript([]).find('[data-test="script-empty"]').exists()).toBe(true)
  })
})
