import { afterEach, beforeAll, describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import type { ViewedImage } from '@/reading/images'
import { polyfillDialog } from './dialog'

const http = vi.hoisted(() => ({ refreshSession: vi.fn().mockResolvedValue(false) }))
vi.mock('@/api/http', () => http)

import ImageViewer from '../ImageViewer.vue'

const image: ViewedImage = {
  src: '/api/rooms/ABCD1234/images/1',
  alt: 'Illustration 1 sur 9',
  width: 800,
  height: 600,
}

let wrapper: VueWrapper | null = null
let outside: HTMLButtonElement | null = null

async function mountViewer(props: { image: ViewedImage | null; returnFocus?: HTMLElement | null }) {
  wrapper = mount(ImageViewer, { props, attachTo: document.body })
  // The dialog opens once rendered.
  await nextTick()
  return wrapper
}

/** An element of the page behind the viewer, such as the image clicked in the text. */
function pageButton(): HTMLButtonElement {
  outside = document.createElement('button')
  document.body.append(outside)
  return outside
}

function dialog(w: VueWrapper) {
  return w.find('dialog').element as HTMLDialogElement
}

beforeAll(polyfillDialog)

afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  outside?.remove()
  outside = null
})

describe('ImageViewer', () => {
  it('stays closed without an image', async () => {
    const w = await mountViewer({ image: null })

    expect(dialog(w).open).toBe(false)
    expect(w.find('img').exists()).toBe(false)
  })

  it('shows the image in a modal layer, sized from its known size', async () => {
    const w = await mountViewer({ image })

    expect(dialog(w).open).toBe(true)
    expect(dialog(w).getAttribute('aria-label')).toBe('Illustration 1 sur 9, en plein écran')
    const img = w.find('[data-test="viewer-image"]')
    expect(img.attributes('src')).toBe('/api/rooms/ABCD1234/images/1')
    expect(img.attributes('alt')).toBe('Illustration 1 sur 9')
    const style = img.attributes('style')
    expect(style).toContain('--image-width: 800')
    expect(style).toContain('--image-height: 600')
  })

  it('takes the focus itself at the opening: Espace or Entrée pressed out of habit do nothing', async () => {
    const w = await mountViewer({ image })

    expect(document.activeElement).toBe(dialog(w))
  })

  it('asks to be closed with its button', async () => {
    const w = await mountViewer({ image })

    await w.find('[data-test="viewer-close"]').trigger('click')

    expect(w.emitted('close')).toHaveLength(1)
  })

  it('asks to be closed with Échap', async () => {
    const w = await mountViewer({ image })

    const escape = new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true })
    w.find('[data-test="viewer-close"]').element.dispatchEvent(escape)

    expect(w.emitted('close')).toHaveLength(1)
    // Handled here: the browser does not close the dialog behind the parent's back.
    expect(escape.defaultPrevented).toBe(true)
  })

  it('asks to be closed by a click outside the image, not on it', async () => {
    const w = await mountViewer({ image })

    await w.find('[data-test="viewer-image"]').trigger('click')
    expect(w.emitted('close')).toBeUndefined()

    await w.find('dialog').trigger('click')
    expect(w.emitted('close')).toHaveLength(1)
  })

  it('closes when the parent removes the image, and gives the focus back without scrolling', async () => {
    const trigger = pageButton()
    const focus = vi.spyOn(trigger, 'focus')
    const w = await mountViewer({ image, returnFocus: trigger })

    await w.setProps({ image: null })

    expect(dialog(w).open).toBe(false)
    expect(document.activeElement).toBe(trigger)
    expect(focus).toHaveBeenCalledWith({ preventScroll: true })
    // Closed by the parent: not asked again.
    expect(w.emitted('close')).toBeUndefined()
  })

  it('gives the focus back to the element that had it, without returnFocus (US-10b)', async () => {
    const focused = pageButton()
    focused.focus()
    const w = await mountViewer({ image: null })

    await w.setProps({ image })
    ;(w.find('[data-test="viewer-close"]').element as HTMLElement).focus()
    await w.setProps({ image: null })

    expect(document.activeElement).toBe(focused)
  })

  it('tells the parent when the browser closes it itself', async () => {
    const w = await mountViewer({ image })

    dialog(w).close()

    expect(w.emitted('close')).toHaveLength(1)
  })

  it('shows another image without closing (US-10b)', async () => {
    const w = await mountViewer({ image })

    await w.setProps({ image: { ...image, src: '/api/rooms/ABCD1234/images/2' } })

    expect(dialog(w).open).toBe(true)
    expect(w.find('img').attributes('src')).toBe('/api/rooms/ABCD1234/images/2')
  })

  it('shows a message instead of an image that cannot be loaded', async () => {
    const w = await mountViewer({ image })

    await w.find('img').trigger('error')
    await flushPromises()

    expect(w.find('img').exists()).toBe(false)
    expect(w.find('[data-test="viewer-error"]').text()).toBe("Cette image n'a pas pu être chargée.")
    expect(w.find('[data-test="viewer-close"]').exists()).toBe(true)
  })
})
