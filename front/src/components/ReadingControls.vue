<script setup lang="ts">
import { computed, onMounted, onUnmounted } from 'vue'
import type { StoryBlock } from '@/api/stories'
import { lineCount, lineNumber, nextPosition, previousPosition } from '@/reading/readers'

/**
 * Commands of the reading (US-09), shown to the creator only: previous and next line, with the
 * keyboard (→ or Espace: next, ←: previous). No « Précédent » on the first line, no « Suivant » at
 * the end. Transitions and images are skipped: they are never a position.
 */
const props = defineProps<{
  blocks: StoryBlock[]
  position: number
  /** A move is waiting for the server: one at a time. */
  busy: boolean
  /** Off while a dialog is open over the reading. */
  keyboard: boolean
}>()

const emit = defineEmits<{ move: [position: number] }>()

const previous = computed(() => previousPosition(props.blocks, props.position))
const next = computed(() => nextPosition(props.blocks, props.position))
const progress = computed(() =>
  props.position >= props.blocks.length
    ? "Fin de l'histoire"
    : `Réplique ${lineNumber(props.blocks, props.position)} / ${lineCount(props.blocks)}`,
)

function go(position: number | null) {
  if (position !== null && !props.busy) {
    emit('move', position)
  }
}

/** Fields where the keys type text; buttons and links keep their own Espace and Entrée. */
function isTyping(target: EventTarget | null): boolean {
  return (
    target instanceof HTMLElement &&
    (target.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName))
  )
}

function isControl(target: EventTarget | null): boolean {
  return target instanceof HTMLElement && ['BUTTON', 'A', 'SUMMARY'].includes(target.tagName)
}

function onKey(event: KeyboardEvent) {
  if (
    !props.keyboard ||
    event.defaultPrevented ||
    event.repeat ||
    event.ctrlKey ||
    event.metaKey ||
    event.altKey ||
    isTyping(event.target)
  ) {
    return
  }
  if (event.key === 'ArrowRight' || (event.key === ' ' && !isControl(event.target))) {
    event.preventDefault()
    go(next.value)
  } else if (event.key === 'ArrowLeft') {
    event.preventDefault()
    go(previous.value)
  }
}

onMounted(() => window.addEventListener('keydown', onKey))
onUnmounted(() => window.removeEventListener('keydown', onKey))
</script>

<template>
  <nav class="controls" aria-label="Commandes de lecture" data-test="reading-controls">
    <button
      type="button"
      class="btn btn-secondary"
      :disabled="previous === null || props.busy"
      aria-keyshortcuts="ArrowLeft"
      data-test="previous"
      @click="go(previous)"
    >
      ◀ Précédent
    </button>
    <p class="progress" data-test="progress">{{ progress }}</p>
    <button
      type="button"
      class="btn"
      :disabled="next === null || props.busy"
      aria-keyshortcuts="ArrowRight Space"
      data-test="next"
      @click="go(next)"
    >
      {{ next === props.blocks.length ? 'Terminer ▶' : 'Suivant ▶' }}
    </button>
    <p class="hint">Raccourcis : → ou Espace pour avancer, ← pour reculer.</p>
  </nav>
</template>

<style scoped>
.controls {
  display: grid;
  grid-template-columns: auto 1fr auto;
  align-items: center;
  gap: 0.4rem 1rem;
  padding: 0.75rem 1rem;
  background: var(--color-surface-raised);
  border: 1px solid var(--color-border);
  border-radius: var(--radius);
  box-shadow: 0 -6px 18px rgb(0 0 0 / 0.35);
}

.progress {
  text-align: center;
  color: var(--color-text-muted);
  font-variant-numeric: tabular-nums;
}

.hint {
  grid-column: 1 / -1;
  text-align: center;
  font-size: 0.8rem;
  color: var(--color-text-muted);
}

@media (max-width: 640px) {
  .hint {
    display: none;
  }
}
</style>
