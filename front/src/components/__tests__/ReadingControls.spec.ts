import { afterEach, describe, expect, it } from 'vitest'
import { mount, type VueWrapper } from '@vue/test-utils'
import ReadingControls from '../ReadingControls.vue'
import type { StoryBlock } from '@/api/stories'

const blocks: StoryBlock[] = [
  { type: 'transition', text: 'Ailleurs' },
  { type: 'line', characterIds: ['c-a'], paragraphs: ['Un'] },
  { type: 'image', key: 'k', width: 1, height: 1 },
  { type: 'line', characterIds: ['c-b'], paragraphs: ['Deux'] },
  { type: 'transition', text: 'Plus tard' },
]
const END = blocks.length

let wrapper: VueWrapper | null = null

function mountControls(position: number, busy = false, keyboard = true) {
  wrapper = mount(ReadingControls, {
    props: { blocks, position, busy, keyboard },
    attachTo: document.body,
  })
  return wrapper
}

function press(key: string, init: KeyboardEventInit = {}, target: EventTarget = document.body) {
  target.dispatchEvent(
    new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...init }),
  )
}

function moves(w: VueWrapper) {
  return (w.emitted('move') ?? []).map(([position]) => position)
}

afterEach(() => {
  wrapper?.unmount()
  wrapper = null
})

describe('ReadingControls', () => {
  it('moves to the next and the previous line, skipping transitions and images', async () => {
    const w = mountControls(1)

    await w.find('[data-test="next"]').trigger('click')
    expect(moves(w)).toEqual([3])

    await w.setProps({ position: 3 })
    await w.find('[data-test="previous"]').trigger('click')
    expect(moves(w)).toEqual([3, 1])
    expect(w.find('[data-test="progress"]').text()).toBe('Réplique 2 / 2')
  })

  it('has no « Précédent » on the first line', () => {
    const w = mountControls(1)

    expect(w.find('[data-test="previous"]').attributes('disabled')).toBeDefined()
    expect(w.find('[data-test="progress"]').text()).toBe('Réplique 1 / 2')
  })

  it('ends the story after the last line, then has no « Suivant »', async () => {
    const w = mountControls(3)
    expect(w.find('[data-test="next"]').text()).toContain('Terminer')

    await w.find('[data-test="next"]').trigger('click')
    expect(moves(w)).toEqual([END])

    await w.setProps({ position: END })
    expect(w.find('[data-test="next"]').attributes('disabled')).toBeDefined()
    expect(w.find('[data-test="previous"]').attributes('disabled')).toBeUndefined()
    expect(w.find('[data-test="progress"]').text()).toBe("Fin de l'histoire")
  })

  it('waits for the server before the next move', async () => {
    const w = mountControls(1, true)

    expect(w.find('[data-test="next"]').attributes('disabled')).toBeDefined()
    press('ArrowRight')
    expect(moves(w)).toEqual([])
  })

  it('answers the keyboard: → or Espace forwards, ← backwards', async () => {
    const w = mountControls(3)

    press('ArrowRight')
    press(' ')
    press('ArrowLeft')

    expect(moves(w)).toEqual([END, END, 1])
  })

  it('leaves the keys alone in a text field, with a modifier or while a dialog is open', async () => {
    const w = mountControls(1)
    const input = document.createElement('input')
    document.body.appendChild(input)

    press('ArrowRight', {}, input)
    press('ArrowRight', { ctrlKey: true })
    press('ArrowRight', { repeat: true })
    await w.setProps({ keyboard: false })
    press('ArrowRight')

    expect(moves(w)).toEqual([])
    input.remove()
  })

  it('lets Espace activate a focused button instead of moving', () => {
    const w = mountControls(3)
    const previous = w.find('[data-test="previous"]').element

    press(' ', {}, previous)

    expect(moves(w)).toEqual([])
  })
})
