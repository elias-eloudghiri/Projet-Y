import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import type { RoomState } from '@/api/rooms'
import type { RoomLiveHandlers } from '@/api/realtime'
import type { StoryBlock } from '@/api/stories'

const api = vi.hoisted(() => ({
  get: vi.fn(),
  board: vi.fn(),
  content: vi.fn(),
  assign: vi.fn(),
  moveReading: vi.fn(),
}))
const live = vi.hoisted(() => ({ handlers: null as RoomLiveHandlers | null }))

vi.mock('@/api/rooms', () => ({ roomsApi: api }))
vi.mock('@/api/realtime', () => ({
  followRoom: (_code: string, handlers: RoomLiveHandlers) => {
    live.handlers = handlers
    return () => undefined
  },
}))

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
  position: 0,
}

const blocks: StoryBlock[] = [
  { type: 'line', characterIds: ['c-alice'], paragraphs: ['Wow, elle fonctionne !'] },
  { type: 'transition', text: 'Plus tard' },
  { type: 'image', key: 'stories/x/images/1.jpg', width: 40, height: 30 },
  {
    type: 'line',
    characterIds: ['c-narrator', 'c-alice'],
    label: 'Tout le monde',
    paragraphs: ['Ensemble !'],
  },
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

describe('ReadingView: who reads (US-09)', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    live.handlers = null
    api.get.mockResolvedValue({
      code: 'ABCD1234',
      shareUrl: 'http://localhost/room/ABCD1234',
      story: { id: 's-1', title: 'RED MOON', maxPlayers: 4 },
      playerCount: 2,
      status: 'PLAYING',
      participants: [],
    })
    api.board.mockResolvedValue({ meId: 'p-guest', state })
    api.content.mockResolvedValue({ blocks })
  })

  function readers(wrapper: Awaited<ReturnType<typeof mountView>>) {
    return wrapper.findAll('[data-test="reader"]').map((r) => r.text())
  }

  function broadcast(next: Partial<RoomState>) {
    live.handlers!.onEvent({ type: 'STATE', state: { ...state, ...next } })
  }

  it('shows the colour and the pseudo of the reader of the current line', async () => {
    const wrapper = await mountView()

    expect(readers(wrapper)).toEqual(['lerat-000001'])
    expect(wrapper.find('[data-test="reader"] .dot').attributes('style')).toContain(
      'background: rgb(96, 165, 250)',
    )
    expect(wrapper.find('.line.current').text()).toContain('Wow, elle fonctionne !')
  })

  it('shows every reader of a chorus when the position moves', async () => {
    const wrapper = await mountView()

    broadcast({ version: 4, position: 3 })
    await flushPromises()

    expect(readers(wrapper)).toEqual(['lechat-000002', 'lerat-000001'])
    expect(wrapper.find('[data-test="reader-indicator"]').text()).toContain('Tout le monde lit')
    expect(wrapper.find('.line.current').text()).toContain('Ensemble !')
  })

  it('updates the reader at once after a reassignment, the position unchanged', async () => {
    const wrapper = await mountView()

    broadcast({
      version: 4,
      characters: [
        { id: 'c-narrator', name: 'Narrateur', isNarrator: true, playerId: 'p-guest' },
        { id: 'c-alice', name: 'Alice', isNarrator: false, playerId: 'p-guest' },
      ],
    })
    await flushPromises()

    expect(readers(wrapper)).toEqual(['lechat-000002'])
    expect(wrapper.find('.line.current').text()).toContain('Wow, elle fonctionne !')
  })

  it('ignores an older state', async () => {
    const wrapper = await mountView()
    broadcast({ version: 5, position: 3 })

    broadcast({ version: 4, position: 0 })
    await flushPromises()

    expect(wrapper.find('.line.current').text()).toContain('Ensemble !')
  })

  it('gives the commands to the creator only', async () => {
    const guest = await mountView()
    expect(guest.find('[data-test="reading-controls"]').exists()).toBe(false)

    api.board.mockResolvedValue({ meId: 'p-creator', state })
    const creator = await mountView()
    expect(creator.find('[data-test="reading-controls"]').exists()).toBe(true)
  })

  it('moves the reading when the creator clicks « Suivant »', async () => {
    api.board.mockResolvedValue({ meId: 'p-creator', state })
    api.moveReading.mockResolvedValue({ ...state, version: 4, position: 3 })
    const wrapper = await mountView()

    await wrapper.find('[data-test="next"]').trigger('click')
    await flushPromises()

    expect(api.moveReading).toHaveBeenCalledWith('ABCD1234', 0, 3)
    expect(readers(wrapper)).toEqual(['lechat-000002', 'lerat-000001'])
  })

  it('signals the end of the story', async () => {
    const wrapper = await mountView()

    broadcast({ version: 4, position: blocks.length })
    await flushPromises()

    expect(wrapper.find('[data-test="reader-end"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="the-end"]').exists()).toBe(true)
  })
})
