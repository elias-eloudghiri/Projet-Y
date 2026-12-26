import { request } from './http'

/** Same limits as the back (StoryService). */
export const NARRATOR_NAME = 'Narrateur'
export const TITLE_MAX_LENGTH = 120
export const DESCRIPTION_MAX_LENGTH = 2000
export const CHARACTER_NAME_MAX_LENGTH = 60
/** Characters besides the narrator. */
export const MAX_CHARACTERS = 50
export const MIN_PLAYERS = 2
/** Choices for the maximum number of players of a story. */
export const MAX_PLAYERS_OPTIONS = [2, 3, 4] as const

/** A story of the catalogue, as players see it (GET /api/stories). */
export interface CatalogStory {
  id: string
  title: string
  description: string
  maxPlayers: number
  /** Narrator first. */
  characters: string[]
}

export interface Story {
  id: string
  title: string
  description: string
  maxPlayers: number
  /** Narrator first. */
  characters: string[]
  pdfSize: number
  createdAt: string
  /** Only in the response to the import: problems of the PDF that did not prevent it. */
  warnings?: ImportIssue[]
}

/** An error or a warning found in a story PDF (docs/convention-pdf.md, section 9). */
export interface ImportIssue {
  /** Stable identifier: UNKNOWN_CHARACTER, NO_TEXT, BRACKETS… */
  code: string
  /** First page concerned, null for the whole document. */
  page: number | null
  /** Text of the PDF at fault. */
  text: string | null
  /** Rule of the convention, in French. */
  rule: string
  /** Full message, in French. */
  message: string
}

/** Analysis of a PDF before its import (POST /api/admin/stories/analyze). */
export interface StoryAnalysis {
  /** Characters named in the PDF, narrator left out: pre-fills the form. */
  characters: string[]
  /** Problems that would make the import fail. */
  errors: ImportIssue[]
  warnings: ImportIssue[]
}

/** Body of a refused import (code INVALID_PDF), carried by `ApiError.details`. */
export interface ImportErrorDetails {
  errors: ImportIssue[]
  warnings: ImportIssue[]
}

/** Problems of a refused import, if the error carries them. */
export function importIssues(details: unknown): ImportErrorDetails | null {
  if (typeof details !== 'object' || details === null) return null
  const { errors, warnings } = details as Partial<ImportErrorDetails>
  if (!Array.isArray(errors)) return null
  return { errors, warnings: Array.isArray(warnings) ? warnings : [] }
}

export interface NewStory {
  title: string
  description: string
  maxPlayers: number
  /** Characters besides the narrator, who is added by the back. */
  characters: string[]
}

/**
 * A line of a story's content (docs/convention-pdf.md). The colour of the names is never stored
 * here: it is read from the current attribution at display time.
 */
export interface StoryLine {
  type: 'line'
  /** One character, or several for « Alice et Yann » or a chorus. */
  characterIds: string[]
  /** Shown instead of the names, in the normal text colour: « ??? » (hidden identity), « Tout le monde »… */
  label?: string
  /** Shown after the names, in the normal text colour: « et une horde de robots ». */
  note?: string
  /** « Tout le monde sauf Mike »: the players of these characters do not read. */
  excludedCharacterIds?: string[]
  /** One entry per paragraph. */
  paragraphs: string[]
}

/** A scene transition (« Plus tard », « Ailleurs »…): shown to everyone, read by no one. */
export interface StoryTransition {
  type: 'transition'
  text: string
}

/**
 * An image of the story, at its place in the text (US-10). Comes without its address: it is read
 * by number (`roomsApi.imageUrl`).
 */
export interface StoryImage {
  type: 'image'
  /** Size in pixels. */
  width: number
  height: number
}

/** A block of a story's content, in reading order. */
export type StoryBlock = StoryLine | StoryTransition | StoryImage

/** Text of a room's story (GET /api/rooms/{code}/content). */
export interface StoryContent {
  blocks: StoryBlock[]
}

export interface UploadLimits {
  pdfMaxSize: number
}

export const storiesApi = {
  list: () => request<CatalogStory[]>('GET', '/api/stories'),
  get: (id: string) => request<CatalogStory>('GET', `/api/stories/${encodeURIComponent(id)}`),
}

export const adminStoriesApi = {
  list: () => request<Story[]>('GET', '/api/admin/stories'),
  limits: () => request<UploadLimits>('GET', '/api/admin/stories/limits'),
  /** Reads the PDF without storing anything: characters found and problems. */
  analyze: (pdf: File) => {
    const form = new FormData()
    form.append('pdf', pdf)
    return request<StoryAnalysis>('POST', '/api/admin/stories/analyze', form)
  },
  /** 400 INVALID_PDF with `ImportErrorDetails` when the PDF cannot be interpreted. */
  create: (story: NewStory, pdf: File) => {
    const form = new FormData()
    form.append('story', new Blob([JSON.stringify(story)], { type: 'application/json' }))
    form.append('pdf', pdf)
    return request<Story>('POST', '/api/admin/stories', form)
  },
}

/** Same wording as the back error messages. */
export function formatSize(bytes: number): string {
  const mega = 1024 * 1024
  if (bytes >= mega) {
    return bytes % mega === 0
      ? `${bytes / mega} Mo`
      : `${(bytes / mega).toLocaleString('fr-FR', { maximumFractionDigits: 1 })} Mo`
  }
  return `${Math.max(1, Math.floor(bytes / 1024))} Ko`
}
