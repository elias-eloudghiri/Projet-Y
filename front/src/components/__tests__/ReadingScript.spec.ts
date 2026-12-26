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
    position: 0,
  }
}

function line(characterIds: string[], ...paragraphs: string[]): StoryBlock {
  return { type: 'line', characterIds, paragraphs }
}

function mountScript(blocks: StoryBlock[], state = roomState(), selectable = false) {
  return mount(ReadingScript, { props: { code: 'ABCD1234', blocks, state, selectable } })
}

function at(position: number): RoomState {
  return { ...roomState(), position }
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

  it('says when the story has no text yet', () => {
    expect(mountScript([]).find('[data-test="script-empty"]').exists()).toBe(true)
  })
})

describe('ReadingScript: images (US-10)', () => {
  const blocks: StoryBlock[] = [
    line(['c-alice'], 'Avant'),
    { type: 'image', width: 40, height: 30 },
    { type: 'transition', text: 'Plus tard' },
    line(['c-yann'], 'Après'),
    { type: 'image', width: 1200, height: 800 },
  ]

  it('shows each image at its place in the text, numbered as the API names it', () => {
    const wrapper = mountScript(blocks)

    const order = wrapper
      .findAll('[data-test="line"], [data-test="image"], [data-test="transition"]')
      .map((b) => b.attributes('data-test'))
    expect(order).toEqual(['line', 'image', 'transition', 'line', 'image'])
    const pictures = wrapper.findAll('[data-test="image-picture"]')
    expect(pictures.map((p) => p.attributes('src'))).toEqual([
      '/api/rooms/ABCD1234/images/1',
      '/api/rooms/ABCD1234/images/2',
    ])
    expect(pictures.map((p) => p.attributes('alt'))).toEqual([
      'Illustration 1 sur 2',
      'Illustration 2 sur 2',
    ])
    expect(pictures[1]!.attributes('width')).toBe('1200')
    expect(pictures[1]!.attributes('height')).toBe('800')
  })

  it('never makes an image the current line', () => {
    const wrapper = mountScript(blocks, at(1))

    expect(wrapper.find('[aria-current="step"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="image"]').classes()).not.toContain('current')
  })

  it('asks to show an image in full screen, for any player', async () => {
    const wrapper = mountScript(blocks)

    const button = wrapper.findAll('[data-test="image-open"]')[1]!
    await button.trigger('click')

    expect(wrapper.emitted('openImage')).toEqual([
      [
        {
          src: '/api/rooms/ABCD1234/images/2',
          alt: 'Illustration 2 sur 2',
          width: 1200,
          height: 800,
        },
        button.element,
      ],
    ])
    // Not a command of the reading, even for the creator.
    expect(wrapper.emitted('select')).toBeUndefined()
  })

  it('does not move the reading when the creator clicks an image', async () => {
    const wrapper = mountScript(blocks, at(0), true)

    await wrapper.find('[data-test="image-open"]').trigger('click')

    expect(wrapper.emitted('select')).toBeUndefined()
    expect(wrapper.emitted('openImage')).toHaveLength(1)
  })
})

describe('ReadingScript: current line (US-09)', () => {
  const blocks: StoryBlock[] = [
    line(['c-narrator'], 'Il pleut.'),
    { type: 'transition', text: 'Plus tard' },
    line(['c-alice'], 'Tu as entendu ?'),
  ]

  function current(wrapper: ReturnType<typeof mountScript>) {
    return wrapper.findAll('[aria-current="step"]')
  }

  it('highlights the current line only', () => {
    const wrapper = mountScript(blocks, at(2))

    const lines = wrapper.findAll('[data-test="line"]')
    expect(lines[1]!.classes()).toContain('current')
    expect(lines[0]!.classes()).not.toContain('current')
    expect(current(wrapper)).toHaveLength(1)
    expect(current(wrapper)[0]!.text()).toContain('Tu as entendu ?')
  })

  it('moves the highlight and brings the new line on screen when the position changes', async () => {
    const scrolled: Element[] = []
    const original = Element.prototype.scrollIntoView
    Element.prototype.scrollIntoView = function (this: Element) {
      scrolled.push(this)
    }
    try {
      const wrapper = mountScript(blocks, at(0))
      await wrapper.setProps({ state: at(2) })
      await wrapper.vm.$nextTick()

      expect(current(wrapper)[0]!.text()).toContain('Tu as entendu ?')
      expect(scrolled.at(-1)).toBe(current(wrapper)[0]!.element)
    } finally {
      Element.prototype.scrollIntoView = original
    }
  })

  it('highlights no line but the end mark at the end of the story', () => {
    const wrapper = mountScript(blocks, at(blocks.length))

    expect(wrapper.findAll('.line.current')).toHaveLength(0)
    expect(wrapper.find('[data-test="the-end"]').attributes('aria-current')).toBe('step')
  })

  it('lets the creator click a line to move the reading there', async () => {
    const wrapper = mountScript(blocks, at(0), true)

    await wrapper.findAll('[data-test="line"]')[1]!.trigger('click')
    // The current line is not a command.
    await wrapper.findAll('[data-test="line"]')[0]!.trigger('click')

    expect(wrapper.emitted('select')).toEqual([[2]])
  })

  it('ignores clicks of the other players', async () => {
    const wrapper = mountScript(blocks, at(0))

    await wrapper.findAll('[data-test="line"]')[1]!.trigger('click')

    expect(wrapper.emitted('select')).toBeUndefined()
    expect(wrapper.find('.selectable').exists()).toBe(false)
  })
})
