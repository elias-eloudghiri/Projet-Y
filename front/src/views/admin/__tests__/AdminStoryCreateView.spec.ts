import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import type { ImportIssue } from '@/api/stories'

const api = vi.hoisted(() => ({
  limits: vi.fn(),
  analyze: vi.fn(),
  create: vi.fn(),
  list: vi.fn(),
}))

vi.mock('@/api/stories', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/stories')>()),
  adminStoriesApi: api,
}))

import { ApiError } from '@/api/http'
import AdminStoryCreateView from '../AdminStoryCreateView.vue'

function issue(code: string, message: string, page: number | null = null): ImportIssue {
  return { code, page, text: null, rule: 'Noms de personnages (section 3)', message }
}

async function mountView() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/admin/stories/new', name: 'admin-story-new', component: AdminStoryCreateView },
      { path: '/admin/stories', name: 'admin-stories', component: { template: '<div />' } },
    ],
  })
  await router.push('/admin/stories/new')
  await router.isReady()
  const wrapper = mount(AdminStoryCreateView, { global: { plugins: [router] } })
  await flushPromises()
  return { wrapper, router }
}

async function choosePdf(wrapper: Awaited<ReturnType<typeof mountView>>['wrapper']) {
  const file = new File(['%PDF-1.7'], 'red-moon.pdf', { type: 'application/pdf' })
  const input = wrapper.find('input[type="file"]')
  Object.defineProperty(input.element, 'files', { value: [file] })
  await input.trigger('change')
  await flushPromises()
  return file
}

function characterNames(wrapper: Awaited<ReturnType<typeof mountView>>['wrapper']) {
  return wrapper
    .findAll('input[aria-label^="Personnage n°"]')
    .map((i) => (i.element as HTMLInputElement).value)
}

describe('AdminStoryCreateView', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    api.limits.mockResolvedValue({ pdfMaxSize: 20 * 1024 * 1024 })
  })

  it('pre-fills the characters found in the PDF and lets the administrator correct them', async () => {
    api.analyze.mockResolvedValue({
      characters: ['Spade', '???', 'Alice', 'Monodome'],
      errors: [],
      warnings: [
        issue('NAME_WITHOUT_LINE', 'Page 46 : « MONODOM » n’est suivi d’aucune réplique.', 46),
      ],
    })
    const { wrapper } = await mountView()

    const file = await choosePdf(wrapper)

    expect(api.analyze).toHaveBeenCalledWith(file)
    expect(characterNames(wrapper)).toEqual(['Spade', '???', 'Alice', 'Monodome'])
    expect(wrapper.find('[data-test="analysis-summary"]').text()).toContain(
      '4 personnages trouvés dans le PDF',
    )
    expect(wrapper.find('[data-test="import-warning"]').text()).toContain('Page 46')

    // Correction of a name, then import.
    await wrapper.findAll('input[aria-label^="Personnage n°"]')[3]!.setValue('MONODOM')
    await wrapper.find('#title').setValue('RED MOON')
    await wrapper.find('#description').setValue('La fin.')
    api.create.mockResolvedValue({ title: 'RED MOON', warnings: [] })
    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(api.create).toHaveBeenCalledWith(
      {
        title: 'RED MOON',
        description: 'La fin.',
        maxPlayers: 2,
        characters: ['Spade', '???', 'Alice', 'MONODOM'],
      },
      file,
    )
  })

  it('keeps the typed characters when the PDF names none', async () => {
    api.analyze.mockResolvedValue({
      characters: [],
      errors: [issue('NO_TEXT', 'Le PDF ne contient pas de texte exploitable.')],
      warnings: [],
    })
    const { wrapper } = await mountView()
    await wrapper.find('input[aria-label="Personnage n° 1"]').setValue('Alice')

    await choosePdf(wrapper)

    expect(characterNames(wrapper)).toEqual(['Alice'])
    expect(wrapper.find('[data-test="analysis-summary"]').text()).toContain(
      'Aucun personnage trouvé',
    )
    expect(wrapper.find('[data-test="import-error"]').text()).toContain(
      'Le PDF ne contient pas de texte exploitable.',
    )
  })

  it('lists every error of a refused import, with its rule', async () => {
    api.analyze.mockResolvedValue({ characters: ['Alice'], errors: [], warnings: [] })
    const { wrapper } = await mountView()
    await choosePdf(wrapper)
    await wrapper.find('#title').setValue('Histoire')
    await wrapper.find('#description').setValue('Une description.')
    api.create.mockRejectedValue(
      new ApiError(400, 'INVALID_PDF', 'Le PDF ne peut pas être importé : 2 erreurs.', {
        code: 'INVALID_PDF',
        message: 'Le PDF ne peut pas être importé : 2 erreurs.',
        errors: [
          issue('UNKNOWN_CHARACTER', 'Page 38 : « Monodome » n’est pas un personnage déclaré.', 38),
          issue('UNKNOWN_CHARACTER', 'Page 65 : « Rougee » n’est pas un personnage déclaré.', 65),
        ],
        warnings: [issue('BRACKETS', 'Page 20 : « [rire] » — crochets réservés.', 20)],
      }),
    )

    await wrapper.find('form').trigger('submit')
    await flushPromises()

    const errors = wrapper.findAll('[data-test="import-error"]')
    expect(errors).toHaveLength(2)
    expect(errors[0]!.text()).toContain('Page 38 : « Monodome »')
    expect(errors[0]!.text()).toContain('Noms de personnages (section 3)')
    expect(wrapper.find('[data-test="import-errors"]').text()).toContain('2 erreurs')
    expect(wrapper.findAll('[data-test="import-warning"]')).toHaveLength(1)
  })

  it('shows a plain error that carries no list as before', async () => {
    api.analyze.mockResolvedValue({ characters: ['Alice'], errors: [], warnings: [] })
    const { wrapper } = await mountView()
    await choosePdf(wrapper)
    await wrapper.find('#title').setValue('Histoire')
    await wrapper.find('#description').setValue('Une description.')
    api.create.mockRejectedValue(
      new ApiError(409, 'TITLE_TAKEN', 'Une histoire porte déjà ce titre.', {
        code: 'TITLE_TAKEN',
        message: 'Une histoire porte déjà ce titre.',
      }),
    )

    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(wrapper.find('[role="alert"]').text()).toBe('Une histoire porte déjà ce titre.')
    expect(wrapper.find('[data-test="import-errors"]').exists()).toBe(false)
  })
})
