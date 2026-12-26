import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ReaderIndicator from '../ReaderIndicator.vue'
import type { BoardPlayer } from '@/api/rooms'

function player(id: string, pseudo: string, color: string): BoardPlayer {
  return { id, pseudo, color, isGuest: false, isCreator: false, connected: true }
}

const CREATOR = player('p-creator', 'lerat-000001', '#60A5FA')
const GUEST = player('p-guest', 'lechat-000002', '#F472B6')

function mountIndicator(readers: BoardPlayer[], everyone = false, finished = false) {
  return mount(ReaderIndicator, { props: { readers, everyone, finished } })
}

describe('ReaderIndicator', () => {
  it('shows the colour and the pseudo of the reader', () => {
    const wrapper = mountIndicator([GUEST])

    const readers = wrapper.findAll('[data-test="reader"]')
    expect(readers).toHaveLength(1)
    expect(readers[0]!.text()).toBe('lechat-000002')
    expect(readers[0]!.find('.dot').attributes('style')).toContain('background: rgb(244, 114, 182)')
    expect(readers[0]!.find('.pseudo').attributes('style')).toContain('color: rgb(244, 114, 182)')
    expect(wrapper.text()).toContain('Au tour de')
  })

  it('shows every reader of a chorus', () => {
    const wrapper = mountIndicator([CREATOR, GUEST], true)

    expect(wrapper.findAll('[data-test="reader"]').map((r) => r.text())).toEqual([
      'lerat-000001',
      'lechat-000002',
    ])
    expect(wrapper.text()).toContain('Tout le monde lit')
  })

  it('announces itself to screen readers', () => {
    const indicator = mountIndicator([GUEST]).find('[data-test="reader-indicator"]')

    expect(indicator.attributes('role')).toBe('status')
    expect(indicator.attributes('aria-live')).toBe('polite')
  })

  it('signals the end of the story', () => {
    const wrapper = mountIndicator([], false, true)

    expect(wrapper.find('[data-test="reader-end"]').text()).toBe("Fin de l'histoire")
    expect(wrapper.findAll('[data-test="reader"]')).toHaveLength(0)
  })

  it('says when nobody reads', () => {
    expect(mountIndicator([]).find('[data-test="reader-none"]').exists()).toBe(true)
  })
})
