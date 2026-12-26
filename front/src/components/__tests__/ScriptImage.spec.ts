import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const http = vi.hoisted(() => ({ refreshSession: vi.fn() }))
vi.mock('@/api/http', () => http)

import ScriptImage from '../ScriptImage.vue'

const props = {
  src: '/api/rooms/ABCD1234/images/2',
  alt: 'Illustration 2 sur 9',
  width: 640,
  height: 480,
}

function mountImage() {
  return mount(ScriptImage, { props })
}

describe('ScriptImage', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('shows the image as it is, without caption, its place reserved from its size', () => {
    const wrapper = mountImage()

    const img = wrapper.find('[data-test="image-picture"]')
    expect(img.attributes('src')).toBe('/api/rooms/ABCD1234/images/2')
    expect(img.attributes('alt')).toBe('Illustration 2 sur 9')
    expect(img.attributes('width')).toBe('640')
    expect(img.attributes('height')).toBe('480')
    expect(img.attributes('loading')).toBe('lazy')
    // Reduced to the width of the text if larger, never enlarged: see the style of the component.
    const style = wrapper.find('[data-test="image"]').attributes('style')
    expect(style).toContain('--image-width: 640px')
    expect(style).toContain('--image-ratio: 640 / 480')
    expect(wrapper.find('figcaption').exists()).toBe(false)
    expect(wrapper.text()).toBe('')
  })

  it('asks for full screen on a click, with the element to give the focus back to', async () => {
    const wrapper = mountImage()

    const button = wrapper.find('[data-test="image-open"]')
    // A native button: focusable, opened with Entrée or Espace.
    expect(button.element.tagName).toBe('BUTTON')
    expect(button.attributes('type')).toBe('button')
    expect(button.attributes('aria-label')).toBe('Illustration 2 sur 9 : afficher en plein écran')
    await button.trigger('click')

    expect(wrapper.emitted('open')).toEqual([[button.element]])
  })

  it('shows a message instead of an image that cannot be loaded', async () => {
    http.refreshSession.mockResolvedValue(false)
    const wrapper = mountImage()

    await wrapper.find('img').trigger('error')
    await flushPromises()

    expect(wrapper.find('img').exists()).toBe(false)
    expect(wrapper.find('[data-test="image-open"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="image-error"]').text()).toBe(
      "Cette image n'a pas pu être chargée.",
    )
  })

  it('refreshes an expired session and asks once more before giving up', async () => {
    http.refreshSession.mockResolvedValue(true)
    const wrapper = mountImage()
    const first = wrapper.find('img').element

    await wrapper.find('img').trigger('error')
    await flushPromises()

    expect(http.refreshSession).toHaveBeenCalledOnce()
    // A new element: the browser requests the image again.
    expect(wrapper.find('img').element).not.toBe(first)
    expect(wrapper.find('[data-test="image-error"]').exists()).toBe(false)

    await wrapper.find('img').trigger('error')
    await flushPromises()

    expect(http.refreshSession).toHaveBeenCalledOnce()
    expect(wrapper.find('[data-test="image-error"]').exists()).toBe(true)
  })
})
