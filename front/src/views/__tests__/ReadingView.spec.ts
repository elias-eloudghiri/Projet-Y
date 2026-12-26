import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import type { RoomState } from '@/api/rooms'
import type { StoryBlock } from '@/api/stories'

const api = vi.hoisted(() => ({ get: vi.fn(), board: vi.fn(), content: vi.fn(), assign: vi.fn() }))

vi.mock('@/api/rooms', () => ({ roomsApi: api }))
vi.mock('@/api/realtime', () => ({ followRoom: () => () => undefined }))

import ReadingView from '../ReadingView.vue'

const CREATOR = '#60A5FA'

const state: RoomState = {
  version: 3,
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
      color: '#F472B6',
      isGuest: true,
      isCreator: false,
      connected: true,
    },
  ],
  characters: [
    { id: 'c-narrator', name: 'Narrateur', isNarrator: true, playerId: 'p-guest' },
    { id: 'c-alice', name: 'Alice', isNarrator: false, playerId: 'p-creator' },
  ],
}

const blocks: StoryBlock[] = [
  { type: 'line', characterIds: ['c-alice'], paragraphs: ['Wow, elle fonctionne !'] },
  { type: 'transition', text: 'Plus tard' },
  { type: 'image', key: 'stories/x/images/1.jpg', width: 40, height: 30 },
]

async function mountView() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/room/:code/reading', name: 'reading', component: ReadingView },
      { path: '/room/:code', name: 'room', component: { template: '<div />' } },
      { path: '/', name: 'home', component: { template: '<div />' } },
    ],
  })
  await router.push('/room/abcd1234/reading')
  await router.isReady()
  const wrapper = mount(ReadingView, { global: { plugins: [router] } })
  await flushPromises()
  return wrapper
}

describe('ReadingView', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    api.get.mockResolvedValue({
      code: 'ABCD1234',
      shareUrl: 'http://localhost/room/ABCD1234',
      story: { id: 's-1', title: 'RED MOON', maxPlayers: 4 },
      playerCount: 2,
      status: 'PLAYING',
      participants: [],
    })
    api.board.mockResolvedValue({ meId: 'p-creator', state })
    api.content.mockResolvedValue({ blocks })
  })

  it('shows the text of the story received from the back, names coloured', async () => {
    const wrapper = await mountView()

    expect(api.content).toHaveBeenCalledWith('ABCD1234')
    const line = wrapper.find('[data-test="line"]')
    expect(line.find('[data-test="speaker"]').text()).toBe('Alice')
    expect(line.find('[data-test="speaker"]').attributes('style')).toContain(
      `--name-color: ${CREATOR}`,
    )
    expect(line.find('[data-test="text"]').text()).toBe('Wow, elle fonctionne !')
    expect(wrapper.find('[data-test="transition"]').text()).toBe('Plus tard')
    expect(wrapper.find('[data-test="script-empty"]').exists()).toBe(false)
  })

  it('shows the error when the text cannot be loaded', async () => {
    const { ApiError } = await import('@/api/http')
    api.content.mockRejectedValue(new ApiError(404, 'ROOM_NOT_FOUND', 'Cette room n’existe pas.'))

    const wrapper = await mountView()

    expect(wrapper.find('[role="alert"]').text()).toBe('Cette room n’existe pas.')
  })
})
